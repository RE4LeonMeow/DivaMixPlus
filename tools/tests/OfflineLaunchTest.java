package org.megamix.launcher;

import android.content.*;
import java.io.*;
import java.lang.reflect.Proxy;
import java.nio.file.*;
import java.util.*;

/** Run in app_process with the signed APK on the class path. Synthetic data only. */
public final class OfflineLaunchTest extends ContextWrapper {
    final File root;
    final Map<String,Object> settings=new HashMap<>();
    final SharedPreferences prefs=(SharedPreferences)Proxy.newProxyInstance(
        getClass().getClassLoader(),new Class<?>[]{SharedPreferences.class},(p,m,a)->{
            switch(m.getName()){
                case "getAll":return settings;
                case "getString":
                case "getStringSet":return settings.getOrDefault(a[0],a[1]);
                default:throw new AssertionError(m.getName());
            }
        });
    OfflineLaunchTest(File root){super(null);this.root=root;}
    public File getExternalFilesDir(String type){return root;}
    public SharedPreferences getSharedPreferences(String name,int mode){return prefs;}
    public ContentResolver getContentResolver(){throw new AssertionError("Reopened deleted source");}
    void expect(boolean ready){
        if(PreparedGame.matches(this,prefs)!=ready)throw new AssertionError("Expected launchable="+ready);
    }
    void test() throws Exception {
        String pack="pack-"+UUID.randomUUID();
        File game=new File(root,pack);
        settings.put("preparedDir",pack);
        Set<String> installed=new HashSet<>(Arrays.asList(PreparedGame.BASE,PreparedGame.UPDATE));
        settings.put("preparedIds",installed);
        for(String id:installed)settings.put(id,"content://removed/package");
        expect(false);
        if(!new File(game,"RomFS").mkdirs() || !new File(game,"mods").mkdir())throw new IOException();
        for(String name:new String[]{"nx2a-data.json","shaders.dmsv"})
            Files.write(new File(game,name).toPath(),new byte[]{1});
        for(String module:ModuleRecipe.NAMES)
            for(String suffix:new String[]{".patched.bin",".fixups.tsv",".gates.tsv",".sites.tsv",".cuts.tsv",".obs.tsv"})
                Files.write(new File(game,"mods/"+module+suffix).toPath(),new byte[]{1});
        expect(true);
        String dlc="3/01001cc00fa1b00a";
        settings.put(dlc,"content://removed/add-on");
        expect(false);
        installed.add(dlc);
        expect(false);
        Files.createDirectories(game.toPath().resolve("aoc/10"));
        expect(true);
        Files.delete(game.toPath().resolve("mods/main.fixups.tsv"));
        expect(false);
        System.out.println("Offline launch check passed. Missing modules, changed DLC and missing DLC rejected.");
    }
    public static void main(String[] args) throws Exception {
        File dir=Files.createTempDirectory(Paths.get(args[0]),"offline-").toFile();
        try { new OfflineLaunchTest(dir).test(); }
        finally {PreparedGame.remove(dir);}
    }
}
