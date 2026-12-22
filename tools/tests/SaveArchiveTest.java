package org.megamix.launcher;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

public class SaveArchiveTest {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    static void put(File root,String name,int value)throws IOException{
        File f=new File(root,name);
        Files.createDirectories(f.getParentFile().toPath());
        Files.write(f.toPath(),new byte[]{(byte)value});
    }
    static int value(File dir,String name)throws IOException{
        return Files.readAllBytes(new File(dir,name).toPath())[0];
    }
    static File stage(File root)throws IOException{
        return Files.createTempDirectory(root.toPath(),"temp").toFile();
    }
    static byte[] archive(String... paths)throws IOException{
        ByteArrayOutputStream data=new ByteArrayOutputStream();
        try(ZipOutputStream zip=new ZipOutputStream(data)){
            for(String path:paths){zip.putNextEntry(new ZipEntry(path));zip.write(2);zip.closeEntry();}
        }
        return data.toByteArray();
    }
    static void reject(File root,byte[] zip)throws IOException{
        File scratch=stage(root);
        try{
            SaveArchive.read(new ByteArrayInputStream(zip),scratch);
            throw new AssertionError("Invalid archive accepted");
        }catch(IOException expected){}
    }
    public static void main(String[] args)throws Exception{
        File root=Files.createTempDirectory("divamix-save-test").toFile();
        try{
            File src=stage(root),dest=stage(root);
            String mod="0123456789abcdef0123456789abcdef";
            for(String id:new String[]{"main","main-ft",mod,mod+"-ft"}){
                File from=SaveArchive.folder(src,id),to=SaveArchive.folder(dest,id);
                put(from,"save/dir/progress",21);
                put(from,"save_device/data",22);
                put(from,"save.work/unfinished",23);
                put(from,"prefs",24);
                put(to,"save/old",1);put(to,"save_device/old",2);
                ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                SaveArchive.write(from,id,bytes);
                File temp=stage(root);
                check(SaveArchive.read(new ByteArrayInputStream(bytes.toByteArray()),temp).equals(id));
                check(!new File(temp,"save.work").exists()&&!new File(temp,"prefs").exists());
                SaveArchive.install(to,temp);
                check(value(to,"save/dir/progress")==21&&value(to,"save_device/data")==22);
                check(!new File(to,"save/old").exists());
                File backup=SaveArchive.backup(to);
                check(value(backup,"save/old")==1&&value(backup,"save_device/old")==2);
                reject(root,Arrays.copyOf(bytes.toByteArray(),bytes.size()-12));
            }
            check(SaveArchive.profiles(dest).size()==4);
            File journal=new File(dest,".import-pending");
            Files.createDirectory(journal.toPath());
            Files.move(new File(dest,"save").toPath(),new File(journal,"save").toPath());
            put(dest,"save/new",42);
            SaveArchive.recover(dest);SaveArchive.recover(dest);
            check(value(dest,"save/dir/progress")==21&&!new File(dest,"save/new").exists());
            check(value(dest,"save_device/data")==22);
            check(value(SaveArchive.folder(dest,mod),"save/dir/progress")==21);
            reject(root,archive("DivaMixPlus/main/save/../other"));
            reject(root,archive("DivaMixPlus/main/save/..\\other"));
            reject(root,archive("DivaMixPlus/main/save/x","DivaMixPlus/main-ft/save/y"));
            reject(root,archive("DivaMixPlus/main/save_device/only"));
            reject(root,archive("DivaMixPlus/main/save.work/data"));
            reject(root,archive("DivaMixPlus/../save/data"));
            reject(root,archive("unrelated/data"));
            File fresh=stage(root),incoming=stage(root);
            put(incoming,"save/new",44);
            SaveArchive.install(fresh,incoming);
            check(value(fresh,"save/new")==44&&!SaveArchive.hasSave(SaveArchive.backup(fresh)));
            System.out.println("Save ZIP round trips, profiles, rollback, backups and invalid archives passed.");
        }finally{SaveArchive.remove(root);}
    }
}
