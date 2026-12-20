package org.megamix.launcher;

import java.io.*;
import java.nio.*;
import java.security.*;
import java.util.Arrays;

/** Builds the initialized portion of a verified US 1.0.6 module at its NSO virtual offsets. */
final class NsoImage {
    private static final int LIMIT = 32 * 1024 * 1024;
    final ByteBuffer header;
    final int initialized;
    final long span;

    NsoImage(RandomAccessFile source) throws IOException {
        byte[] raw=new byte[256];
        source.seek(0);
        source.readFully(raw);
        header=ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
        if(header.getInt()!=0x304f534e || header.getInt()!=0) throw new IOException("Expected an NSO0 executable.");
        int end=0;
        for(int i=0;i<3;i++) {
            int p=0x10+16*i;
            int start=header.getInt(p+4), size=header.getInt(p+8);
            if(start<end || size<0 || start>LIMIT-size) throw new IOException("Invalid NSO segment range.");
            end=start+size;
        }
        initialized=end;
        span=end+Integer.toUnsignedLong(header.getInt(0x3c));
        if(initialized==0 || header.getInt(0x14)!=0) throw new IOException("Invalid NSO text range.");
    }

    private static int length(ByteBuffer input,int first,int max) throws IOException {
        long size=first;
        if(first==15) {
            int more;
            do {
                if(!input.hasRemaining()) throw new EOFException("Incomplete LZ4 length.");
                more=input.get()&255;
                size+=more;
            } while(more==255 && size<=max);
        }
        if(size>max) throw new IOException("Invalid LZ4 length.");
        return (int)size;
    }

    private static byte[] inflate(byte[] stored,int size) throws IOException {
        byte[] data=new byte[size];
        int pos=0;
        ByteBuffer in=ByteBuffer.wrap(stored).order(ByteOrder.LITTLE_ENDIAN);
        while(in.hasRemaining()) {
            int token=in.get()&255;
            int literals=length(in,token>>>4,size-pos);
            if(literals>in.remaining()) throw new EOFException("Incomplete LZ4 literals.");
            in.get(data,pos,literals);
            pos+=literals;
            if(!in.hasRemaining()) break;
            if(in.remaining()<2) throw new EOFException("Missing LZ4 offset.");
            int distance=in.getShort()&65535;
            if(distance==0 || distance>pos) throw new IOException("Invalid LZ4 offset.");
            int match=4+length(in,token&15,size-pos-4);
            // Seed with existing bytes, then double the available repeating prefix.
            int copied=Math.min(distance,match);
            System.arraycopy(data,pos-distance,data,pos,copied);
            while(copied<match) {
                int n=Math.min(copied,match-copied);
                System.arraycopy(data,pos,data,pos+copied,n);
                copied+=n;
            }
            pos+=match;
        }
        if(pos!=size) throw new IOException("Incomplete LZ4 segment.");
        return data;
    }

    void write(RandomAccessFile source,RandomAccessFile image) throws IOException {
        if(image.length()!=0) throw new IOException("Expected an empty module image.");
        int flags=header.getInt(0x0c);
        if((flags&0x80)!=0) throw new IOException("Unsupported NSO compression.");
        for(int i=0;i<3;i++) {
            int p=0x10+i*16, size=header.getInt(p+8);
            boolean compressed=(flags&(1<<i))!=0;
            int stored=compressed ? header.getInt(0x60+4*i) : size;
            long offset=Integer.toUnsignedLong(header.getInt(p));
            if(stored<0 || stored>LIMIT || offset<256 || offset>source.length()-stored)
                throw new IOException("Invalid NSO segment extent.");
            byte[] data=new byte[stored];
            source.seek(offset);
            source.readFully(data);
            if(compressed) data=inflate(data,size);
            if((flags&(8<<i))!=0) {
                int digest=0xa0+32*i;
                byte[] expected=Arrays.copyOfRange(header.array(),digest,digest+32);
                try {
                    if(!MessageDigest.isEqual(expected,MessageDigest.getInstance("SHA-256").digest(data)))
                        throw new IOException("Decoded NSO segment hash mismatch.");
                } catch(NoSuchAlgorithmException e) { throw new AssertionError(e); }
            }
            image.seek(header.getInt(p+4));
            image.write(data);
        }
        image.setLength(initialized);
    }

    static long align(long size,long pageSize) {
        return ((size+pageSize-1)/pageSize)*pageSize;
    }
}