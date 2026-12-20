package org.megamix.launcher;

import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;

/** Run with the supplied RomFS, the extracted Birdbrain directory and a temporary output root. */
public final class SongLibraryTest {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    static void clear(File f) throws IOException {
        File[] entries=f.listFiles();
        if(entries!=null)for(File e:entries)clear(e);
        Files.deleteIfExists(f.toPath());
    }
    public static void main(String[] args) throws Exception {
        File rom=new File(args[0]),mod=new File(args[1]);
        File tmp=Files.createTempDirectory(Paths.get(args[2]),"song-test-").toFile();
        try {
            SongLibrary lib=new SongLibrary(tmp);
            lib.build(rom,Arrays.asList(mod,mod),(source,target)->{
                check(source.getName().equals("pv_2440.usm"));
                check(target.getName().equals("divamix_2440.mp4"));
            });
            check(lib.songs.size()==1 && lib.thumbnails==1);
            SongLibrary.Song song=lib.songs.get(2440);
            check(song.slot==833);
            String db=SongLibrary.read(new File(tmp,"rom_switch/rom/pv_db.txt"));
            check(db.startsWith(SongLibrary.read(new File(rom,"rom_switch/rom/pv_db.txt"))));
            check(db.contains("pv_833.song_name_en=BIRDBRAIN"));
            check(db.contains("pv_833.difficulty.normal.0.script_file_name=rom/script/pv_2440_normal.dsc"));
            check(db.contains("pv_833.movie_file_name=rom/movie/divamix_2440.mp4"));
            check(!db.contains("pv_2440.song_name="));
            try {song.asset("rom/../config.toml");throw new AssertionError();}
            catch(IOException expected){}
            for(String platform:new String[]{"rom_switch","rom_switch_en"}){
                String path=platform+"/rom/2d/spr_db.bin";
                ByteBuffer old=ByteBuffer.wrap(Files.readAllBytes(new File(rom,path).toPath())).order(ByteOrder.LITTLE_ENDIAN);
                ByteBuffer data=ByteBuffer.wrap(Files.readAllBytes(new File(tmp,path).toPath())).order(ByteOrder.LITTLE_ENDIAN);
                check(data.getInt(0)==old.getInt(0)+2 && data.getInt(8)==old.getInt(8)+6);
                for(int table=0;table<=8;table+=8){
                    int size=table==0?16:12;
                    for(int i=0;i<old.getInt(table)*size;i++)
                        check(old.get(old.getInt(table+4)+i)==data.get(data.getInt(table+4)+i));
                }
                String names=new String(data.array(),"ISO-8859-1");
                check(names.contains("SPR_SEL_PVTMB_833") && names.contains("SPR_SEL_PV833_SONG_JK833"));
            }
            System.out.println("Song merge, duplicate handling, path validation and both sprite databases passed.");
            if(args.length>3){
                SongLibrary multi=new SongLibrary(new File(tmp,"multi"));
                List<File> converted=new ArrayList<>();
                multi.build(rom,Arrays.asList(new File(args[3]),mod),(input,output)->converted.add(input));
                check(converted.size()==9 && multi.thumbnails==2 && multi.songs.size()==9);
                SongLibrary.Song first=multi.songs.get(1984);
                first.values.put("movie_file_name","rom\\movie\\pv_1984.mp4");
                first.values.remove("movie_surface");first.values.remove("movie_pv_type");
                first.validate();
                check("rom/movie/pv_1984.usm".equals(first.values.get("movie_file_name")));
                check("FRONT".equals(first.values.get("movie_surface")) && "ONLY".equals(first.values.get("movie_pv_type")));
                String path="rom_switch/rom/2d/spr_sel_pvtmb.farc";
                check(Arrays.equals(Files.readAllBytes(new File(rom,path).toPath()),Files.readAllBytes(new File(multi.root,path).toPath())));
                byte[] farc=Files.readAllBytes(new File(multi.root,"rom/2d/spr_sel_dm001.farc").toPath());
                check(new String(farc,12,17,"US-ASCII").equals("spr_sel_dm001.bin"));
                System.out.println("FNAF plus Birdbrain, movie metadata repair, shared atlas and stock thumbnails passed.");
            }
        } finally {clear(tmp);}
    }
}
