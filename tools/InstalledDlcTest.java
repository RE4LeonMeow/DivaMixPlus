package org.megamix.launcher;

import java.io.*;
import java.util.*;
import java.nio.file.*;

public final class InstalledDlcTest {
    static void expect(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("divamix-dlc-test-");
        try{
            File game=root.resolve("installed").toFile(), stage=root.resolve("staged").toFile();
            String b1="3/01001cc00fa1b001", b10="3/01001cc00fa1b010";
            Set<String> all=Set.of(b1,b10,"1/01001cc00fa1a000","2/01001cc00fa1a800");
            Path save=Files.createDirectories(game.toPath().resolve("saves")).resolve("sample");
            Files.writeString(save,"preserve");
            expect(InstalledDlc.matches(game,Set.of()));
            expect(InstalledDlc.missing(game,all).equals(Set.of(b1,b10)));
            Files.createDirectories(stage.toPath().resolve("aoc/1"));
            try{InstalledDlc.activate(game,stage,all);throw new AssertionError();}
            catch(IOException expected){expect(InstalledDlc.matches(game,Set.of()));}
            Files.createDirectories(stage.toPath().resolve("aoc/16"));
            InstalledDlc.activate(game,stage,all);
            expect(InstalledDlc.matches(game,all));
            expect(InstalledDlc.missing(game,all).isEmpty());
            InstalledDlc.activate(game,null,Set.of(b10));
            expect(InstalledDlc.matches(game,Set.of(b10)));
            expect(InstalledDlc.missing(game,all).isEmpty());
            InstalledDlc.activate(game,null,all);
            expect(InstalledDlc.matches(game,all));
            Files.createDirectories(game.toPath().resolve("inactive-dlc/16"));
            try{InstalledDlc.activate(game,null,Set.of());throw new AssertionError();}
            catch(IOException expected){expect(InstalledDlc.matches(game,all));}
            expect(Files.readString(save).equals("preserve"));
            System.out.println("DLC selection, staging, missing data, reactivation, conflicts and save retention passed.");
        }finally{
            try(var entries=Files.walk(root)){
                for(Path p:entries.sorted(Comparator.reverseOrder()).toList())Files.delete(p);
            }
        }
    }
}
