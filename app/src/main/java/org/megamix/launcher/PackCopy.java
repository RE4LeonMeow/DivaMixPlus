package org.megamix.launcher;

import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;

final class PackCopy {
    interface Progress {void update(long done,long total);}
    private static long scan(Path base,Path dir,List<Path> files)throws IOException{
        long size=0;
        try(DirectoryStream<Path> children=Files.newDirectoryStream(dir)){
            for(Path p:children){
                if(Files.isSymbolicLink(p))throw new IOException("Unexpected link in game data.");
                if(Files.isDirectory(p))size+=scan(base,p,files);
                else if(Files.isRegularFile(p)){files.add(base.relativize(p));size+=Files.size(p);}
                else throw new IOException("Unsupported item in game data.");
            }
        }
        return size;
    }
    static void verified(Path from,Path to,Progress progress)throws IOException{
        List<Path> files=new ArrayList<>();
        long size=scan(from,from,files),done=0;
        if(size==0 || to.toFile().getUsableSpace()<size+(128L<<20))throw new IOException("Not enough space for the installed game.");
        MessageDigest hash;
        try{hash=MessageDigest.getInstance("SHA-256");}catch(NoSuchAlgorithmException e){throw new AssertionError(e);}
        byte[] buffer=new byte[512*1024];
        for(Path rel:files){
            Path in=from.resolve(rel),out=to.resolve(rel);
            Files.createDirectories(out.getParent());
            try(InputStream r=Files.newInputStream(in);OutputStream w=Files.newOutputStream(out,StandardOpenOption.CREATE_NEW)){
                int n;
                while((n=r.read(buffer))!=-1){w.write(buffer,0,n);hash.update(buffer,0,n);done+=n;progress.update(done,size);}
            }
            byte[] expected=hash.digest();
            try(InputStream r=Files.newInputStream(out)){
                int n;while((n=r.read(buffer))!=-1)hash.update(buffer,0,n);
            }
            if(!Arrays.equals(expected,hash.digest()))throw new IOException("Storage verification failed. The original is unchanged.");
        }
        if(done!=size)throw new IOException("Source changed during copy.");
    }
}
