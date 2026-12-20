package org.megamix.launcher;

import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.security.*;
import java.util.Arrays;

/** Expands the port's translated shader modules into the format the Vulkan renderer maps. */
final class ShaderCache {
    interface Progress { void update(int finished, int total); }
    static final String FILE = "divamix-shaders-v1.bin";
    private static final String RECEIPT = "divamix-shaders-v1.sha256";
    private static final int MAGIC = 0x56534d44, HEADER = 12, ENTRY = 32;
    private static native byte[] decode(byte[] compressed, int size) throws IOException;

    private static byte[] hash(Path path) throws IOException {
        MessageDigest h;
        try { h=MessageDigest.getInstance("SHA-256"); }
        catch(NoSuchAlgorithmException e) { throw new AssertionError(e); }
        try(InputStream in=Files.newInputStream(path)) {
            byte[] buf=new byte[128*1024];
            int n;
            while((n=in.read(buf))!=-1) h.update(buf,0,n);
        }
        return h.digest();
    }

    private static byte[] read(RandomAccessFile file,long off,int size) throws IOException {
        if(size<0 || size>64*1024*1024 || off<0 || off>file.length()-size)
            throw new IOException("Invalid shader bundle range.");
        byte[] bytes=new byte[size];
        file.seek(off);
        file.readFully(bytes);
        return bytes;
    }

    static synchronized boolean prepare(Path source,Path dir,Progress progress) throws IOException {
        Files.createDirectories(dir);
        Path cache=dir.resolve(FILE), receipt=dir.resolve(RECEIPT);
        byte[] sourceHash=hash(source);
        if(Files.isRegularFile(cache) && Files.isRegularFile(receipt) && Files.size(receipt)==64) {
            byte[] saved=Files.readAllBytes(receipt);
            if(Arrays.equals(sourceHash,Arrays.copyOfRange(saved,0,32)) &&
                Arrays.equals(hash(cache),Arrays.copyOfRange(saved,32,64))) return false;
        }
        System.loadLibrary("divashader");
        Path temp=dir.resolve(FILE+".part"), note=dir.resolve(RECEIPT+".part");
        try {
            try(RandomAccessFile in=new RandomAccessFile(source.toFile(),"r");
                RandomAccessFile out=new RandomAccessFile(temp.toFile(),"rw")) {
                ByteBuffer header=ByteBuffer.wrap(read(in,0,HEADER)).order(ByteOrder.LITTLE_ENDIAN);
                int magic=header.getInt(),ver=header.getInt(),count=header.getInt();
                if(magic!=MAGIC || (ver!=1 && ver!=2) || count<=0 || count>100000)
                    throw new IOException("Invalid shader bundle header.");
                byte[] index=read(in,HEADER,count*ENTRY);
                ByteBuffer entries=ByteBuffer.wrap(index).order(ByteOrder.LITTLE_ENDIAN);
                out.setLength(0);
                header.putInt(4,1);
                out.write(header.array());
                out.write(index);
                progress.update(0,count);
                long previous=0;
                for(int i=0;i<count;i++) {
                    int p=i*ENTRY;
                    long key=entries.getLong(p);
                    if(i>0 && Long.compareUnsigned(previous,key)>=0) throw new IOException("Invalid shader key order.");
                    previous=key;
                    byte[] spv=read(in,Integer.toUnsignedLong(entries.getInt(p+12)),entries.getInt(p+16));
                    byte[] refl=read(in,Integer.toUnsignedLong(entries.getInt(p+20)),entries.getInt(p+24));
                    int expanded=entries.getInt(p+28);
                    if(expanded!=0) {
                        if(ver!=2 || expanded<20 || expanded>64*1024*1024) throw new IOException("Invalid shader size.");
                        spv=decode(spv,expanded);
                    }
                    if(spv.length<20 || (spv.length&3)!=0 ||
                        ByteBuffer.wrap(spv).order(ByteOrder.LITTLE_ENDIAN).getInt()!=0x07230203)
                        throw new IOException("Invalid SPIR-V module.");
                    long off=out.getFilePointer();
                    if(off+spv.length+refl.length>Integer.MAX_VALUE) throw new IOException("Shader cache is too large.");
                    entries.putInt(p+12,(int)off).putInt(p+16,spv.length)
                        .putInt(p+20,(int)off+spv.length).putInt(p+28,0);
                    out.write(spv);
                    out.write(refl);
                    if((i+1)%16==0 || i+1==count) progress.update(i+1,count);
                }
                out.seek(HEADER);
                out.write(index);
                out.getFD().sync();
            }
            byte[] hashes=ByteBuffer.allocate(64).put(sourceHash).put(hash(temp)).array();
            Files.write(note,hashes);
            Files.move(temp,cache,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            Files.move(note,receipt,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            return true;
        } finally { Files.deleteIfExists(temp); Files.deleteIfExists(note); }
    }

    static synchronized void clear(Path dir,Path game) throws IOException {
        Files.deleteIfExists(dir.resolve(RECEIPT));
        Files.deleteIfExists(dir.resolve(FILE));
        Files.deleteIfExists(game.resolve("vk_pipeline_cache.bin"));
    }
}
