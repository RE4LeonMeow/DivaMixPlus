import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;

/** Generated NSO0 fixture with an ELF64 import and export; no game bytes required. */
public final class InspectExeFsTest {
    static void require(boolean value) {
        if (!value) throw new AssertionError();
    }

    interface Checked { void run() throws IOException; }
    static void rejected(Checked action) throws IOException {
        try { action.run(); } catch (IOException expected) { return; }
        throw new AssertionError("Invalid input accepted");
    }

    static byte[] module(boolean compressed) throws Exception {
        byte[] ro = new byte[96];
        byte[] names = "\0imported\0provided\0".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(names, 0, ro, 0, names.length);
        ByteBuffer table = ByteBuffer.wrap(ro).order(ByteOrder.LITTLE_ENDIAN);
        int first = 24 + 24; // skip ELF64 null symbol
        table.putInt(first,1).put(first+4,(byte)0x22);
        table.putInt(first+24,10).put(first+28,(byte)0x12).putShort(first+30,(short)1);
        ByteBuffer nso = ByteBuffer.allocate(256+ro.length+(compressed ? 2 : 0)).order(ByteOrder.LITTLE_ENDIAN);
        nso.putInt(0,0x304f534e).putInt(12,compressed ? 0x12 : 0x10);
        nso.putInt(0x20,256).putInt(0x28,ro.length).putInt(0x64,nso.capacity()-256);
        nso.putInt(0x94,names.length).putInt(0x98,24).putInt(0x9c,72);
        nso.position(0xc0);
        nso.put(MessageDigest.getInstance("SHA-256").digest(ro));
        nso.position(256);
        if (compressed) nso.put((byte)0xf0).put((byte)(ro.length-15));
        nso.put(ro);
        return nso.array();
    }

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("divamix-nso");
        Path main = dir.resolve("main");
        try {
            for (boolean compressed : new boolean[]{true,false}) {
                byte[] fixture = module(compressed);
                Files.write(main,fixture);
                var result = InspectExeFs.read(main);
                require(result.imports().size() == 1 && result.imports().get("imported"));
                require(result.exports().size() == 1 && result.exports().contains("provided"));
                fixture[fixture.length-1] ^= 1;
                Files.write(main,fixture);
                rejected(() -> InspectExeFs.read(main));
            }
            byte[] truncated = Arrays.copyOf(module(false), 257);
            Files.write(main,truncated);
            rejected(() -> InspectExeFs.read(main));
            // Offset one copies bytes produced during the same match.
            byte[] block = {0x13,'a',1,0,0x50,'b','c','d','e','f'};
            require(Arrays.equals(InspectExeFs.decompress(block,13),
                    "aaaaaaaabcdef".getBytes(StandardCharsets.US_ASCII)));
            rejected(() -> InspectExeFs.decompress(new byte[]{0x10,'a',0,0},5));
            rejected(() -> InspectExeFs.decompress(block,7));
            byte[] invalidTable = module(false);
            ByteBuffer.wrap(invalidTable).order(ByteOrder.LITTLE_ENDIAN).putInt(0x98,95);
            Files.write(main,invalidTable);
            rejected(() -> InspectExeFs.read(main));
            ByteBuffer meta = ByteBuffer.allocate(0xc4).order(ByteOrder.LITTLE_ENDIAN);
            meta.putInt(0,0x4154454d).put(12,(byte)1).putInt(0x70,0x80).putInt(0x74,0x44);
            meta.putInt(0x80,0x30494341).putLong(0x90,123).putInt(0xa8,0x40).putInt(0xac,4);
            meta.position(0xc0);
            meta.put((byte)2).put("hid".getBytes(StandardCharsets.US_ASCII));
            var process = InspectExeFs.processInfo(meta.array());
            require(process.arm64() && process.programId() == 123 && process.services().contains("access hid"));
            meta.put(0xc0,(byte)7);
            rejected(() -> InspectExeFs.processInfo(meta.array()));
            System.out.println("NSO segment, hash, LZ4, symbol and process metadata checks passed.");
        } finally {
            Files.deleteIfExists(main);
            Files.delete(dir);
        }
    }
}
