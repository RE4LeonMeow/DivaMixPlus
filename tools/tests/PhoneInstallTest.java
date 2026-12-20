package org.megamix.launcher;

import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/** Integration test for a private build. Input: base NSP, update NSP, APK,
 * scratch directory. Reads the test keyset from standard input only. */
public class PhoneInstallTest {
    public static void main(String[] args) throws Exception {
        Properties keys=UpdateExeFs.readKeys(System.in);
        Path work=Files.createTempDirectory(Paths.get(args[3]),"install-");
        try (FileChannel game=FileChannel.open(Paths.get(args[0]));
             FileChannel update=FileChannel.open(Paths.get(args[1]));
             ZipFile apk=new ZipFile(args[2])) {
            RomData rom=new RomData(game,update,keys);
            rom.index();
            System.out.println("Indexed "+rom.files.size()+" files, "+rom.total+" bytes.");
            for(Long offset:rom.items.keySet()){
                long length=rom.items.get(offset).get(0).size;
                if(length>0)rom.bytes(offset,Math.min(length,128));
            }
            Path input=work.resolve("exefs");
            UpdateExeFs.extract(update,keys,null,input);
            if(!UpdateExeFs.verified(input))throw new IOException("Input module verification failed.");
            ModuleRecipe.install(input,work,apk.getInputStream(apk.getEntry("assets/installer/install.dmp")));
            for(String module:ModuleRecipe.NAMES)
                for(String part:new String[]{"cuts","fixups","gates","obs","sites"})
                    if(apk.getEntry("assets/installer/"+module+"."+part+".tsv").getSize()<=0)
                        throw new IOException("Missing support table");
            if(apk.getEntry("assets/installer/shaders.dmsv").getSize()<12)
                throw new IOException("Shader bundle missing.");
            System.out.println("All module hashes, support table sizes and shader bundle presence passed.");
        } finally {
            clear(work.toFile());
        }
    }
    private static void clear(File dir) throws IOException {
        File[] children=dir.listFiles();
        if(children!=null)for(File entry:children)clear(entry);
        Files.deleteIfExists(dir.toPath());
    }
}
