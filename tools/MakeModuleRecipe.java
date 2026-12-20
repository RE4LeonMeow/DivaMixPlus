package org.megamix.launcher;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.GZIPOutputStream;

/** Build the local, title-specific installer without bundling full executables. */
public class MakeModuleRecipe {
    public static void main(String[] args) throws Exception {
        Path input=Paths.get(args[0]), output=Paths.get(args[1]), tmp=Paths.get(args[2]);
        Path data=tmp.resolve("install.dmp");
        try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(Files.newOutputStream(data))))){
            out.writeInt(ModuleRecipe.MAGIC);
            for(String name:ModuleRecipe.NAMES){
                Path source=tmp.resolve("image"),patched=output.resolve(name+".patched.bin");
                ModuleRecipe.initialize(input.resolve(name),source);
                byte[] b=Files.readAllBytes(patched),a=Arrays.copyOf(Files.readAllBytes(source),b.length);
                out.write(ModuleRecipe.hash(patched));out.writeInt(b.length);
                for(int p=0;p<b.length;){
                    if(a[p]==b[p]){p++;continue;}
                    int start=p,last=p;
                    while(p<b.length && p-last<9){if(a[p]!=b[p])last=p;p++;}
                    // Store the change mask only, including zeroes in short unchanged gaps.
                    out.writeInt(start);out.writeInt(last-start+1);
                    for(int i=start;i<=last;i++)out.writeByte(a[i]^b[i]);
                }
                out.writeInt(-1);
            }
        }
        ModuleRecipe.install(input,tmp,Files.newInputStream(data));
        System.out.println("Verified all five rewritten modules against local porter output. Recipe bytes "+Files.size(data));
    }
}
