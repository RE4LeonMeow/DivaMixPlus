package org.megamix.launcher;

import java.io.*;
import java.nio.file.*;
import java.util.*;

public final class PackCopyTest {
    public static void main(String[] args)throws Exception{
        Path parent=Files.createTempDirectory("divamix-move-");
        try{
            Path from=Files.createDirectory(parent.resolve("from"));
            Path to=Files.createDirectory(parent.resolve("to"));
            Path data=Files.createDirectories(from.resolve("RomFS/rom")).resolve("test.bin");
            byte[] pattern=new byte[1048719];
            new Random(39).nextBytes(pattern);
            Files.write(data,pattern);
            Files.createFile(from.resolve("empty"));
            long[] seen={0};
            PackCopy.verified(from,to,(n,total)->{
                if(n<=seen[0]||total!=pattern.length)throw new AssertionError();
                seen[0]=n;
            });
            Path copy=to.resolve(from.relativize(data));
            if(seen[0]!=pattern.length || !Files.exists(to.resolve("empty"))
                    || Files.mismatch(data,copy)!=-1)throw new AssertionError();
            try{
                PackCopy.verified(from,to,(n,total)->{});
                throw new AssertionError();
            }catch(FileAlreadyExistsException ok){}
            try{
                PackCopy.verified(from,Files.createDirectory(parent.resolve("abort")),
                    (n,total)->{throw new UncheckedIOException(new IOException("Card disconnected"));});
                throw new AssertionError();
            }catch(UncheckedIOException ok){}
            if(!Arrays.equals(pattern,Files.readAllBytes(data)))throw new AssertionError();
            System.out.println("Copy, verification, collision and interrupted-copy tests passed.");
        }finally{
            try(var paths=Files.walk(parent)){
                for(Path p:paths.sorted(Comparator.reverseOrder()).toList())Files.delete(p);
            }
        }
    }
}
