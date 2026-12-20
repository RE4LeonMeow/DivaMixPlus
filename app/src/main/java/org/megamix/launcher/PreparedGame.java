package org.megamix.launcher;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.json.*;

final class PreparedGame {
    static final String BASE="1/01001cc00fa1a000", UPDATE="2/01001cc00fa1a800";
    private static final String MANIFEST="nx2a-data.json";
    private static final String[] MODULES={"main","sdk","subsdk0","subsdk1","subsdk2"};
    static File folder(Context c) {
        File root=c.getExternalFilesDir(null);
        String dir=c.getSharedPreferences("library",0).getString("preparedDir","");
        return root==null || !dir.matches("pack-[0-9a-f-]{36}") ? root : new File(root,dir);
    }
    static boolean ready(File f) {
        if(f==null || !new File(f,MANIFEST).isFile() || !new File(f,"shaders.dmsv").isFile() || !new File(f,"RomFS").isDirectory())return false;
        for(String module:MODULES) {
            for(String suffix:new String[]{".patched.bin",".fixups.tsv",".gates.tsv",".sites.tsv",".cuts.tsv",".obs.tsv"}) {
                try(InputStream in=new FileInputStream(new File(f,"mods/"+module+suffix))) {
                    if(in.read()==-1)return false;
                } catch(IOException e) { return false; }
            }
        }
        return true;
    }
    static boolean matches(Context c,SharedPreferences prefs) {
        File game=folder(c);
        if(!ready(game))return false;
        return InstalledDlc.matches(game,selected(prefs));
    }
    static TreeSet<String> selected(SharedPreferences prefs) {
        TreeSet<String> ids=new TreeSet<>();
        for(String id:prefs.getAll().keySet()) if(id.matches("[123]/[0-9a-f]{16}"))ids.add(id);
        return ids;
    }
    static void checkPicks(Context c,SharedPreferences prefs,Set<String> ids) throws IOException {
        for(String id:ids) {
            String uri=prefs.getString(id,"");
            int slot=id.charAt(0)-'0';
            try(InputStream in=c.getContentResolver().openInputStream(Uri.parse(uri))) {
                if(in==null || !id.equals(slot+"/"+PackageIndex.identify(in,slot))) throw new IOException("Please select the "+(slot==1?"base game":slot==2?"update":"DLC")+" again.");
            }
        }
    }
    interface Progress { void bytes(long n,long total); }
    private final ContentResolver resolver;
    private final Uri tree;
    private final File stage;
    private final Progress progress;
    private long romBytes, copied, reported, expected;
    private int romFiles;
    private PreparedGame(Context c,Uri tree,File stage,Progress progress) {
        this.resolver=c.getContentResolver(); this.tree=tree; this.stage=stage; this.progress=progress;
    }
    private static final class Entry {
        final String id,name; final boolean directory;
        Entry(Cursor c){id=c.getString(0);name=c.getString(1);directory=Document.MIME_TYPE_DIR.equals(c.getString(2));}
    }
    private Map<String,Entry> children(String id) throws IOException {
        Uri query=DocumentsContract.buildChildDocumentsUriUsingTree(tree,id);
        Map<String,Entry> result=new LinkedHashMap<>();
        String[] columns={Document.COLUMN_DOCUMENT_ID,Document.COLUMN_DISPLAY_NAME,Document.COLUMN_MIME_TYPE};
        try(Cursor c=resolver.query(query,columns,null,null,null)){
            if(c==null)throw new IOException("The selected folder is unavailable.");
            while(c.moveToNext()){
                Entry e=new Entry(c);
                if(e.name==null || e.name.isEmpty() || e.name.equals(".") || e.name.equals("..") || e.name.indexOf('/')>=0 || e.name.indexOf('\\')>=0 || result.put(e.name,e)!=null)
                    throw new IOException("Invalid or duplicate name in the prepared folder.");
            }
        }
        return result;
    }
    private InputStream open(Entry e) throws IOException {
        InputStream in=resolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree,e.id));
        if(in==null)throw new IOException("Cannot read "+e.name);
        return in;
    }
    private void copy(Entry e,File dest,boolean rom,int depth) throws IOException {
        if(depth>64)throw new IOException("Invalid folder depth.");
        if(e.directory) {
            if(!dest.mkdir())throw new IOException("Could not create a game folder.");
            for(Entry child:children(e.id).values())copy(child,new File(dest,child.name),rom,depth+1);
        } else {
            long length=0;
            try(InputStream in=open(e); OutputStream out=Files.newOutputStream(dest.toPath(),StandardOpenOption.CREATE_NEW)){
                byte[] buf=buffer;
                for(int n;(n=in.read(buf))!=-1;){out.write(buf,0,n);length+=n;copied+=n;
                    if(copied-reported>=16L*1024*1024){reported=copied;progress.bytes(copied,expected);}
                }
            }
            if(rom){romFiles++;romBytes+=length;}
        }
    }
    private final byte[] buffer=new byte[128*1024];
    static void copyMod(Context c, Uri tree, File stage, Progress progress) throws IOException {
        PreparedGame reader = new PreparedGame(c,tree,stage,progress);
        Map<String,Entry> entries = reader.children(DocumentsContract.getTreeDocumentId(tree));
        if (entries.containsKey(MANIFEST) || entries.containsKey("main.patched.bin"))
            throw new IOException("Choose one mod folder, not the prepared game.");
        for (Entry entry : entries.values()) reader.copy(entry,new File(stage,entry.name),false,0);
    }

    private void read(Set<String> ids) throws IOException,JSONException {
        Map<String,Entry> top=children(DocumentsContract.getTreeDocumentId(tree));
        for(String name:new String[]{MANIFEST,"mods","RomFS","shaders.dmsv"})
            if(!top.containsKey(name))throw new IOException("Choose the porter folder containing RomFS, mods, shaders.dmsv and "+MANIFEST+".");
        copy(top.get(MANIFEST),new File(stage,MANIFEST),false,0);
        File manifest=new File(stage,MANIFEST);
        if(manifest.length()>1024*1024)throw new IOException("Invalid data pack manifest.");
        JSONObject info=new JSONObject(new String(Files.readAllBytes(manifest.toPath()),java.nio.charset.StandardCharsets.UTF_8));
        if(!"01001CC00FA1A000".equalsIgnoreCase(info.optString("title_id")) || !"v393216".equals(info.optString("version")))
            throw new IOException("Choose the US Mega Mix 1.0.6 prepared folder.");
        JSONObject rom=info.getJSONObject("parts").getJSONObject("RomFS");
        expected=rom.getLong("bytes");
        if(expected<=0 || stage.getUsableSpace()<expected)throw new IOException("There is not enough free space for this prepared folder.");
        Map<String,Entry> addons=top.containsKey("aoc")?children(top.get("aoc").id):Collections.emptyMap();
        for(String id:ids) if(id.startsWith("3/")){
            String index=Integer.toString(Integer.parseInt(id.substring(id.length()-3),16));
            if(!addons.containsKey(index))throw new IOException("The prepared folder is missing a selected DLC. Prepare it with that DLC or remove the selection.");
            File aoc=new File(stage,"aoc"); if(!aoc.isDirectory()&&!aoc.mkdir())throw new IOException("Cannot create DLC directory.");
            copy(addons.get(index),new File(aoc,index),false,0);
        }
        for(String name:new String[]{"mods","shaders.dmsv","nintendo_ext.ttf","RomFS"})
            if(top.containsKey(name))copy(top.get(name),new File(stage,name),name.equals("RomFS"),0);
        if(!ready(stage) || romBytes!=expected || romFiles!=rom.getInt("files"))throw new IOException("The prepared folder is incomplete.");
    }
    static synchronized void install(Context c,Uri tree,Set<String> ids,Progress progress,boolean phone) throws Exception {
        File root=c.getExternalFilesDir(null);
        if(root==null)throw new IOException("Game storage is unavailable.");
        File stage=new File(root,"pack-"+UUID.randomUUID()), old=folder(c);
        File[] abandoned=root.listFiles(f -> f.isDirectory() && f.getName().matches("pack-[0-9a-f-]{36}") && !f.equals(old));
        if(abandoned!=null)for(File dir:abandoned)remove(dir);
        if(!stage.mkdir())throw new IOException("Cannot create import folder.");
        boolean committed=false;
        try {
            SharedPreferences prefs=c.getSharedPreferences("library",0);
            if(phone && ready(old)) {
                Set<String> missing=InstalledDlc.missing(old,ids);
                if(!missing.isEmpty()){
                    checkPicks(c,prefs,missing);
                    PhoneInstall.run(c,stage,missing,tree,progress);
                }
                if(!selected(prefs).equals(ids))throw new IOException("DLC selection changed during installation.");
                InstalledDlc.activate(old,stage,ids);
                prefs.edit().putStringSet("preparedIds",new HashSet<>(ids)).apply();
                PlaytestLog.event(c,"DLC setup complete, added "+missing.size()+", reused installed game");
                return;
            }
            Set<String> initial=new TreeSet<>(ids);
            if(phone)initial.removeIf(id->id.startsWith("3/"));
            checkPicks(c,prefs,initial);
            if(phone)PhoneInstall.run(c,stage,initial,tree,progress);
            else new PreparedGame(c,tree,stage,progress).read(ids);
            if(!selected(prefs).equals(ids))throw new IOException("ROM selection changed during import.");
            if(!prefs.edit().putString("preparedDir",stage.getName()).putStringSet("preparedIds",new HashSet<>(initial)).commit())throw new IOException("Cannot save the imported folder.");
            committed=true;
        } finally { if(!committed)remove(stage); }
        if(old!=null && !old.equals(root) && old.getParentFile().equals(root) && old.getName().matches("pack-[0-9a-f-]{36}"))remove(old);
    }
    static void remove(File node) {
        File[] children=node.listFiles();
        if(children!=null)for(File child:children)remove(child);
        node.delete();
    }
}
