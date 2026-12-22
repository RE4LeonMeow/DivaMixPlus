package org.megamix.launcher;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.regex.*;

/** Android file overlay equivalent of DatabaseLoader and PvLoader. Keep PV IDs
 * in the stock range for the score, selection and thumbnail tables. */
final class SongLibrary {
    static final Pattern ENTRY=Pattern.compile("pv_([0-9]{1,8})\\.([a-zA-Z0-9_.]+)=(.*)");
    static final int MAX_THUMBS=24;
    static final class Song {
        final File root;
        final int id;
        int slot;
        final Map<String,String> values=new LinkedHashMap<>();
        Song(File root,int id){this.root=root;this.id=id;}
        String code(){return String.format(Locale.ROOT,"%03d",slot);}
        void normalizeMovie() throws IOException {
            String requested=values.getOrDefault("movie_file_name","").trim().replace('\\','/');
            String stem=String.format(Locale.ROOT,"rom/movie/pv_%03d",id);
            if(!requested.isEmpty()){
                if(!requested.startsWith("rom/") || requested.contains("..") || requested.contains(":"))
                    throw new IOException("Invalid movie path for song "+id+".");
                if(!new File(root,requested).isFile()){
                    // Some PC packs list an MP4 but ship the corresponding USM.
                    String alt=requested.replaceFirst("(?i)\\.mp4$",".usm");
                    if(!new File(root,alt).isFile())alt=requested.replaceFirst("(?i)\\.usm$",".mp4");
                    if(new File(root,alt).isFile())requested=alt;
                }
            }else{
                boolean usm=new File(root,stem+".usm").isFile(),mp4=new File(root,stem+".mp4").isFile();
                if(usm==mp4)return;
                requested=stem+(usm?".usm":".mp4");
            }
            values.put("movie_file_name",requested);
            if(!StageLibrary.has(root))values.putIfAbsent("movie_surface","FRONT");
            if(!values.containsKey("stage") && !values.containsKey("pv_expression.file_name")
                && values.values().contains("CMN_POSE_DEFAULT_T"))values.putIfAbsent("movie_pv_type","ONLY");
        }
        File asset(String path) throws IOException {
            if(path==null || !path.startsWith("rom/") || path.contains("\\") || path.contains(":")
                || Arrays.asList(path.split("/")).contains(".."))throw new IOException("Invalid custom song asset path.");
            File file=new File(root,path).getCanonicalFile();
            if(!file.toPath().startsWith(root.getCanonicalFile().toPath()) || !file.isFile())
                throw new IOException("Missing asset for song "+id+".");
            return file;
        }
        void validate() throws IOException {
            normalizeMovie();
            if(StageLibrary.has(root)){
                String exp=values.get("pv_expression.file_name");
                if(exp!=null && exp.matches("rom/pv_expression/exp_PV[0-9]+[.]bin") && !new File(root,exp).isFile())
                    values.remove("pv_expression.file_name");
            }
            if(!values.containsKey("song_name") && !values.containsKey("song_name_en"))
                throw new IOException("Missing song title for PV "+id+".");
            asset(values.get("song_file_name"));
            int charts=0;
            for(Map.Entry<String,String> row:values.entrySet()){
                String key=row.getKey();
                if(key.endsWith(".script_file_name")){asset(row.getValue());charts++;}
                else if(key.endsWith(".song_file_name") || key.equals("movie_file_name"))asset(row.getValue());
            }
            if(charts==0)throw new IOException("No playable charts for PV "+id+".");
        }
    }
    interface Video { void convert(File source,File target) throws IOException; }
    final TreeMap<Integer,Song> songs=new TreeMap<>();
    final File root;
    int thumbnails;
    String profile;
    SongLibrary(File root){this.root=root;}
    static String read(File f) throws IOException {
        if(f.length()>16*1024*1024)throw new IOException("Oversized song database.");
        byte[] raw=Files.readAllBytes(f.toPath());
        return new String(raw,raw.length>=2 && raw[0]==-1 && raw[1]==-2
            ?StandardCharsets.UTF_16LE:StandardCharsets.UTF_8).replace("\ufeff","");
    }
    static void write(File file,byte[] data) throws IOException {
        Files.createDirectories(file.getParentFile().toPath());
        Files.write(file.toPath(),data);
    }
    static String digest(String text) {
        try {
            byte[] d=MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder key=new StringBuilder();
            for(int i=0;i<16;i++)key.append(String.format(Locale.ROOT,"%02x",d[i]&255));
            return key.toString();
        }catch(NoSuchAlgorithmException e){throw new AssertionError(e);}
    }
    void discover(List<File> layers) throws IOException {
        for(File layer:layers){
            File file=new File(layer,"rom/mod_pv_db.txt");
            if(!file.isFile())continue;
            for(String line:read(file).split("\\r?\\n")){
                Matcher m=ENTRY.matcher(line.trim());
                if(!m.matches())continue;
                int id=Integer.parseInt(m.group(1));
                Song song=songs.computeIfAbsent(id,k->new Song(layer,k));
                if(song.root.equals(layer))song.values.put(m.group(2),m.group(3));
                if(songs.size()>150)throw new IOException("Too many custom songs. Enable fewer packs.");
            }
        }
    }
    void build(File rom,List<File> layers,Video video) throws IOException {
        discover(layers);
        if(songs.isEmpty())return;
        File original=new File(rom,"rom_switch/rom/pv_db.txt");
        for(File layer:layers){
            File candidate=new File(layer,"rom_switch/rom/pv_db.txt");
            if(!candidate.isFile())candidate=new File(layer,"rom/pv_db.txt");
            if(candidate.isFile()){original=candidate;break;}
        }
        String base=read(original);
        Set<Integer> used=new HashSet<>();
        Matcher ids=Pattern.compile("(?m)^pv_([0-9]+)\\.").matcher(base);
        while(ids.find())used.add(Integer.parseInt(ids.group(1)));
        // Reserve every song represented by a stock thumbnail, including DLC.
        File spr=new File(rom,"rom_switch/rom/2d/spr_db.bin");
        Matcher thumbs=Pattern.compile("SPR_SEL_PVTMB_([0-9]{3})").matcher(
            new String(Files.readAllBytes(spr.toPath()),StandardCharsets.ISO_8859_1));
        while(thumbs.find())used.add(Integer.parseInt(thumbs.group(1)));
        StringBuilder map=new StringBuilder();
        TreeMap<Integer,StringBuilder> custom=new TreeMap<>();
        int next=833;
        for(Song song:songs.values()){
            song.validate();
            // The stage, camera and motion selectors use the original PV number.
            if(StageLibrary.has(song.root)){
                if(song.id<=0||song.id>=999||!used.add(song.id))throw new IOException("3D song slot "+song.id+" is already occupied.");
                song.slot=song.id;
            }
        }
        for(Song song:songs.values()){
            if(!StageLibrary.has(song.root)){
                while(used.contains(next))next++;
                if(next>=999)throw new IOException("No free song slots.");
                song.slot=next++;
            }
            map.append(song.id).append('=').append(song.slot).append('\n');
            String movie=song.values.get("movie_file_name");
            if(movie!=null && movie.toLowerCase(Locale.ROOT).endsWith(".usm")){
                String output="rom/movie/divamix_"+song.id+".mp4";
                File dest=new File(root,output);
                Files.createDirectories(dest.getParentFile().toPath());
                video.convert(song.asset(movie),dest);
                song.values.put("movie_file_name",output);
            }
            StringBuilder db=new StringBuilder();
            custom.put(song.slot,db);
            song.values.put("pack","1");
            song.values.remove("mdata.flag");
            song.values.remove("rank_board_id");
            for(Map.Entry<String,String> entry:new TreeMap<>(song.values).entrySet())
                db.append("pv_").append(song.code()).append('.').append(entry.getKey()).append('=')
                  .append(entry.getValue()).append('\n');
        }
        // A reader scanning forward by PV number can miss 800..831 if
        // those entries are appended after 832. Preserve stock ordering.
        StringBuilder db=new StringBuilder(base.length()+65536);
        Matcher entries=Pattern.compile("(?m)^pv_(\\d+)\\.").matcher(base);
        int start=0;
        while(!custom.isEmpty()&&entries.find()){
            int number=Integer.parseInt(entries.group(1));
            if(custom.firstKey()>=number)continue;
            db.append(base,start,entries.start());start=entries.start();
            while(!custom.isEmpty()&&custom.firstKey()<number)db.append(custom.pollFirstEntry().getValue());
        }
        db.append(base,start,base.length()).append('\n');
        for(StringBuilder group:custom.values())db.append(group);
        profile=digest(map.toString());
        write(new File(root,"slots.txt"),map.toString().getBytes(StandardCharsets.UTF_8));
        write(new File(root,"rom_switch/rom/pv_db.txt"),db.toString().getBytes(StandardCharsets.UTF_8));
        SongSprites.merge(this,rom);
        try{StageLibrary.merge(this,rom);}
        catch(IndexOutOfBoundsException | java.nio.BufferOverflowException | IllegalArgumentException bad){
            throw new IOException("Invalid 3D song table. Disable the affected pack.",bad);
        }
    }
}
