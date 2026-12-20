package org.megamix.launcher;

import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.zip.GZIPInputStream;

/** Apply verified differences to initialized NSO images supplied by the player's update. */
final class ModuleRecipe {
    static final int MAGIC=0x444d5032; // DMP2, per-byte XOR masks
    static final String[] NAMES={"main","sdk","subsdk0","subsdk1","subsdk2"};
    static void initialize(Path source,Path dest) throws IOException {
        try(RandomAccessFile from=new RandomAccessFile(source.toFile(),"r");
            RandomAccessFile to=new RandomAccessFile(dest.toFile(),"rw")){
            to.setLength(0);
            new NsoImage(from).write(from,to);
        }
    }
    static byte[] hash(Path file) throws IOException,GeneralSecurityException {
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        try(InputStream in=Files.newInputStream(file)){
            byte[] buf=new byte[131072];
            for(int n;(n=in.read(buf))!=-1;)sha.update(buf,0,n);
        }
        return sha.digest();
    }
    static void install(Path input,Path output,InputStream data) throws Exception {
        try(DataInputStream recipe=new DataInputStream(new BufferedInputStream(new GZIPInputStream(data,65536),65536))){
            if(recipe.readInt()!=MAGIC)throw new IOException("Unknown module recipe.");
            for(String name:NAMES){
                Path result=output.resolve(name+".patched.bin");
                initialize(input.resolve(name),result);
                byte[] hash=new byte[32];recipe.readFully(hash);
                try(RandomAccessFile f=new RandomAccessFile(result.toFile(),"rw")){
                    int size=UpdateExeFs.checked(recipe.readInt(),64<<20);
                    f.setLength(size);
                    byte[] buf=new byte[65536],mask=new byte[65536];
                    for(int offset;(offset=recipe.readInt())!=-1;){
                        int len=UpdateExeFs.checked(recipe.readInt(),size);
                        if(offset<0 || offset>size-len)throw new IOException("Invalid module recipe.");
                        f.seek(offset);
                        while(len>0){
                            int n=Math.min(len,buf.length);
                            recipe.readFully(mask,0,n);
                            long pos=f.getFilePointer();
                            f.readFully(buf,0,n);
                            f.seek(pos);
                            for(int i=0;i<n;i++)buf[i]^=mask[i];
                            f.write(buf,0,n);len-=n;
                        }
                    }
                }
                if(!MessageDigest.isEqual(hash,hash(result)))throw new IOException("Mismatch restoring "+name);
            }
            if(recipe.read()!=-1)throw new IOException("Invalid module recipe length.");
        }
    }
}
