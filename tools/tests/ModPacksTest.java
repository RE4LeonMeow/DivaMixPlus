package org.megamix.launcher;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Run with app_process on Android, where ':' separates absolute overlay paths. */
public final class ModPacksTest {
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }
    private static void clear(File file) throws IOException {
        File[] children=file.listFiles();
        if (children!=null) for (File child:children) clear(child);
        Files.deleteIfExists(file.toPath());
    }
    public static void main(String[] args) throws Exception {
        Path tmp=Files.createTempDirectory(Paths.get(args[0]),"divamix-test-").toRealPath();
        try {
            File pack=tmp.resolve("pack").toFile();
            Path en=tmp.resolve("pack/a/rom_steam_en");
            Path jp=tmp.resolve("pack/a/rom_steam");
            Path other=tmp.resolve("pack/b/romfs");
            Path first=tmp.resolve("first");
            for (Path dir:Arrays.asList(en,jp,other,first)) Files.createDirectories(dir.resolve("rom"));
            Path config=pack.toPath().resolve("config.toml");
            Files.write(config,("\ufeffenabled = false\ninclude = [ 'a', # test\n \"b\", 'a', ]\n"+
                "[section]\nenabled = true\n").getBytes("UTF-8"));
            check(!ModPacks.enabled(ModPacks.config(pack)));
            check(ModPacks.enabled(ModPacks.config(first.toFile())));
            check(ModPacks.roots(pack,true).equals(Arrays.asList(jp.toFile(),other.toFile())));
            check(ModPacks.layers(Arrays.asList(first.toFile(),pack),false).equals(first+":"+en+":"+other));
            for (String invalid:new String[]{"../first","..\\first",first.toString(),"a:b","missing"}) {
                Files.write(config,("include=['"+invalid+"']").getBytes("UTF-8"));
                try { ModPacks.roots(pack,false); throw new AssertionError(invalid); }
                catch (IOException expected) { }
            }
            System.out.println("Mod config, language, priority and invalid paths passed.");
            if(args.length>1){
                File folder=new File(args[1]);
                System.out.println("Enabled by default: "+ModPacks.enabled(ModPacks.config(folder)));
                System.out.println("Resolved overlay: "+ModPacks.layers(Collections.singletonList(folder),false));
                for(File root:ModPacks.roots(folder,false)){
                    File songDb=new File(root,"rom/mod_pv_db.txt");
                    if(songDb.isFile())System.out.println("Additional song database detected. Overlay alone cannot register songs.");
                }
            }
        } finally { clear(tmp.toFile()); }
    }
}
