import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.*;
import java.util.*;

/** Reconstructs read-only NSO memory images on the PC to inventory ELF64 fixups. */
public final class InspectRelocations {
    private static int range(long offset, long size, int limit) throws IOException {
        if (offset < 0 || size < 0 || size > limit || offset > limit-size)
            throw new IOException("Module range out of bounds");
        return (int)offset;
    }

    static Map<Integer,Integer> inspect(Path path) throws IOException {
        try (RandomAccessFile file = new RandomAccessFile(path.toFile(),"r")) {
            byte[] header = new byte[256];
            file.readFully(header);
            ByteBuffer h = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
            if (h.getInt(0)!=0x304f534e || h.getInt(4)!=0) throw new IOException("Expected NSO0");
            int limit = 512*1024*1024;
            int end = 0;
            for (int i=0;i<3;i++) {
                int base = 0x10+i*16;
                int size = InspectExeFs.uintSize(h,base+8,limit,"Segment");
                int start = range(Integer.toUnsignedLong(h.getInt(base+4)),size,limit);
                if(start<end) throw new IOException("Overlapping NSO segments");
                end=start+size;
            }
            long bss = Integer.toUnsignedLong(h.getInt(0x3c));
            // BSS occupies address space but contains no relocation tables.
            byte[] image = new byte[end];
            for(int i=0;i<3;i++) {
                byte[] bytes = InspectExeFs.segment(file,h,i);
                System.arraycopy(bytes,0,image,h.getInt(0x14+16*i),bytes.length);
            }
            ByteBuffer b=ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN);
            int text=h.getInt(0x14);
            int mod=range((long)text+b.getInt(range((long)text+4,4,end)),8,end);
            if(b.getInt(mod)!=0x30444f4d) throw new IOException("Expected MOD0");
            int dyn=range((long)mod+b.getInt(mod+4),16,end);
            Map<Long,Long> tags=new HashMap<>();
            for(int p=dyn;;p+=16) {
                range(p,16,end);
                long tag=b.getLong(p);
                if(tag==0) break;
                tags.put(tag,b.getLong(p+8));
            }
            Map<Integer,Integer> types=new TreeMap<>();
            if(tags.getOrDefault(18L,0L)!=0 || tags.getOrDefault(35L,0L)!=0)
                throw new IOException("REL or RELR records require a different decoder");
            if(tags.containsKey(9L) && tags.get(9L)!=24L)
                throw new IOException("Unsupported RELA entry size");
            if(tags.getOrDefault(2L,0L)>0 && tags.getOrDefault(20L,0L)!=7L)
                throw new IOException("Unsupported PLT relocation format");
            countTable(b,tags.getOrDefault(7L,0L),tags.getOrDefault(8L,0L),end+bss,types);
            countTable(b,tags.getOrDefault(23L,0L),tags.getOrDefault(2L,0L),end+bss,types);
            return types;
        }
    }

    static void countTable(ByteBuffer image,long offset,long bytes,long memorySize,Map<Integer,Integer> types)
            throws IOException {
        int start=range(offset,bytes,image.capacity());
        if(bytes%24!=0) throw new IOException("Partial RELA record");
        for(int p=start;p<start+bytes;p+=24) {
            int type=image.getInt(p+8);
            long target=image.getLong(p);
            if(type!=0 && (target<0 || target>=memorySize)) throw new IOException("Relocation target outside image");
            types.merge(type,1,Integer::sum);
        }
    }

    public static void main(String[] args) throws IOException {
        if(args.length!=1) throw new IllegalArgumentException("Expected ExeFS directory");
        Path directory=Path.of(args[0]);
        var metadata=InspectExeFs.processInfo(Files.readAllBytes(directory.resolve("main.npdm")));
        if(!metadata.arm64()) throw new IOException("AArch64 process required");
        try(var files=Files.list(directory)) {
            for(Path file:files.filter(p -> p.getFileName().toString().matches("main|rtld|sdk|subsdk[0-9]+"))
                    .sorted().toList()) System.out.println(file.getFileName()+"  ELF64 relocation counts: "+inspect(file));
        }
    }
}
