package org.megamix.launcher;

import java.io.*;
import java.util.*;
import java.nio.*;
import java.nio.file.*;

public final class StageLibraryTest {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        File rom=new File(args[0]),pack=new File(args[1]);
        Path work=Files.createTempDirectory("stage-test");
        try{
            if(File.pathSeparatorChar==':')check(ModPacks.roots(pack,false).size()==1);
            SongLibrary library=new SongLibrary(work.toFile());
            int[] movies={0};
            library.build(rom,Collections.singletonList(pack),(source,target)->{
                check(source.isFile() && source.length()>0);
                movies[0]++; // Device codecs are exercised separately.
            });
            check(movies[0]==3 && library.songs.size()==32);
            for(int id=800;id<=831;id++)check(library.songs.get(id).slot==id);
            Path dest=work.resolve("rom_switch/rom");
            for(String name:new String[]{"stage_data.bin","objset/obj_db.bin","objset/tex_db.bin","2d/aet_db.bin","2d/spr_db.bin","rob/mot_db.farc"}){
                ByteBuffer data=ByteBuffer.wrap(Files.readAllBytes(dest.resolve(name))).order(ByteOrder.LITTLE_ENDIAN);
                int rows=data.getInt(name.endsWith("farc")?44:0);
                System.out.println(name+" "+rows);
                check(rows>0);
                if(name.equals("stage_data.bin")){
                    check(rows==1059);
                    for(int i=0;i<rows;i++){
                        int row=data.getInt(16)+i*8;
                        check(data.getInt(row)==i);
                        int count=data.getInt(data.getInt(12)+4*i);
                        for(int k=0;k<count;k++){
                            int uid=data.getInt(data.getInt(row+4)+4*k);
                            check(uid>=-1&&uid<11995);
                        }
                    }
                }
                if(name.equals("rob/mot_db.farc")){
                    check(rows==570);
                    int start=32+data.getInt(36)+16*rows;
                    for(int j=0;j<16;j++)check(data.get(start+j)==0);
                }
            }
            String songs=Files.readString(dest.resolve("pv_db.txt"));
            check(songs.indexOf("pv_800.bpm=")>songs.indexOf("pv_744.bpm="));
            check(songs.indexOf("pv_831.bpm=")<songs.indexOf("pv_832.bpm="));
            String field=Files.readString(dest.resolve("pv_field.txt"));
            check(field.contains("pv_800.field.01.stage=STGPV800"));
            check(field.contains("pv_827.field.87.auth_3d_list.1=STGPV827HRC_EFF_SPL_LOOP_C"));
            check(!field.contains("STGPV827HRC_EFF_SPL_LOOP_AC"));
            check(field.indexOf("pv_814.field.")<field.indexOf("pv_988.field."));
            String auth=Files.readString(dest.resolve("auth_3d/auth_3d_db.bin"));
            check(auth.contains("uid.length=11995") && auth.contains("uid.11529.value=A CAMPV814_BASE"));
            check(auth.indexOf("category.length=")<auth.indexOf("uid.0."));
            check(auth.indexOf("uid.11529.")<auth.indexOf("uid.12."));
            check(!Files.readString(dest.resolve("pv_db.txt")).contains("pv_826.pv_expression.file_name=rom/pv_expression/exp_PV826.bin"));
            System.out.println("X Song Pack metadata OK, 32 songs, 3 video inputs");
        }finally{
            try(var paths=Files.walk(work)){for(Path p:paths.sorted(Comparator.reverseOrder()).toList())Files.delete(p);}
        }
    }
}
