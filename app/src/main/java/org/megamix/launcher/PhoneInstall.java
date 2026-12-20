package org.megamix.launcher;

import android.content.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.*;
import java.nio.file.*;
import java.util.*;

final class PhoneInstall {
    private static FileInputStream open(Context c,String uri) throws IOException {
        ParcelFileDescriptor fd=c.getContentResolver().openFileDescriptor(Uri.parse(uri),"r");
        if(fd==null)throw new IOException("Cannot open the selected package.");
        return new ParcelFileDescriptor.AutoCloseInputStream(fd);
    }
    private static void asset(Context c,File folder,String name) throws IOException {
        try(InputStream in=c.getAssets().open("installer/"+name)){
            Files.copy(in,new File(folder,name).toPath());
        }
    }
    private static void unpack(RomData rom,File root,RomData.Progress callback) throws Exception {
        if(!root.mkdirs())throw new IOException("Cannot create the game data folder.");
        if(root.getUsableSpace()<rom.total+(256L<<20))throw new IOException("Not enough free space to install these files.");
        rom.extract((relative,size)->{
            File file=new File(root,relative);
            File parent=file.getParentFile();
            if(!parent.isDirectory() && !parent.mkdirs())throw new IOException("Cannot create game subdirectory.");
            return Files.newOutputStream(file.toPath(),StandardOpenOption.CREATE_NEW);
        },callback);
    }
    static void run(Context c,File stage,Set<String> ids,Uri keyFile,PreparedGame.Progress progress) throws Exception {
        SharedPreferences prefs=c.getSharedPreferences("library",0);
        Properties keys;
        try(InputStream in=c.getContentResolver().openInputStream(keyFile)){
            if(in==null) throw new IOException("Cannot open prod.keys.");
            keys=UpdateExeFs.readKeys(in);
        }
        // Confirm that every provider supports random access, before copying anything.
        Map<String,Long> sizes=new TreeMap<>();
        boolean addonsOnly=!ids.contains(PreparedGame.BASE) && !ids.contains(PreparedGame.UPDATE);
        long baseBytes=addonsOnly?0:RomData.BYTES;
        long expected=baseBytes;
        for(String id:ids) if(id.startsWith("3/")){
            try(FileInputStream in=open(c,prefs.getString(id,""))){
                RomData dlc=new RomData(in.getChannel(),keys,id.substring(2));dlc.index();
                sizes.put(id,dlc.total);expected=Math.addExact(expected,dlc.total);
            }
        }
        if(stage.getUsableSpace()<expected+(400L<<20))
            throw new IOException("Free at least "+((expected+(400L<<20)+999999999L)/1000000000L)+" GB for installation.");
        final long total=expected;
        progress.bytes(0,total);
        if(!addonsOnly)try(FileInputStream game=open(c,prefs.getString(PreparedGame.BASE,""));
            FileInputStream update=open(c,prefs.getString(PreparedGame.UPDATE,""))){
            RomData rom=new RomData(game.getChannel(),update.getChannel(),keys);rom.index();
            Path input=stage.toPath().resolve("exe-temp");
            UpdateExeFs.extract(update.getChannel(),keys,null,input);
            Path output=Files.createDirectory(stage.toPath().resolve("mods"));
            ModuleRecipe.install(input,output,c.getAssets().open("installer/install.dmp"));
            UpdateExeFs.removePrepared(input);
            for(String module:ModuleRecipe.NAMES)
                for(String part:new String[]{"cuts","fixups","gates","obs","sites"})
                    asset(c,output.toFile(),module+"."+part+".tsv");
            asset(c,stage,"shaders.dmsv");
            asset(c,stage,"nintendo_ext.ttf");
            unpack(rom,new File(stage,"RomFS"),(done,t)->progress.bytes(done,total));
        }
        long done=baseBytes;
        for(String id:sizes.keySet()){
            final long offset=done;
            try(FileInputStream in=open(c,prefs.getString(id,""))){
                RomData dlc=new RomData(in.getChannel(),keys,id.substring(2));dlc.index();
                String index=Integer.toString(Integer.parseInt(id.substring(id.length()-3),16));
                unpack(dlc,new File(stage,"aoc/"+index),(v,t)->progress.bytes(offset+v,total));
                done+=dlc.total;
            }
        }
        if(done!=total)throw new IOException("The selected content changed during setup.");
        if(addonsOnly)return;
        String manifest="{\"title_id\":\"01001CC00FA1A000\",\"version\":\"v393216\",\"parts\":{\"RomFS\":{\"files\":"+
            RomData.FILES+",\"bytes\":"+RomData.BYTES+"}}}";
        Files.write(new File(stage,"nx2a-data.json").toPath(),manifest.getBytes("UTF-8"));
        if(!PreparedGame.ready(stage))throw new IOException("Data validation failed.");
    }
}
