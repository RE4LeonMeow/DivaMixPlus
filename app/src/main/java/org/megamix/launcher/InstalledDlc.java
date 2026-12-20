package org.megamix.launcher;

import java.io.*;
import java.util.*;
import java.nio.file.Files;

// Installed base content is always the same validated US build. Only the
// numeric children of aoc/ are visible to the runtime. Never move saves.
final class InstalledDlc {
    private static String index(String id) throws IOException {
        if(!id.matches("3/01001cc00fa1b[0-9a-f]{3}"))throw new IOException("Unsupported DLC identifier.");
        return Integer.toString(Integer.parseInt(id.substring(id.length()-3),16));
    }
    private static Set<String> wanted(Set<String> ids)throws IOException {
        Set<String> names=new TreeSet<>();
        for(String id:ids)if(id.startsWith("3/"))names.add(index(id));
        return names;
    }
    private static Set<String> active(File game)throws IOException {
        File root=new File(game,"aoc");
        Set<String> names=new TreeSet<>();
        if(!root.exists())return names;
        File[] list=root.listFiles();
        if(list==null)throw new IOException("Cannot read installed DLC.");
        for(File f:list)if(f.isDirectory() && f.getName().matches("[0-9]{1,4}"))names.add(f.getName());
        return names;
    }
    static boolean matches(File game,Set<String> ids){
        try{return wanted(ids).equals(active(game));}
        catch(IOException e){return false;}
    }
    static Set<String> missing(File game,Set<String> ids)throws IOException {
        Set<String> need=new TreeSet<>();
        for(String id:ids)if(id.startsWith("3/")){
            String i=index(id);
            if(!new File(game,"aoc/"+i).isDirectory() && !new File(game,"inactive-dlc/"+i).isDirectory())need.add(id);
        }
        return need;
    }
    static synchronized void activate(File game,File stage,Set<String> ids)throws IOException {
        Set<String> targets=wanted(ids), old=active(game);
        if(targets.equals(old))return;
        File on=new File(game,"aoc"),off=new File(game,"inactive-dlc");
        Files.createDirectories(on.toPath());
        Files.createDirectories(off.toPath());
        // Commit each complete directory with a same-volume rename. After a
        // process interruption the next Start reconciles the actual directories.
        Map<File,File> changes=new LinkedHashMap<>();
        for(String i:targets)if(!old.contains(i)){
            File input=new File(off,i);
            if(!input.isDirectory() && stage!=null)input=new File(stage,"aoc/"+i);
            if(!input.isDirectory())throw new IOException("Missing DLC "+i+". Select its NSP again.");
            changes.put(input,new File(on,i));
        }
        for(String i:old)if(!targets.contains(i))changes.put(new File(on,i),new File(off,i));
        for(File target:changes.values())if(target.exists())throw new IOException("Conflicting DLC folders. No files replaced.");
        Deque<File> moved=new ArrayDeque<>();
        try{
            for(Map.Entry<File,File> entry:changes.entrySet()){
                Files.move(entry.getKey().toPath(),entry.getValue().toPath());
                moved.push(entry.getKey());
            }
            if(!matches(game,ids))throw new IOException("DLC selection could not be applied.");
        }catch(IOException failure){
            for(File from:moved)try{Files.move(changes.get(from).toPath(),from.toPath());}
            catch(IOException rollback){failure.addSuppressed(rollback);}
            throw failure;
        }
    }
}
