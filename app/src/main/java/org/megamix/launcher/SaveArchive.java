package org.megamix.launcher;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/** Portable, committed game data only. Never include a live .work tree. */
final class SaveArchive {
    private static final String[] TREES={"save","save_device"};
    private static final String PREFIX="DivaMixPlus/";
    private static final long LIMIT=128L<<20;
    private static final int MAX_FILES=4096;
    private static final String PENDING=".import-pending", BACKUP=".before-import";

    static File folder(File files,String id) throws IOException {
        if(id==null || !id.matches("(main|[0-9a-f]{32})(-ft)?"))throw new IOException("Unknown save profile.");
        File p=files;
        if(!id.startsWith("main"))p=child(child(files,"song-profiles"),id.substring(0,32));
        if(id.endsWith("-ft"))p=child(p,"ft-ui-profile");
        return p;
    }
    private static File child(File dir,String name)throws IOException{
        if(name.isEmpty() || name.equals(".") || name.equals("..") || name.length()>200 ||
           name.indexOf('\\')>=0 || name.indexOf('/')>=0 || name.indexOf(':')>=0 || name.indexOf(0)>=0)
            throw new IOException("Invalid save file name.");
        File f=new File(dir,name);
        if(Files.isSymbolicLink(f.toPath()))throw new IOException("Links are not supported in saves.");
        return f;
    }
    static String label(String id){
        return (id.startsWith("main")?"Base game":"Songs "+id.substring(0,8))+(id.endsWith("-ft")?" · FT UI":"");
    }
    static List<String> profiles(File files)throws IOException{
        List<String> ids=new ArrayList<>(Arrays.asList("main","main-ft"));
        File[] songs=child(files,"song-profiles").listFiles();
        if(songs!=null)for(File f:songs)if(f.getName().matches("[0-9a-f]{32}")){
            ids.add(f.getName());ids.add(f.getName()+"-ft");
        }
        List<String> available=new ArrayList<>();
        for(String id:ids){
            File dir=folder(files,id);
            recover(dir);
            if(hasSave(dir))available.add(id);
        }
        return available;
    }
    static boolean hasSave(File dir){
        File[] list=new File(dir,"save").listFiles();
        return list!=null && list.length>0;
    }
    static File backup(File dir){return new File(dir,BACKUP);}
    static void remove(File f)throws IOException{
        if(!Files.isSymbolicLink(f.toPath()) && f.isDirectory()){
            File[] children=f.listFiles();
            if(children==null)throw new IOException("Cannot read save folder.");
            for(File c:children)remove(c);
        }
        Files.deleteIfExists(f.toPath());
    }
    private static void move(File from,File to)throws IOException{
        Files.move(from.toPath(),to.toPath(),StandardCopyOption.ATOMIC_MOVE);
    }
    // Each original is either still live, in the journal, or marked absent.
    // Recovery can itself be retried after interruption.
    static synchronized void recover(File dir)throws IOException{
        File journal=child(dir,PENDING);
        if(!journal.exists())return;
        for(String name:TREES){
            File old=child(journal,name),live=child(dir,name);
            if(old.exists()){
                remove(live);
                move(old,live);
            }else if(new File(journal,"absent-"+name).exists())remove(live);
        }
        remove(journal);
    }
    static synchronized void install(File dir,File stage)throws IOException{
        if(!hasSave(stage))throw new IOException("No game save found.");
        Files.createDirectories(dir.toPath());
        recover(dir);
        File journal=child(dir,PENDING),previous=child(dir,BACKUP);
        remove(previous);
        Files.createDirectory(journal.toPath());
        try{
            for(String name:TREES){
                File live=child(dir,name),incoming=child(stage,name);
                if(live.exists())move(live,new File(journal,name));
                else Files.createFile(new File(journal,"absent-"+name).toPath());
                if(incoming.exists())move(incoming,live);
            }
            move(journal,previous);
        }catch(IOException e){recover(dir);throw e;}
    }
    private long size,mainBytes;
    private int count;
    private final byte[] buffer=new byte[32768];
    private void entry(String path)throws IOException{
        if(++count>MAX_FILES || path.length()>768 || path.split("/",-1).length>20)
            throw new IOException("Too many files or folders in save.");
    }
    private void copy(InputStream in,OutputStream out,boolean main,ZipEntry expected)throws IOException{
        CRC32 crc=new CRC32();
        long length=0;
        for(int n;(n=in.read(buffer))!=-1;){
            size+=n;length+=n;
            if(size>LIMIT)throw new IOException("Save exceeds 128 MiB.");
            if(expected!=null)crc.update(buffer,0,n);
            out.write(buffer,0,n);
        }
        if(expected!=null && (expected.getSize()!=length || expected.getCrc()!=crc.getValue()))
            throw new IOException("Damaged save ZIP.");
        if(main)mainBytes+=length;
    }
    private void pack(File dir,String path,boolean main,ZipOutputStream zip)throws IOException{
        File[] list=dir.listFiles();
        if(list==null)throw new IOException("Cannot read save folder.");
        for(File f:list){
            child(dir,f.getName());
            String name=path+"/"+f.getName();
            entry(name);
            if(f.isDirectory()){
                zip.putNextEntry(new ZipEntry(name+"/"));zip.closeEntry();
                pack(f,name,main,zip);
            }else{
                if(!f.isFile())throw new IOException("Invalid save file.");
                zip.putNextEntry(new ZipEntry(name));
                try(InputStream in=new FileInputStream(f)){copy(in,zip,main,null);}
                zip.closeEntry();
            }
        }
    }
    static synchronized void write(File root,String id,OutputStream dest)throws IOException{
        SaveArchive a=new SaveArchive();
        try(ZipOutputStream zip=new ZipOutputStream(new BufferedOutputStream(dest))){
            for(String name:TREES){
                File tree=child(root,name);
                if(tree.exists())a.pack(tree,PREFIX+id+"/"+name,name.equals("save"),zip);
            }
            if(a.mainBytes==0)throw new IOException("Play and save once before exporting.");
        }
    }
    // Stage under private storage, so installation only needs atomic renames.
    static String read(InputStream source,File stage)throws IOException{
        File file=new File(stage,"input.zip");
        SaveArchive a=new SaveArchive();
        try(OutputStream out=new FileOutputStream(file)){
            long total=0;
            for(int n;(n=source.read(a.buffer))!=-1;){
                if((total+=n)>LIMIT+(2L<<20))throw new IOException("Save ZIP is too large.");
                out.write(a.buffer,0,n);
            }
        }
        String id=null;
        try(ZipFile zip=new ZipFile(file)){
            Set<String> seen=new HashSet<>();
            Enumeration<? extends ZipEntry> entries=zip.entries();
            while(entries.hasMoreElements()){
                ZipEntry e=entries.nextElement();
                String path=e.getName();
                a.entry(path);
                String[] parts=path.split("/",-1);
                if(!path.startsWith(PREFIX)||parts.length<4||(!parts[2].equals("save")&&!parts[2].equals("save_device"))
                    ||(id!=null&&!id.equals(parts[1]))||!seen.add(path))
                    throw new IOException("Choose a DivaMix+ save ZIP for one profile.");
                id=parts[1];folder(stage,id);
                File f=stage;
                for(int i=2;i<parts.length-(e.isDirectory()?1:0);i++)f=child(f,parts[i]);
                if(e.isDirectory()){Files.createDirectories(f.toPath());continue;}
                Files.createDirectories(f.getParentFile().toPath());
                try(InputStream in=zip.getInputStream(e);OutputStream out=Files.newOutputStream(f.toPath(),StandardOpenOption.CREATE_NEW)){
                    a.copy(in,out,parts[2].equals("save"),e);
                }
            }
        }
        if(a.mainBytes==0)throw new IOException("No game data in this save ZIP.");
        return id;
    }
}
