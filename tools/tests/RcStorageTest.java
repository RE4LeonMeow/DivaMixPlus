package org.megamix.launcher;

import java.io.*;
import java.nio.file.*;
import java.util.*;

public final class RcStorageTest {
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }
    public static void main(String[] args) throws Exception {
        Path tmp=Files.createTempDirectory("divamix-test");
        try {
            File game=tmp.resolve("game").toFile(), cache=tmp.resolve("cache").toFile();
            Path db=game.toPath().resolve("RomFS/rom_switch/rom/pv_db.txt");
            Files.createDirectories(db.getParent());
            String other="pv_266.song_name_en=Ghost Rule\r\npv_123.song_name=初音ミク\n";
            String all=other;
            for(int i=1;i<=4;i++) all+="pv_266.frame_texture_"+(char)(96+i)+"=F_DIVA_STGNS266_SA_"+
                    (i==4?"GHOSTEFFECT":"CHROMATICABERRATION")+"_0"+i+"_D\r\n";
            Files.writeString(db,all);
            String out=GhostRule.apply(game,cache,"");
            check(!out.isEmpty() && Files.readString(Path.of(out,"rom_switch/rom/pv_db.txt")).equals(other));
            check(Files.readString(db).equals(all));
            Files.writeString(db,all.replace("GHOSTEFFECT","CUSTOM"));
            check(GhostRule.apply(game,cache,"").isEmpty());
            File home=tmp.resolve("data-mods").toFile(), keep=tmp.resolve("permanent").toFile();
            Path input=home.toPath().resolve(UUID.randomUUID()+"/rom/movie/test.usm");
            Files.createDirectories(input.getParent());
            Files.writeString(input,"clip");
            File movie=SongMovies.locate(home,cache,keep,input.toFile());
            Path old=cache.toPath().resolve("song-movies/"+movie.getName());
            Files.createDirectories(old.getParent());
            Files.writeString(old,"ok");
            check(SongMovies.locate(home,cache,keep,input.toFile()).equals(movie));
            check(!Files.exists(old) && Files.readString(movie.toPath()).equals("ok"));
            Files.writeString(input,"updated");
            check(!SongMovies.locate(home,cache,keep,input.toFile()).equals(movie));
            try {
                SongMovies.locate(home,cache,keep,db.toFile());
                throw new AssertionError();
            } catch (IOException expected) {}
            System.out.println("Ghost Rule overlay and song movie tests passed.");
        } finally {
            try (var files=Files.walk(tmp)) {
                for(Path f:files.sorted(Comparator.reverseOrder()).toList()) Files.delete(f);
            }
        }
    }
}
