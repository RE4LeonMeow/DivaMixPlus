package org.megamix.launcher;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.regex.*;

// Optional A/B test for the stock Ghost Rule stage. Never write into RomFS or a mod.
final class GhostRule {
    private static final String DB="rom_switch/rom/pv_db.txt";
    private static final Pattern TEXTURES=Pattern.compile(
        "(?m)^pv_266\\.frame_texture_[a-d]=F_DIVA_STGNS266_SA_(?:CHROMATICABERRATION_0[123]|GHOSTEFFECT_04)_D\\r?\\n");
    static String apply(File game,File cache,String layers)throws IOException{
        File original=new File(game,"RomFS/"+DB);
        if(!layers.isEmpty())for(String layer:layers.split(":")){
            File candidate=new File(layer,DB);
            if(!candidate.isFile())candidate=new File(layer,"rom/pv_db.txt");
            if(candidate.isFile()){original=candidate;break;}
        }
        if(!original.isFile() || original.length()>16L*1024*1024)return layers;
        // Byte-preserving conversion, including unrelated UTF-8 titles and line endings.
        String text=new String(Files.readAllBytes(original.toPath()),StandardCharsets.ISO_8859_1);
        if(!text.contains("pv_266.song_name_en=Ghost Rule"))return layers;
        Matcher matches=TEXTURES.matcher(text);
        int count=0;
        while(matches.find())count++;
        if(count!=4)return layers;
        File root=new File(cache,"ghost-rule-test");
        String next=root.getAbsolutePath()+(layers.isEmpty()?"":":"+layers);
        if(next.getBytes(StandardCharsets.UTF_8).length>4095)return layers;
        Path dest=new File(root,DB).toPath();
        Files.createDirectories(dest.getParent());
        Files.write(dest,matches.replaceAll("").getBytes(StandardCharsets.ISO_8859_1));
        return next;
    }
}
