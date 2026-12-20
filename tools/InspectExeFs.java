import java.io.EOFException;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

/** PC-side inspection of the ELF64 dynamic symbol tables in Switch NSO0 modules. */
public final class InspectExeFs {
    private static final int MAX_RODATA = 256 * 1024 * 1024;
    record Module(String name, String buildId, boolean hasSymbols,
                  Map<String, Boolean> imports, Set<String> exports) {}

    static int uintSize(ByteBuffer data, int offset, int limit, String field) throws IOException {
        long value = Integer.toUnsignedLong(data.getInt(offset));
        if (value > limit) throw new IOException(field + " exceeds supported bounds");
        return (int)value;
    }

    // Raw LZ4 block lengths use a 4-bit initial value, followed by 255-byte extensions.
    private static int length(ByteBuffer input, int nibble, int remaining) throws IOException {
        long total = nibble;
        if (nibble == 15) {
            int extra;
            do {
                if (!input.hasRemaining()) throw new EOFException("Incomplete LZ4 length");
                extra = Byte.toUnsignedInt(input.get());
                total += extra;
                if (total > remaining) throw new IOException("LZ4 length exceeds output");
            } while (extra == 255);
        }
        if (total > remaining) throw new IOException("LZ4 length exceeds output");
        return (int)total;
    }

    static byte[] decompress(byte[] stored, int size) throws IOException {
        ByteBuffer input = ByteBuffer.wrap(stored).order(ByteOrder.LITTLE_ENDIAN);
        byte[] output = new byte[size];
        int pos = 0;
        while (input.hasRemaining()) {
            int token = Byte.toUnsignedInt(input.get());
            int literals = length(input, token >>> 4, size - pos);
            if (literals > input.remaining()) throw new EOFException("Truncated LZ4 literals");
            input.get(output, pos, literals);
            pos += literals;
            if (!input.hasRemaining()) break;
            if (input.remaining() < 2) throw new EOFException("Missing LZ4 match offset");
            int back = Short.toUnsignedInt(input.getShort());
            if (back == 0 || back > pos) throw new IOException("Invalid LZ4 match offset");
            int match = 4 + length(input, token & 15, size - pos - 4);
            for (int i = 0; i < match; i++, pos++) output[pos] = output[pos - back];
        }
        if (pos != size) throw new IOException("LZ4 output length mismatch");
        return output;
    }

    static byte[] segment(RandomAccessFile file, ByteBuffer header, int index) throws IOException {
        int flags = header.getInt(0x0c);
        int descriptor = 0x10 + index * 16;
        int size = uintSize(header, descriptor + 8, MAX_RODATA, "Segment");
        boolean compressed = (flags & (1 << index)) != 0;
        if (compressed && (flags & 0x80) != 0) throw new IOException("Unsupported NSO compression");
        int storedSize = compressed ? uintSize(header, 0x60 + 4*index, MAX_RODATA, "Compressed segment") : size;
        long offset = Integer.toUnsignedLong(header.getInt(descriptor));
        if ((storedSize > 0 && offset < 0x100) || offset + storedSize > file.length())
            throw new IOException("Segment lies outside module");
        file.seek(offset);
        byte[] stored = new byte[storedSize];
        file.readFully(stored);
        byte[] result = compressed ? decompress(stored, size) : stored;
        if ((flags & (8 << index)) != 0) {
            try {
                int digestOffset = 0xa0 + 32*index;
                byte[] expected = Arrays.copyOfRange(header.array(), digestOffset, digestOffset+32);
                if (!MessageDigest.isEqual(expected, MessageDigest.getInstance("SHA-256").digest(result)))
                    throw new IOException("Segment SHA-256 mismatch");
            } catch (NoSuchAlgorithmException e) { throw new AssertionError(e); }
        }
        return result;
    }

    static Module read(Path path) throws IOException {
        try (RandomAccessFile file = new RandomAccessFile(path.toFile(), "r")) {
            byte[] raw = new byte[256];
            file.readFully(raw);
            ByteBuffer h = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
            if (h.getInt(0) != 0x304f534e || h.getInt(4) != 0) throw new IOException("Unsupported NSO0 header");
            byte[] ro = segment(file,h,1);
            int strings = uintSize(h,0x90,ro.length,".dynstr offset");
            int stringsSize = uintSize(h,0x94,ro.length-strings,".dynstr size");
            int symbols = uintSize(h,0x98,ro.length,".dynsym offset");
            int symbolsSize = uintSize(h,0x9c,ro.length-symbols,".dynsym size");
            if (symbolsSize % 24 != 0) throw new IOException("Partial ELF64 symbol");
            Map<String, Boolean> imports = new TreeMap<>();
            Set<String> exports = new TreeSet<>();
            ByteBuffer table = ByteBuffer.wrap(ro).order(ByteOrder.LITTLE_ENDIAN);
            for (int p = symbols; p < symbols + symbolsSize; p += 24) {
                int binding = Byte.toUnsignedInt(ro[p+4]) >>> 4;
                if (binding != 1 && binding != 2) continue;
                int nameOffset = uintSize(table,p,stringsSize,"Symbol name");
                if (nameOffset == 0) continue;
                int start = strings + nameOffset;
                int end = start;
                while (end < strings + stringsSize && ro[end] != 0) end++;
                if (end == strings + stringsSize) throw new IOException("Unterminated symbol name");
                String name = new String(ro,start,end-start,StandardCharsets.UTF_8);
                int visibility = ro[p+5] & 3;
                if (table.getShort(p+6) == 0) imports.merge(name, binding == 2, (a,b) -> a && b);
                else if (visibility == 0 || visibility == 3) exports.add(name);
            }
            return new Module(path.getFileName().toString(), HexFormat.of().formatHex(raw,0x40,0x60),
                    symbolsSize != 0, imports, exports);
        }
    }

    record ProcessInfo(long programId, boolean arm64, List<String> services) {}

    static ProcessInfo processInfo(byte[] bytes) throws IOException {
        ByteBuffer data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        if (bytes.length < 0x80 || data.getInt(0) != 0x4154454d)
            throw new IOException("Invalid main.npdm META header");
        int aci = uintSize(data,0x70,bytes.length,"ACI0 offset");
        int size = uintSize(data,0x74,bytes.length-aci,"ACI0 size");
        if (aci < 0x80 || size < 0x40 || data.getInt(aci) != 0x30494341)
            throw new IOException("Invalid main.npdm ACI0 header");
        int offset = uintSize(data,aci+0x28,size,"Service table offset");
        int length = uintSize(data,aci+0x2c,size-offset,"Service table size");
        int end = aci + offset + length;
        List<String> services = new ArrayList<>();
        for (int p = aci+offset; p < end;) {
            int flags = Byte.toUnsignedInt(bytes[p++]);
            int count = 1 + (flags & 7);
            if ((flags & 0x78) != 0 || count > end-p) throw new IOException("Invalid service entry");
            String name = new String(bytes,p,count,StandardCharsets.US_ASCII);
            services.add(((flags & 0x80) == 0 ? "access " : "host ") + name);
            p += count;
        }
        return new ProcessInfo(data.getLong(aci+0x10),(bytes[0xc] & 1) != 0,services);
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 1) throw new IllegalArgumentException("Expected the path to one extracted ExeFS directory");
        Path dir = Path.of(args[0]);
        if (!Files.isRegularFile(dir.resolve("main"))) throw new IOException("ExeFS is missing main");
        Path metadata = dir.resolve("main.npdm");
        if (Files.exists(metadata)) {
            if (Files.size(metadata) > 1024*1024) throw new IOException("Oversized process metadata");
            ProcessInfo process = processInfo(Files.readAllBytes(metadata));
            System.out.printf("program=%016x  ISA=%s%n",process.programId(),process.arm64() ? "AArch64" : "AArch32");
            for (String service : process.services()) System.out.println("declared service: " + service);
            if (!process.arm64()) throw new IOException("ELF64 import inspection requires an AArch64 program");
        } else {
            System.out.println("main.npdm absent; assuming ELF64 for import inspection.");
        }
        List<Module> modules = new ArrayList<>();
        Map<String,Set<String>> providers = new TreeMap<>();
        try (Stream<Path> entries = Files.list(dir)) {
            for (Path entry : entries.filter(p -> p.getFileName().toString().matches("main|rtld|sdk|subsdk[0-9]+"))
                    .sorted().toList()) {
                Module m;
                try { m = read(entry); }
                catch (IOException e) { throw new IOException(entry.getFileName() + ": " + e.getMessage(), e); }
                modules.add(m);
                for (String name : m.exports()) providers.computeIfAbsent(name,k -> new TreeSet<>()).add(m.name());
            }
        }
        for (Module m : modules) {
            System.out.printf("%s  build=%s  imports=%d  exports=%d%s%n",m.name(),m.buildId(),
                m.imports().size(),m.exports().size(),m.hasSymbols() ? "" : "  (no header-declared symbols)");
        }
        System.out.println("module\tbinding\tsymbol\texporting modules");
        for (Module m : modules) {
            for (var entry : m.imports().entrySet()) {
                var matches = providers.get(entry.getKey());
                System.out.printf("%s\t%s\t%s\t%s%n",m.name(),entry.getValue() ? "weak" : "global",
                        entry.getKey(),matches == null ? "(none found)" : String.join(",",matches));
            }
        }
    }
}
