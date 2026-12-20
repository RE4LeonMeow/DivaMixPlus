package org.megamix.launcher;

import android.os.Process;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import java.io.*;
import java.nio.file.*;

/** Maps the fixed game revision for the duration of a startup attempt. */
final class MappedGame implements AutoCloseable {
    private static final String[] ORDER={"rtld","main","subsdk0","subsdk1","subsdk2","sdk"};
    private final long address, length;

    private MappedGame(long address,long length) { this.address=address; this.length=length; }

    static MappedGame open(Path directory,Path cache) throws IOException, ErrnoException {
        if(!Process.is64Bit()) throw new IOException("The game needs a 64-bit Android process.");
        long page=Os.sysconf(OsConstants._SC_PAGESIZE);
        if(page<=0) throw new IOException("Could not determine Android page size.");
        NsoImage[] layouts=new NsoImage[ORDER.length];
        long[] offsets=new long[ORDER.length];
        long total=0;
        for(int i=0;i<ORDER.length;i++) {
            try(RandomAccessFile source=new RandomAccessFile(directory.resolve(ORDER[i]).toFile(),"r")) {
                layouts[i]=new NsoImage(source);
                offsets[i]=total;
                total+=NsoImage.align(layouts[i].span,page);
            }
        }
        // Anonymous pages provide zeroed BSS even when the main module reserves several GiB.
        long base=Os.mmap(0,total,OsConstants.PROT_READ,OsConstants.MAP_PRIVATE|OsConstants.MAP_ANONYMOUS,null,0);
        MappedGame game=new MappedGame(base,total);
        boolean mapped=false;
        try {
            for(int i=0;i<ORDER.length;i++) {
                Path temp=Files.createTempFile(cache,"module-",".img");
                try(RandomAccessFile backing=new RandomAccessFile(temp.toFile(),"rw");
                    RandomAccessFile source=new RandomAccessFile(directory.resolve(ORDER[i]).toFile(),"r")) {
                    // Android keeps the inode alive while mapped. Process exit releases it.
                    Files.delete(temp);
                    layouts[i].write(source,backing);
                    long bytes=NsoImage.align(layouts[i].initialized,page);
                    backing.setLength(bytes);
                    Os.mmap(base+offsets[i],bytes,OsConstants.PROT_READ,
                            OsConstants.MAP_FIXED|OsConstants.MAP_PRIVATE,backing.getFD(),0);
                } finally { Files.deleteIfExists(temp); }
            }
            mapped=true;
            return game;
        } finally { if(!mapped) game.close(); }
    }

    long span() { return length; }
    @Override public void close() throws ErrnoException { Os.munmap(address,length); }
}