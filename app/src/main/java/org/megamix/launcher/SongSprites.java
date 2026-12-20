package org.megamix.launcher;

import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Merge classic MM+ sprite tables while keeping the original sprite indices.
 * Project DIVA's stock table encodes 12 set-index bits and a texture flag. */
final class SongSprites {
    static final int TMB=6000;
    private static final class Table {
        final ByteBuffer b;
        final int count,sets,items,sprites;
        Table(File f) throws IOException {
            if(f.length()<16 || f.length()>16*1024*1024)throw bad();
            b=ByteBuffer.wrap(Files.readAllBytes(f.toPath())).order(ByteOrder.LITTLE_ENDIAN);
            count=b.getInt();sets=b.getInt();items=b.getInt();sprites=b.getInt();
            if(count<1 || count>4096 || items<0 || items>150000 || sets<16 || sprites<16 ||
                    sets>b.limit()-count*16 || sprites>b.limit()-items*12)throw bad();
        }
        String text(int field) throws IOException {
            int p=b.getInt(field),i=p;
            if(p<0 || p>=b.limit())throw bad();
            while(i<b.limit() && b.get(i)!=0 && i-p<512)i++;
            if(i==b.limit() || i-p==512)throw bad();
            return new String(b.array(),p,i-p,StandardCharsets.US_ASCII);
        }
    }
    private static IOException bad(){return new IOException("Unsupported custom sprite database.");}
    private static class SetInfo {
        int id;
        String name,file;
        final Map<String,Integer> entries=new LinkedHashMap<>();
        SetInfo(int id,String name,String file){this.id=id;this.name=name;this.file=file;}
    }
    static void merge(SongLibrary library,File rom) throws IOException {
        List<SetInfo> extra=new ArrayList<>();
        Map<File,Table> sources=new HashMap<>();
        Map<File,SetInfo> atlases=new HashMap<>();
        for(SongLibrary.Song song:library.songs.values()){
            File dir=new File(song.root,"rom/2d"),db=new File(dir,"mod_spr_db.bin");
            if(!db.isFile())continue;
            Table table=sources.get(db);
            if(table==null){table=new Table(db);sources.put(db,table);}
            String id=String.format(Locale.ROOT,"%03d",song.id),slot=song.code();
            String pv="SPR_SEL_PV"+id,tmb="SPR_SEL_PVTMB_"+id;
            for(int i=0;i<table.count;i++){
                int pos=table.sets+16*i;
                String name=table.text(pos+4),file=table.text(pos+8);
                boolean jacket=name.equals(pv);
                if(!jacket && !name.startsWith("SPR_SEL_PVTMB"))continue;
                if(!file.matches("[A-Za-z0-9_\\-]+\\.bin"))throw bad();
                File archive=new File(dir,file.substring(0,file.length()-4)+".farc");
                boolean separate=false;
                if(!jacket && !archive.isFile()){
                    File[] matches=dir.listFiles(f->f.getName().matches("spr_sel_pvtmb_[a-zA-Z0-9_\\-]+\\.farc"));
                    if(matches==null || matches.length!=1)continue;
                    archive=matches[0];
                    file=archive.getName().replace(".farc",".bin");separate=true;
                }
                if(!archive.isFile())continue;
                SetInfo set=new SetInfo(jacket?7000+song.slot:TMB+library.thumbnails,
                        jacket?"SPR_SEL_PV"+slot:"SPR_SEL_PVTMB_DIVAMIX_"+slot,file);
                for(int j=0;j<table.items;j++){
                    int row=table.sprites+j*12,packed=table.b.getInt(row+8);
                    if(((packed>>>16)&4095)!=i)continue;
                    String key=table.text(row+4);
                    if(jacket){
                        if(!key.startsWith(pv+"_") && !key.startsWith("SPRTEX_SEL_PV"+id+"_"))continue;
                        set.entries.put(key.replace("PV"+id+"_","PV"+slot+"_").replaceFirst(id+"$",slot),packed&0x1000ffff);
                    }else if(key.equals(tmb) || key.equals(tmb+"_EX")){
                        // Birdbrain's optional atlas is a single sprite, while its
                        // mod database enumerates the base game's thumbnails first.
                        set.entries.put(key.replace(tmb,"SPR_SEL_PVTMB_"+slot),separate?0:packed&65535);
                    }
                }
                if(set.entries.isEmpty())continue;
                if(!jacket){
                    SetInfo previous=atlases.get(archive);
                    if(previous!=null){
                        previous.entries.putAll(set.entries);
                        continue;
                    }
                    if(++library.thumbnails>SongLibrary.MAX_THUMBS)
                        throw new IOException("Enable fewer custom thumbnail sets.");
                    if(file.equals("spr_sel_pvtmb.bin")){
                        // Packs may reuse the stock atlas name. Isolate the
                        // unencrypted FArC entry in the generated overlay.
                        if(archive.length()>32L<<20)throw bad();
                        byte[] bytes=Files.readAllBytes(archive.toPath());
                        byte[] expected=file.getBytes(StandardCharsets.US_ASCII);
                        if(bytes.length<48 || ByteBuffer.wrap(bytes).getInt()!=0x46417243 ||
                                !Arrays.equals(expected,Arrays.copyOfRange(bytes,12,12+expected.length))
                                || bytes[12+expected.length]!=0)throw bad();
                        String unique=String.format(Locale.ROOT,"spr_sel_dm%03d",library.thumbnails);
                        set.file=unique+".bin";
                        System.arraycopy(set.file.getBytes(StandardCharsets.US_ASCII),0,bytes,12,expected.length);
                        SongLibrary.write(new File(library.root,"rom/2d/"+unique+".farc"),bytes);
                        for(String platform:new String[]{"rom_switch","rom_switch_en"}){
                            String path=platform+"/rom/2d/spr_sel_pvtmb.farc";
                            File output=new File(library.root,path),stock=new File(rom,path);
                            if(stock.isFile() && !output.exists()){
                                Files.createDirectories(output.getParentFile().toPath());
                                Files.copy(stock.toPath(),output.toPath());
                            }
                        }
                    }
                    atlases.put(archive,set);
                }
                extra.add(set);
            }
        }
        if(extra.isEmpty())return;
        for(String platform:new String[]{"rom_switch","rom_switch_en"}){
            String path=platform+"/rom/2d/spr_db.bin";
            Table base=new Table(new File(rom,path));
            int total=base.count+extra.size(),items=base.items,size=base.b.limit()+16*total+12*items;
            if(total>4096)throw bad();
            for(SetInfo s:extra){
                size+=s.name.length()+s.file.length()+2;
                for(String entry:s.entries.keySet()){size+=13+entry.length();items++;}
            }
            ByteBuffer dst=ByteBuffer.allocate((size+31)&~31).order(ByteOrder.LITTLE_ENDIAN);
            dst.put(base.b.array());
            int sets=dst.position(),sprites=sets+total*16,strings=sprites+items*12;
            dst.putInt(0,total).putInt(4,sets).putInt(8,items).putInt(12,sprites);
            dst.put(base.b.array(),base.sets,base.count*16);
            dst.position(sprites);dst.put(base.b.array(),base.sprites,base.items*12);
            dst.position(strings);
            int i=base.count,j=base.items,serial=0;
            for(SetInfo s:extra){
                int pos=sets+16*i;
                dst.putInt(pos,s.id).putInt(pos+4,put(dst,s.name));
                dst.putInt(pos+8,put(dst,s.file)).putInt(pos+12,i);
                for(Map.Entry<String,Integer> entry:s.entries.entrySet()){
                    int row=sprites+12*j++;
                    dst.putInt(row,100000+serial++).putInt(row+4,put(dst,entry.getKey()));
                    dst.putInt(row+8,entry.getValue() | (i<<16));
                }
                i++;
            }
            SongLibrary.write(new File(library.root,path),dst.array());
        }
    }
    static int put(ByteBuffer buf,String text){
        int pos=buf.position();buf.put(text.getBytes(StandardCharsets.US_ASCII)).put((byte)0);return pos;
    }
}
