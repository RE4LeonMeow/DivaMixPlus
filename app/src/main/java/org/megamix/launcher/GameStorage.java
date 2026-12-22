package org.megamix.launcher;

import android.content.*;
import android.os.Environment;
import java.io.*;
import java.util.UUID;

final class GameStorage {
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("library",0);}
    static boolean card(Context c){return !prefs(c).getString("storageRoot","").isEmpty();}
    static File removable(Context c){
        String saved=prefs(c).getString("storageRoot","");
        for(File dir:c.getExternalFilesDirs(null)){
            if(dir==null || dir.equals(c.getExternalFilesDir(null)))continue;
            if(!saved.isEmpty()&&!saved.equals(dir.getAbsolutePath()))continue;
            if(Environment.isExternalStorageRemovable(dir) && Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState(dir))
                    && dir.isDirectory() && dir.canWrite())return dir;
        }
        return null;
    }
    static File root(Context c){return card(c)?removable(c):c.getExternalFilesDir(null);}
    static String change(Context c,boolean toCard,PackCopy.Progress progress)throws IOException{
        synchronized(PreparedGame.class){
            if(card(c)==toCard)return "Storage is already selected.";
            File previous=root(c),target=toCard?removable(c):c.getExternalFilesDir(null);
            if(target==null || previous==null || previous.equals(target))throw new IOException("Connect the original SD card and retry.");
            SharedPreferences p=prefs(c);
            File old=PreparedGame.folder(c);
            String key=toCard?target.getAbsolutePath():"";
            if(!PreparedGame.ready(old)){
                if(!previous.equals(old)||new File(old,"RomFS").exists())throw new IOException("Check the installed game before switching storage.");
                if(!p.edit().putString("storageRoot",key).commit())throw new IOException("Could not save the storage choice.");
                return "New game installations will use "+(toCard?"the SD card.":"internal storage.");
            }
            if(old.equals(previous))throw new IOException("This older installation uses a shared folder. Import a prepared game into a dedicated pack before moving it.");
            File stage=new File(target,"pack-"+UUID.randomUUID());
            if(!stage.mkdir())throw new IOException("Cannot create the destination pack.");
            boolean committed=false;
            try{
                PackCopy.verified(old.toPath(),stage.toPath(),progress);
                if(!PreparedGame.ready(stage) || !target.equals(toCard?removable(c):c.getExternalFilesDir(null)))
                    throw new IOException("The new copy is incomplete. Keep the original storage attached.");
                if(!p.edit().putString("storageRoot",key).putString("preparedDir",stage.getName()).commit()){
                    p.edit().putString("storageRoot",toCard?"":previous.getAbsolutePath()).putString("preparedDir",old.getName()).commit();
                    throw new IOException("Could not save the new location.");
                }
                committed=true;
            }finally{if(!committed)PreparedGame.remove(stage);}
            if(old.getParentFile().equals(previous) && old.getName().matches("pack-[0-9a-f-]{36}"))PreparedGame.remove(old);
            return old.exists()?"Verified new game data. Some old files could not be removed.":"Game and installed DLC moved and verified.";
        }
    }
}
