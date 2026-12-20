package org.megamix.launcher;

import java.io.*;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import static org.megamix.launcher.UpdateExeFs.*;

/** Streaming US 1.0.6 installer. BKTR tables are small enough to validate in memory.
 * The virtual data section is never materialized as another large temporary file. */
final class RomData {
    static final long BYTES=14889923822L;
    static final int FILES=9837;
    interface Progress { void bytes(long n,long total); }
    interface Sink { OutputStream create(String relative,long size) throws IOException; }
    private static void require(boolean valid) throws IOException {
        if(!valid)throw new IOException("Unexpected game data. Check the US base, 1.0.6 update and prod.keys.");
    }
    static final class Archive {
        final FileChannel file;
        final Entry entry;
        final long section,length,counter,rom,romSize;
        final byte[] key;
        final ByteBuffer header;
        final int fs;
        Archive(FileChannel file,Properties keys,String content,int type) throws Exception {
            this.file=file;
            int n=indexSize(read(file,0,16));
            Map<String,Entry> index=directory(read(file,0,n),file.size());
            Entry selected=index.get(content+".nca");
            if(type==5) for(Map.Entry<String,Entry> item:index.entrySet()) {
                if(!item.getKey().matches("[0-9a-f]{32}\\.nca") || item.getValue().size<3072) continue;
                byte[] candidate=header(read(file,item.getValue().offset,3072),key(keys,"header_key",32));
                if(candidate[0x205]==5 && little(candidate).getLong(0x210)==Long.parseLong(content,16)) {
                    require(selected==null);
                    selected=item.getValue();
                }
            }
            entry=selected;
            if(entry==null)throw new IOException("The selected NSP is missing the expected game archive.");
            byte[] raw=header(read(file,entry.offset,3072),key(keys,"header_key",32));
            header=little(raw);
            require(header.getInt(0x200)==0x3341434e && raw[0x205]==type);
            key=sectionKey(file,index,raw,keys,null);
            int i=0;
            while(i<4 && raw[0x403+512*i]!=3)i++;
            require(i<4);
            fs=0x400+512*i;
            section=Integer.toUnsignedLong(header.getInt(0x240+16*i))*512;
            length=Integer.toUnsignedLong(header.getInt(0x244+16*i))*512-section;
            counter=header.getLong(fs+0x140);
            rom=header.getLong(fs+0x90);
            romSize=header.getLong(fs+0x98);
            require(section>=3072 && length>0 && section<=entry.size-length && rom>=0 && romSize>=80 &&
                romSize<64L*1024*1024*1024 && rom<64L*1024*1024*1024 && header.getInt(fs+20)==7);
        }
        void copy(long pos,long count,long ctr,OutputStream output) throws IOException,GeneralSecurityException {
            require(pos>=0 && count>=0 && pos<=length-count);
            decrypt(file,entry.offset,section+pos,count,key,ctr,output);
        }
        ByteBuffer table(int offset,int stride) throws Exception {
            long pos=header.getLong(fs+offset);
            int len=checked(header.getLong(fs+offset+8),32768);
            int count=header.getInt(fs+offset+24);
            require(header.getInt(fs+offset+16)==0x52544b42 && pos>=0 && pos<=length-len && len==32768
                && count>0 && count<=(16384-16)/stride);
            ByteBuffer all=little(directoryBytes(file,entry.offset,section+pos,len,key,counter));
            require(all.getInt(4)==1 && all.getInt(16388)==count && all.getLong(16400)==0);
            all.position(16400);
            return all.slice().order(ByteOrder.LITTLE_ENDIAN);
        }
    }
    final Archive base,patch;
    final TreeMap<Long,long[]> ranges=new TreeMap<>();
    final TreeMap<Long,Long> counters=new TreeMap<>();
    final long start,size;
    RomData(FileChannel dlc,Properties keys,String id) throws Exception {
        require(id.matches("01001cc00fa1b[0-9a-f]{3}"));
        base=new Archive(dlc,keys,id,5);
        patch=null;
        require(base.header.get(base.fs+4)==3 && base.romSize<=base.length-base.rom);
        start=base.rom;size=base.romSize;
        ranges.put(0L,new long[]{0,0});
    }
    RomData(FileChannel baseFile,FileChannel update,Properties keys) throws Exception {
        base=new Archive(baseFile,keys,"9259fd72c9642f98469649c2de10eb18",0);
        patch=new Archive(update,keys,"95f770da23ec32498636cea395d939e9",0);
        require(base.header.get(base.fs+4)==3 && patch.header.get(patch.fs+4)==4);
        start=patch.rom;size=patch.romSize;
        ByteBuffer reloc=patch.table(0x100,20),sub=patch.table(0x120,16);
        for(int i=0;i<patch.header.getInt(patch.fs+0x118);i++){
            long v=reloc.getLong(),p=reloc.getLong();int src=reloc.getInt();
            require((src==0||src==1) && p>=0 && v>=0 && (i==0 || v>ranges.lastKey()));
            ranges.put(v,new long[]{p,src});
        }
        for(int i=0;i<patch.header.getInt(patch.fs+0x138);i++){
            long p=sub.getLong();int mode=sub.getInt(),gen=sub.getInt();
            require(mode==0 && p>=0 && (i==0||p>counters.lastKey()));
            counters.put(p,(patch.counter&0xffffffff00000000L)|Integer.toUnsignedLong(gen));
        }
    }
    void stream(long offset,long count,OutputStream out) throws Exception {
        require(offset>=0 && count>=0 && offset<=size-count);
        for(long v=start+offset;count!=0;){
            Map.Entry<Long,long[]> cur=ranges.floorEntry(v);
            long[] part=cur.getValue();
            long p=part[0]+(v-cur.getKey());
            Long next=ranges.higherKey(v);
            long n=next==null?count:Math.min(count,next-v);
            if(part[1]==0) base.copy(p,n,base.counter,out);
            else {
                Long change=counters.higherKey(p);
                if(change!=null)n=Math.min(n,change-p);
                patch.copy(p,n,counters.floorEntry(p).getValue(),out);
            }
            v+=n;count-=n;
        }
    }
    ByteBuffer bytes(long offset,long count) throws Exception {
        ByteArrayOutputStream mem=new ByteArrayOutputStream(checked(count,16<<20));
        stream(offset,count,mem);return little(mem.toByteArray());
    }
    static final class Item {
        final String path;
        final long size;
        Item(String path,long size){this.path=path;this.size=size;}
    }
    final Set<Integer> dirs=new HashSet<>(),files=new HashSet<>();
    final TreeMap<Long,List<Item>> items=new TreeMap<>();
    long total;
    String name(ByteBuffer b,int off) throws IOException {
        int n=checked(b.getInt(off),255);
        require(n>0 && off+4+n<=b.capacity());
        String s=new String(b.array(),off+4,n,StandardCharsets.UTF_8);
        require(!s.equals(".")&&!s.equals("..")&&!s.contains("/")&&!s.contains("\\")&&s.indexOf(0)<0);
        return s;
    }
    void visit(ByteBuffer d,ByteBuffer f,int dir,String prefix,int depth,long data) throws IOException {
        require(depth<=64 && dir>=0 && dir<=d.capacity()-24 && dirs.add(dir) && dirs.size()<=50000);
        for(int p=d.getInt(dir+12);p!=-1;p=f.getInt(p+4)){
            require(p>=0 && p<=f.capacity()-32 && files.add(p) && files.size()<=50000 && f.getInt(p)==dir);
            long start=f.getLong(p+8),len=f.getLong(p+16);
            require(start>=0 && start<=size-data && len>=0 && len<=size-data-start && total<=size-len);
            Item item=new Item(prefix+name(f,p+28),len);
            items.computeIfAbsent(data+start,k->new ArrayList<>()).add(item);
            total+=len;
        }
        for(int i=d.getInt(dir+8);i!=-1;i=d.getInt(i+4)){
            require(i>=0 && i<=d.capacity()-24 && d.getInt(i)==dir);
            visit(d,f,i,prefix+name(d,i+20)+"/",depth+1,data);
        }
    }
    void index() throws Exception {
        ByteBuffer h=bytes(0,80);
        require(h.getLong(0)==80 && h.getLong(72)>=80 && h.getLong(72)<=size);
        visit(bytes(h.getLong(24),h.getLong(32)),bytes(h.getLong(56),h.getLong(64)),0,"",0,h.getLong(72));
        if(patch!=null)require(files.size()==FILES && total==BYTES);
    }
    void extract(Sink sink,Progress progress) throws Exception {
        long done=0;
        for(Map.Entry<Long,List<Item>> row:items.entrySet()) for(Item item:row.getValue()){
            try(OutputStream out=sink.create(item.path,item.size)){stream(row.getKey(),item.size,out);}
            done+=item.size;
            progress.bytes(done,total);
        }
    }
}
