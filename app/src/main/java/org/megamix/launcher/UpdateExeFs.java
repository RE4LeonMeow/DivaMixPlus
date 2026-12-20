package org.megamix.launcher;

import java.io.*;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import javax.crypto.Cipher;
import javax.crypto.spec.*;

/** ExeFS importer shared by the Android launcher and the desktop preparation command. */
public final class UpdateExeFs {
    private static final String PROGRAM = "95f770da23ec32498636cea395d939e9";
    private static final String[] MODULES = {"rtld","main","subsdk0","subsdk1","subsdk2","sdk","main.npdm"};
    private static final String SDK_HASH = "be3144c4c02826f1aebae559990cd4cde7d8df4647937011b1456cb0a50103ea";
    private static final String[] HASHES = {
        "15bc8ea67f381a95ad0c9f3e0f7fc4c8af2164bd2d0582cbfacc8f106fdcd99e",
        "a370a68b4700a63d943a316916eb41ddedea5f5382c5b04eb3f126a9b8614e52",
        "c0ec453bd3c1ee9274d4770edd9e5f0797d4ade885cebec62737e56448a2650f",
        "20f0991b6c619be217ab2bae10e2fd950d4ba0eaaa53f2f3759376c3b70af80f",
        SDK_HASH, SDK_HASH, "782e48c929df8225666afff3ff317a2d219166b7b3bdf665ba2f9da96932f861"
    };

    static final class Entry {
        final long offset, size;
        Entry(long offset, long size) { this.offset=offset; this.size=size; }
    }

    private static void readFully(FileChannel file, long pos, byte[] bytes, int count) throws IOException {
        ByteBuffer target = ByteBuffer.wrap(bytes,0,count);
        while (target.hasRemaining()) {
            int read = file.read(target,pos);
            if (read <= 0) throw new EOFException("Incomplete package data.");
            pos += read;
        }
    }

    private static byte[] parseHex(String s) {
        byte[] result = new byte[s.length()/2];
        for (int i=0;i<result.length;i++) result[i]=(byte)Integer.parseInt(s.substring(2*i,2*i+2),16);
        return result;
    }

    private static String hex(byte[] value, int offset, int length) {
        StringBuilder out = new StringBuilder(length*2);
        String digits="0123456789abcdef";
        for(int i=offset;i<offset+length;i++) out.append(digits.charAt((value[i]&255)>>>4)).append(digits.charAt(value[i]&15));
        return out.toString();
    }

    static int checked(long n, int max) throws IOException {
        if (n < 0 || n > max) throw new IOException("Unexpected field size");
        return (int)n;
    }

    static ByteBuffer little(byte[] b) { return ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN); }
    static byte[] read(FileChannel f, long pos, int size) throws IOException {
        byte[] b = new byte[size];
        readFully(f, pos, b, size);

        return b;
    }

    static Map<String,Entry> directory(byte[] index, long length) throws IOException {
        ByteBuffer b = little(index);
        if (b.remaining()<16 || b.getInt()!=0x30534650) throw new IOException("Expected PFS0");
        int count = checked(b.getInt(),4096);
        int names = checked(b.getInt(),1<<20);
        int table = 16+count*24, base = table+names;
        if (base > index.length || base > length) throw new IOException("Truncated directory");
        Map<String,Entry> entries = new LinkedHashMap<>();
        for (int i=0;i<count;i++) {
            int p=16+i*24;
            long offset=b.getLong(p), size=b.getLong(p+8);
            if (offset<0 || offset>length-base || size<0 || size>length-base-offset)
                throw new IOException("Directory entry out of range");
            int start=table+checked(b.getInt(p+16),names-1), end=start;
            while(end<base && index[end]!=0) end++;
            if(end==base) throw new IOException("Invalid entry name");
            String name=new String(index,start,end-start,StandardCharsets.US_ASCII);
            if(entries.put(name,new Entry(base+offset,size))!=null) throw new IOException("Duplicate entry");
        }
        return entries;
    }

    static byte[] key(Properties keys, String name, int length) throws IOException {
        String s=keys.getProperty(name,"").trim();
        if (!s.matches("[0-9a-fA-F]{"+(length*2)+"}")) throw new IOException("Required key unavailable");
        return parseHex(s);
    }

    static Cipher ecb(byte[] key, int mode) throws GeneralSecurityException {
        Cipher c=Cipher.getInstance("AES/ECB/NoPadding");
        c.init(mode,new SecretKeySpec(key,"AES"));
        return c;
    }

    static byte[] header(byte[] cipherText, byte[] key) throws GeneralSecurityException {
        Cipher block=ecb(Arrays.copyOfRange(key,0,16),Cipher.DECRYPT_MODE);
        Cipher tweakCipher=ecb(Arrays.copyOfRange(key,16,32),Cipher.ENCRYPT_MODE);
        byte[] out=new byte[cipherText.length];
        for (int sector=0;sector<out.length/512;sector++) {
            byte[] tweak=tweakCipher.doFinal(ByteBuffer.allocate(16).putLong(8,sector).array());
            for(int p=sector*512;p<(sector+1)*512;p+=16) {
                byte[] tmp=Arrays.copyOfRange(cipherText,p,p+16);
                for(int i=0;i<16;i++) tmp[i]^=tweak[i];
                tmp=block.doFinal(tmp);
                int carry=0;
                for(int i=0;i<16;i++) {
                    out[p+i]=(byte)(tmp[i]^tweak[i]);
                    int next=(tweak[i]&255)*2+carry;
                    tweak[i]=(byte)next;
                    carry=next>>>8;
                }
                if(carry!=0) tweak[0]^=(byte)0x87;
            }
        }
        return out;
    }


    static Properties readKeys(InputStream source) throws IOException {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        int n;
        while ((n=source.read(chunk)) != -1) {
            if (data.size()+n > 2*1024*1024) throw new IOException("That file is too large for a keyset.");
            data.write(chunk,0,n);
        }
        Properties keys = new Properties();
        try { keys.load(new ByteArrayInputStream(data.toByteArray())); }
        catch (IllegalArgumentException e) { throw new IOException("Invalid key file format."); }
        return keys;
    }

    static byte[] sectionKey(FileChannel file, Map<String,Entry> index, byte[] h,
                                     Properties keys, Path keyDir) throws IOException, GeneralSecurityException {
        String rights=hex(h,0x230,16);
        int revision=Math.max(0,Math.max(h[0x206]&255,h[0x220]&255)-1);
        String suffix=String.format(Locale.ROOT,"_%02x",revision);
        if(rights.equals("00000000000000000000000000000000")) {
            String[] types={"application","ocean","system"};
            return ecb(key(keys,"key_area_key_"+types[checked(h[0x207],2)]+suffix,16),Cipher.DECRYPT_MODE)
                .doFinal(h,0x320,16);
        }
        Entry ticket=index.get(rights+".tik");
        byte[] wrapped;
        if(ticket!=null && ticket.size>=0x2b0) {
            byte[] t=read(file,ticket.offset,0x2b0);
            if(little(t).getInt()!=0x10004 || t[0x281]!=0 || !hex(t,0x2a0,16).equals(rights))
                throw new IOException("Expected the matching common ticket.");
            wrapped=Arrays.copyOfRange(t,0x180,0x190);
        } else {
            if (keyDir==null) throw new IOException("The update package is missing its common ticket.");
            try (InputStream input=Files.newInputStream(keyDir.resolve("title.keys"))) {
                wrapped=key(readKeys(input),rights,16);
            }
        }
        return ecb(key(keys,"titlekek"+suffix,16),Cipher.DECRYPT_MODE).doFinal(wrapped);
    }

    private static MessageDigest sha256() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch(NoSuchAlgorithmException e) { throw new AssertionError(e); }
    }

    static int indexSize(byte[] prefix) throws IOException {
        ByteBuffer b=little(prefix);
        if(b.getInt(0)!=0x30534650) throw new IOException("Expected a PFS0 package directory.");
        return 16+24*checked(b.getInt(4),4096)+checked(b.getInt(8),1<<20);
    }

    // CTR starts at the aligned NCA-relative position, including for unaligned PFS0 entries.
    static void decrypt(FileChannel file, long archive, long position, long size, byte[] key,
                                long counter, OutputStream output) throws IOException, GeneralSecurityException {
        int skip=(int)(position%16);
        long aligned=position-skip;
        byte[] iv=ByteBuffer.allocate(16).putLong(counter).putLong(aligned/16).array();
        Cipher aes=Cipher.getInstance("AES/CTR/NoPadding");
        aes.init(Cipher.DECRYPT_MODE,new SecretKeySpec(key,"AES"),new IvParameterSpec(iv));
        long left=size+skip;
        byte[] buffer=new byte[(int)Math.min(128*1024,left)];
        while(left>0) {
            int n=(int)Math.min(buffer.length,left);
            readFully(file,archive+aligned,buffer,n);
            // Process a whole number of blocks before the last chunk.
            byte[] plain=n==left ? aes.doFinal(buffer,0,n) : aes.update(buffer,0,n);
            if (plain==null || plain.length<skip) throw new IOException("Incomplete decrypted block.");
            output.write(plain,skip,plain.length-skip);
            skip=0;
            aligned+=n;
            left-=n;
        }
    }

    static byte[] directoryBytes(FileChannel file,long archive,long pos,int size,byte[] key,long counter)
            throws IOException, GeneralSecurityException {
        ByteArrayOutputStream out=new ByteArrayOutputStream(size);
        decrypt(file,archive,pos,size,key,counter,out);
        return out.toByteArray();
    }

    static boolean verified(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) return false;
        byte[] buf=new byte[128*1024];
        for(int i=0;i<MODULES.length;i++) {
            Path path=dir.resolve(MODULES[i]);
            if(!Files.isRegularFile(path)) return false;
            MessageDigest hash=sha256();
            try(InputStream input=Files.newInputStream(path)) {
                int count;
                while((count=input.read(buf))!=-1) hash.update(buf,0,count);
            }
            if(!HASHES[i].equals(hex(hash.digest(),0,32))) return false;
        }
        return true;
    }

    static void removePrepared(Path dir) throws IOException {
        // Only the known files inside our private output directory can be removed.
        for(String name:MODULES) Files.deleteIfExists(dir.resolve(name));
        Files.deleteIfExists(dir);
    }

    static void extract(FileChannel file, Properties keys, Path keyDir, Path dest)
            throws IOException, GeneralSecurityException {
        if(Files.exists(dest)) throw new IOException("Destination already exists.");
        int length=indexSize(read(file,0,16));
        Map<String,Entry> index=directory(read(file,0,length),file.size());
        Entry nca=index.get(PROGRAM+".nca");
        if(nca==null) throw new IOException("Expected the US 1.0.6 update NSP.");
        MessageDigest hash=sha256();
        byte[] chunk=new byte[128*1024];
        for(long offset=0;offset<nca.size;) {
            int n=(int)Math.min(chunk.length,nca.size-offset);
            readFully(file,nca.offset+offset,chunk,n);
            hash.update(chunk,0,n);
            offset+=n;
        }
        if(!hex(hash.digest(),0,16).equals(PROGRAM)) throw new IOException("Update content ID mismatch.");
        byte[] h=header(read(file,nca.offset,0xc00),key(keys,"header_key",32));
        ByteBuffer b=little(h);
        if(b.getInt(0x200)!=0x3341434e || h[0x205]!=0) throw new IOException("Check the selected prod.keys.");
        byte[] sectionKey=sectionKey(file,index,h,keys,keyDir);
        for(int i=0;i<4;i++) {
            int fs=0x400+i*512;
            if(h[fs+2]!=1 || h[fs+3]!=2 || h[fs+4]!=3) continue;
            long section=Integer.toUnsignedLong(b.getInt(0x240+i*16))*512;
            long end=Integer.toUnsignedLong(b.getInt(0x244+i*16))*512;
            long rel=b.getLong(fs+0x40);
            int size=checked(b.getLong(fs+0x48),256<<20);
            if(section<0xc00 || end>nca.size || rel<0 || rel>end-section-size || size<16 || rel%16!=0)
                throw new IOException("Invalid ExeFS extent.");
            long pos=section+rel, counter=b.getLong(fs+0x140);
            int table=indexSize(directoryBytes(file,nca.offset,pos,16,sectionKey,counter));
            if(table>size) throw new IOException("Incomplete ExeFS directory.");
            Map<String,Entry> entries=directory(directoryBytes(file,nca.offset,pos,table,sectionKey,counter),size);
            if(!entries.containsKey("main.npdm")) continue;
            Path temp=Files.createTempDirectory(dest.toAbsolutePath().getParent(),".exefs-");
            try {
                for(int m=0;m<MODULES.length;m++) {
                    Entry entry=entries.get(MODULES[m]);
                    if(entry==null) throw new IOException("Update is missing "+MODULES[m]+".");
                    MessageDigest digest=sha256();
                    try(OutputStream out=new DigestOutputStream(Files.newOutputStream(temp.resolve(MODULES[m]),
                            StandardOpenOption.CREATE_NEW),digest)) {
                        decrypt(file,nca.offset,pos+entry.offset,entry.size,sectionKey,counter,out);
                    }
                    if(!HASHES[m].equals(hex(digest.digest(),0,32))) throw new IOException("Mismatch in "+MODULES[m]+".");
                }
                Files.move(temp,dest,StandardCopyOption.ATOMIC_MOVE);
            } finally { if(Files.exists(temp)) removePrepared(temp); }
            return;
        }
        throw new IOException("No supported ExeFS found.");
    }

    public static void main(String[] args) throws Exception {
        if(args.length!=3) throw new IllegalArgumentException("Expected update.nsp, local key directory, output directory");
        Path keys=Paths.get(args[1]);
        try(InputStream input=Files.newInputStream(keys.resolve("prod.keys"));
            FileChannel file=FileChannel.open(Paths.get(args[0]))) {
            extract(file,readKeys(input),keys,Paths.get(args[2]));
        }
    }
}
