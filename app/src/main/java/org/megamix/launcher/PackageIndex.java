package org.megamix.launcher;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

final class PackageIndex {
    static final int BASE = 1, UPDATE = 2, DLC = 3;
    // Content-meta archive names from the supplied US base and 1.0.6 package indexes.
    private static final String BASE_META = "3bcd2b9b4fb87e0246e0aed6ee62dbba.cnmt.nca";
    private static final String UPDATE_META = "a3c310af4c2d81444d68d6881ffdaf9b.cnmt.nca";

    static String identify(InputStream stream, int slot) throws IOException {
        DataInputStream input = new DataInputStream(stream);
        if (input.readInt() != 0x50465330) throw new IOException("Choose a PFS0 NSP file.");
        int count = Integer.reverseBytes(input.readInt());
        int namesSize = Integer.reverseBytes(input.readInt());
        input.readInt();
        if (count < 1 || count > 4096 || namesSize < 1 || namesSize > 1048576)
            throw new IOException("Invalid NSP directory size.");
        byte[] entries = new byte[count * 24];
        byte[] names = new byte[namesSize];
        input.readFully(entries);
        input.readFully(names);
        ByteBuffer table = ByteBuffer.wrap(entries).order(ByteOrder.LITTLE_ENDIAN);
        List<String> files = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            int start = table.getInt(i * 24 + 16);
            if (start < 0 || start >= namesSize) throw new IOException("Invalid NSP entry.");
            int end = start;
            while (end < namesSize && end - start <= 255 && names[end] != 0) end++;
            if (end == namesSize || end - start > 255) throw new IOException("Invalid NSP name.");
            files.add(new String(names, start, end - start, StandardCharsets.US_ASCII));
        }
        if (slot == BASE && files.contains(BASE_META)) return "01001cc00fa1a000";
        if (slot == UPDATE && files.contains(UPDATE_META)) return "01001cc00fa1a800";
        if (slot == DLC) {
            for (String file : files) {
                if (file.matches("01001cc00fa1b[0-9a-f]{3}[0-9a-f]{16}\\.tik"))
                    return file.substring(0, 16);
            }
        }
        throw new IOException("This package does not match the selected Mega Mix US content slot.");
    }
}
