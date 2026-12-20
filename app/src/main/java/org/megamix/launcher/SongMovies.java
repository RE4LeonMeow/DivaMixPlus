package org.megamix.launcher;

import java.io.*;
import java.nio.file.*;

final class SongMovies {
    // Successful conversions belong to the imported pack. Android can reclaim
    // the temporary intermediate files without forcing a fresh transcode.
    static File locate(File imports,File cache,File persistent,File input)throws IOException{
        Path root=imports.getCanonicalFile().toPath();
        Path file=input.getCanonicalFile().toPath();
        if(!file.startsWith(root) || root.relativize(file).getNameCount()<2)
            throw new IOException("Song video is outside the imported mod.");
        String pack=root.relativize(file).getName(0).toString();
        if(!pack.matches("[0-9a-f-]{36}"))throw new IOException("Invalid video pack.");
        String key=SongLibrary.digest(input.getAbsolutePath()+"-"+input.length()+"-"+input.lastModified());
        File folder=new File(persistent,"song-movies/"+pack);
        Files.createDirectories(folder.toPath());
        File output=new File(folder,key+".mp4");
        File old=new File(cache,"song-movies/"+output.getName());
        if(!output.isFile() && old.isFile() && old.length()>0){
            try{Files.move(old.toPath(),output.toPath(),StandardCopyOption.ATOMIC_MOVE);}
            catch(NoSuchFileException reclaimed){ /* Rebuild if cache was cleared. */ }
            catch(AtomicMoveNotSupportedException unsupported){
                Path tmp=Files.createTempFile(folder.toPath(),"move-",".part");
                try{
                    Files.copy(old.toPath(),tmp,StandardCopyOption.REPLACE_EXISTING);
                    Files.move(tmp,output.toPath());
                    old.delete();
                }finally{Files.deleteIfExists(tmp);}
            }
        }
        return output;
    }
}
