package org.megamix.launcher;

import android.app.Activity;
import android.content.*;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.system.Os;
import android.webkit.*;
import org.json.*;
import java.util.*;
import java.io.*;
import java.nio.file.*;

public final class PluginSettings extends Activity {
    private static final String[] KEYS=("scale tone exposure gamma saturation pse shadowStrength reflectQuality " +
        "subpixel edge edgeMin aa filter sss taa noReflections noShadows noSelfShadow noDof reflect refract " +
        "skipLogos noLyrics japanese noMovie noHands challenge dim difficultyTest shadowMap ftUi ftLight ftFull oversample").split(" ");
    private static native void configure(int[] options);
    private WebView web;
    private Profiles profiles;
    private static final int EXPORT_SAVE=24,IMPORT_SAVE=25;
    private String saveId;
    private boolean previousSave;
    private File pendingSave;
    private boolean paused, busy;
    private final Set<String> staged=new HashSet<>();
    private JSONObject candidate;
    private void discard(String id){
        if(staged.remove(id)){
            File dir=new File(home(this),id);
            new Thread(()->PreparedGame.remove(dir),"discard-mod").start();
        }
    }
    @Override protected void onDestroy(){
        clearPendingSave();
        for(String id:new ArrayList<>(staged))discard(id);
        super.onDestroy();
    }
    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("diva-plugin",0); }
    private static File home(Context c) { return new File(c.getFilesDir(),"data-mods"); }
    private static File pack(Context c,String id) throws IOException {
        if(!id.matches("[0-9a-f]{8}-[0-9a-f-]{27}"))throw new IOException("Invalid mod identifier.");
        return new File(home(c),id);
    }
    static JSONObject state(Context c) {
        try { return new JSONObject(prefs(c).getString("options","{}")); }
        catch(JSONException e) { return new JSONObject(); }
    }
    private static String overlay(Context c,JSONObject s) throws IOException,JSONException {
        if(!s.optBoolean("mods"))return "";
        List<File> dirs=new ArrayList<>();
        JSONArray list=s.optJSONArray("packs");
        if(list!=null)for(int i=0;i<list.length();i++) {
            JSONObject mod=list.getJSONObject(i);
            if(mod.optBoolean("enabled")) dirs.add(pack(c,mod.getString("id")));
        }
        return ModPacks.layers(dirs,s.optInt("japanese",0)==1);
    }
    private static void apply(JSONObject s) {
        int[] values=new int[KEYS.length];
        for(int i=0;i<values.length;i++) values[i]=s.optInt(KEYS[i],-1);
        configure(values);
    }
    static int height(Context c){
        JSONObject s=state(c);
        int h=s.optInt("upscale",-1),scale=s.optInt("scale",-1);
        return h==1080||h==1440?h:scale<0?720:Math.round(scale*.72f);
    }
    static void selectHeight(Context c,int height){
        try {
            JSONObject s=state(c);
            s.put("scale",Math.round(Math.min(height,720)*1000f/720));
            s.put("upscale",height>720?height:-1);
            if(height!=720)s.remove("oversample");
            prefs(c).edit().putString("options",s.toString()).apply();
        } catch(JSONException e){ throw new IllegalStateException(e); }
    }
    static boolean store(Context c,JSONObject options){
        return prefs(c).edit().putString("options",options.toString()).commit();
    }
    private static volatile String preparedPaths="",songSave="";
    private static volatile int thumbnailSets;
    private static void seed(File from,File to) throws IOException {
        Files.createDirectories(to.toPath());
        if(!from.exists())return;
        File[] files=from.listFiles();
        if(files==null)throw new IOException("Cannot read existing save.");
        for(File f:files){
            if(Files.isSymbolicLink(f.toPath()))throw new IOException("Unexpected link in save.");
            File target=new File(to,f.getName());
            if(f.isDirectory())seed(f,target);
            else Files.copy(f.toPath(),target.toPath());
        }
    }
    interface BatchProgress {void update(int number,int count,int percent);}
    static void prepareSongs(Context c,File game,BatchProgress progress) throws IOException {
        SaveArchive.recover(c.getFilesDir());
        prepareLibrary(c,game,progress);
        File parent=songSave.isEmpty()?c.getFilesDir():new File(songSave).getParentFile();
        SaveArchive.recover(parent);
        if(state(c).optInt("ghostTest")==1){
            String next=GhostRule.apply(game,c.getCacheDir(),preparedPaths);
            PlaytestLog.event(c,next.equals(preparedPaths)?"Ghost Rule test skipped, database differs":
                "Ghost Rule test active, four stage effect textures omitted");
            preparedPaths=next;
        }
        SongJob.checkCancelled();
        DriverPack.prepare(c,StartupProfile.recovery(c)?0:state(c).optInt("driver",-1));
        if(state(c).optInt("ftUi",-1)==1){
            File source=songSave.isEmpty()?c.getFilesDir():new File(songSave).getParentFile();
            File profile=new File(source,"ft-ui-profile");
            if(!profile.isDirectory()){
                File stage=new File(source,"ft-ui-staging");
                PreparedGame.remove(stage);
                seed(new File(source,"save"),new File(stage,"save"));
                seed(new File(source,"save_device"),new File(stage,"save_device"));
                Files.move(stage.toPath(),profile.toPath(),StandardCopyOption.ATOMIC_MOVE);
            }
            songSave=new File(profile,"save").getAbsolutePath();
            SaveArchive.recover(profile);
        }
    }
    private static void prepareLibrary(Context c,File game,BatchProgress progress) throws IOException {
        preparedPaths="";songSave="";thumbnailSets=0;
        String paths;
        try {paths=overlay(c,state(c));}
        catch(JSONException e){throw new IOException("Invalid mod settings.",e);}
        if(paths.isEmpty())return;
        List<File> layers=new ArrayList<>();
        for(String path:paths.split(":"))layers.add(new File(path));
        File cache=new File(c.getCacheDir(),"song-overlay");
        PreparedGame.remove(cache);
        SongLibrary songs=new SongLibrary(cache);
        int[] videos={0,0};
        songs.build(new File(game,"RomFS"),layers,(input,out)->{
            SongJob.checkCancelled();
            File movie=SongMovies.locate(home(c),c.getCacheDir(),c.getNoBackupFilesDir(),input);
            if(!movie.isFile()){
                if(videos[0]==0){
                    for(SongLibrary.Song entry:songs.songs.values()){
                        String path=entry.values.get("movie_file_name");
                        if(path==null||!path.toLowerCase(Locale.ROOT).endsWith(".usm"))continue;
                        File source=entry.asset(path);
                        if(!SongMovies.locate(home(c),c.getCacheDir(),c.getNoBackupFilesDir(),source).isFile())videos[1]++;
                    }
                }
                int number=++videos[0];
                progress.update(number,videos[1],-1);
                File webm=new File(c.getCacheDir(),movie.getName()+".webm");
                if(!webm.isFile())SongVideo.convert(input,webm);
                File tmp=new File(movie.getParentFile(),movie.getName()+".part");
                try {
                    SongAvc.convert(webm,tmp,value->progress.update(number,videos[1],value));
                    Files.move(tmp.toPath(),movie.toPath(),StandardCopyOption.ATOMIC_MOVE);
                }finally{Files.deleteIfExists(tmp.toPath());}
                webm.delete();
            }
            try {Files.createLink(out.toPath(),movie.toPath());}
            catch(IOException | UnsupportedOperationException e){Files.copy(movie.toPath(),out.toPath());}
        });
        if(!songs.songs.isEmpty()){
            // A stable save per slot map. Switching packs must never write new
            // scores into another song's slot or into the unmodified profile.
            File profiles=new File(c.getFilesDir(),"song-profiles");
            File profile=new File(profiles,songs.profile);
            if(!profile.isDirectory()){
                File stage=new File(profiles,"staging");
                PreparedGame.remove(stage);
                seed(new File(c.getFilesDir(),"save"),new File(stage,"save"));
                seed(new File(c.getFilesDir(),"save_device"),new File(stage,"save_device"));
                Files.move(stage.toPath(),profile.toPath(),StandardCopyOption.ATOMIC_MOVE);
            }
            songSave=new File(profile,"save").getAbsolutePath();
            paths=cache.getAbsolutePath()+":"+paths;
            if(paths.getBytes("UTF-8").length>ModPacks.MAX_PATH)throw new IOException("Disable some data mods.");
            thumbnailSets=songs.thumbnails;
            PlaytestLog.event(c,"Custom songs: "+songs.songs.size()+", thumbnail sets: "+thumbnailSets);
        }
        preparedPaths=paths;
    }
    static void start(Context c) {
        JSONObject s=StartupProfile.runtime(c,state(c));
        PlaytestLog.event(c,"Compatibility startup "+StartupProfile.recovery(c)+", page size "+android.system.Os.sysconf(android.system.OsConstants._SC_PAGESIZE));
        apply(s);
        try {
            // Legacy presets may still contain an experimental display rate.
            int fps=s.optInt("fps",60)==30?30:60;
            int output=s.optInt("upscale",-1), touch=DisplayOptions.layout(c)==0?s.optInt("touchMode",0):0;
            DisplayOptions.activate(c,s);
            if(output==1080 || output==1440){
                Os.setenv("DIVAMIX_UPSCALE",Integer.toString(output),true);
                Os.setenv("DM_VK_SR","1",true);
            }else{
                Os.unsetenv("DIVAMIX_UPSCALE");
                Os.setenv("DM_VK_SR","0",true);
            }
            if(touch==0 || touch==1)Os.setenv("DIVAMIX_TOUCH_MODE",Integer.toString(touch),true);
            else Os.unsetenv("DIVAMIX_TOUCH_MODE");
            Os.setenv("DM_PRESENT_HZ","60",true);
            Os.unsetenv("DIVAMIX_REFRESH");
            Os.unsetenv("DM_PRESENT_INTERVAL");
            Os.unsetenv("DM_FPS_HOLD");
            Os.setenv("DM_FPS_PIN",Integer.toString(fps),true);
            Os.setenv("DM_ADAPTIVE_FPS","1",true);
            Os.setenv("DM_FPS_CEILING",fps==30?"30":"0",true);
            PlaytestLog.event(c,"FPS target "+fps+", output "+height(c)+"p, FT graphics "+(s.optInt("ftLight")==1));
            android.app.ActivityManager.MemoryInfo mem=new android.app.ActivityManager.MemoryInfo();
            c.getSystemService(android.app.ActivityManager.class).getMemoryInfo(mem);
            int memory=s.optInt("memory",-1);
            int ram=s.optInt("ramTarget",-1);
            if(!Profiles.validRamTarget(ram))ram=-1;
            // Do not use the upstream termination watchdog as a RAM limit.
            if(ram>0)Os.setenv("DIVAMIX_RAM_TARGET_MB",Integer.toString(ram),true);
            else Os.unsetenv("DIVAMIX_RAM_TARGET_MB");
            PlaytestLog.event(c,"RAM target "+(ram<0?"Unlimited":ram+" MiB (soft)"));
            boolean limited=ram>0 || memory==1 || (memory<0 && (mem.totalMem<6000L*1048576 || mem.lowMemory ||
                    // This model can report ample free RAM before the 1.6 GiB graphics pool opens.
                    "RMX3630".equalsIgnoreCase(android.os.Build.MODEL) ||
                    mem.availMem<4096L*1048576 ||
                    StartupProfile.recovery(c) ||
                    PlaytestLog.previousLowMemory(c)));
            if(limited){
                Os.setenv("DIVAMIX_LOW_MEMORY","1",true);
                Os.setenv("DM_VK_ZEROCOPY_LAZY","2",true);
            }else{
                Os.unsetenv("DIVAMIX_LOW_MEMORY");
                Os.unsetenv("DM_VK_ZEROCOPY_LAZY");
            }
            // New stage lighting passes cannot be skipped while a pipeline compiles.
            // Still use threaded prewarming. A cold draw may wait for compilation.
            Os.setenv("DM_VK_ASYNC_PIPE","0",true);
            PlaytestLog.event(c,"Synchronous first draws, self shadow off "+(s.optInt("noSelfShadow")==1)+
                ", shadows off "+(s.optInt("noShadows")==1)+", SSS "+s.optInt("sss",-1)+", tone "+s.optInt("tone",-1));
            Os.setenv("DM_VK_MEMLOG",ram>0?"5":"15",true);
            boolean direct=s.optInt("directPresent",-1)==1;
            // Keep the frame limiter and FIFO vsync, skip the optional extra
            // predicted delivery delay on drivers with display timing.
            if(direct)Os.setenv("DM_VK_PACE","0",true);
            else Os.unsetenv("DM_VK_PACE");
            if(s.optInt("profilePasses",-1)==1){
                Os.setenv("DM_VK_PASS_TIMES","1",true);
                Os.setenv("DM_VK_PASS_SPIKE",Double.toString(1500.0/fps),true);
            }else{
                Os.unsetenv("DM_VK_PASS_TIMES");
                Os.unsetenv("DM_VK_PASS_SPIKE");
            }
            PlaytestLog.event(c,"Low latency test "+direct);
            PlaytestLog.event(c,"Frame target "+fps+", memory saver "+limited+
                    ", available RAM "+(mem.availMem>>20)+" MiB of "+(mem.totalMem>>20)+" MiB");
            DriverPack.apply(c);
            Os.unsetenv("DM_ROMFS_OVERLAY");
            Os.unsetenv("DIVAMIX_THUMBS");
            Os.unsetenv("DM_SAVE");
            if(!songSave.isEmpty()){
                Os.setenv("DM_SAVE",songSave,true);
                if(thumbnailSets>0)Os.setenv("DIVAMIX_THUMBS",Integer.toString(thumbnailSets),true);
            }
            String paths=preparedPaths;
            if(!paths.isEmpty()) {
                Os.setenv("DM_ROMFS_OVERLAY",paths,true);
                PlaytestLog.event(c,"Enabled "+paths.split(":").length+" mod data folders");
            }
        } catch(Exception e) {throw new IllegalStateException("Cannot configure the song and save directories.",e);}
    }
    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        paused=getIntent().getBooleanExtra("paused",false);
        web=new WebView(this);
        profiles=new Profiles(this,web,false);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setBlockNetworkLoads(true);
        web.getSettings().setAllowFileAccess(false);
        web.getSettings().setAllowContentAccess(false);
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r){return true;}
        });
        web.addJavascriptInterface(new Bridge(),"Options");
        web.loadUrl("file:///android_asset/plugin.html");
        setContentView(web);
        getWindow().getDecorView().setSystemUiVisibility(5894);
    }
    @Override public void onBackPressed(){ if(!busy)finish(); }
    private void update(String text) {
        if(!isFinishing() && !isDestroyed()) web.evaluateJavascript("statusText("+JSONObject.quote(text)+")",null);
    }
    public final class Bridge {
        @JavascriptInterface public String saveProfiles(){
            JSONArray result=new JSONArray();
            if(paused || TrialGame.active)return result.toString();
            try{
                File root=getFilesDir();
                List<String> ids=SaveArchive.profiles(root);
                for(String id:ids){
                    File dir=SaveArchive.folder(root,id);
                    result.put(new JSONObject().put("id",id).put("name",SaveArchive.label(id))
                        .put("date",new File(dir,"save").lastModified())
                        .put("previous",SaveArchive.hasSave(SaveArchive.backup(dir))));
                }
                return result.toString();
            }catch(Exception e){return "null";}
        }
        @JavascriptInterface public void saveFile(String id,boolean previous){
            runOnUiThread(()->pickSave(id,previous));
        }
        @JavascriptInterface public void confirmSave(boolean yes){
            runOnUiThread(()->{
                if(pendingSave==null)return;
                File stage=pendingSave;pendingSave=null;
                String id=saveId;
                boolean apply=yes && savesAvailable();
                new Thread(()->{
                    String message=yes?"Close the game before importing.":"Import canceled.";
                    try{
                        if(apply){
                            SaveArchive.install(SaveArchive.folder(getFilesDir(),id),stage);
                            message="Imported "+SaveArchive.label(id)+". Ready for the next launch.";
                        }
                    }catch(IOException e){message="Could not install this save. Check free space and try again.";}
                    finally{discardSave(stage);}
                    finishTransfer(message);
                },"install-save").start();
            });
        }
        @JavascriptInterface public void profile(String snapshot){
            runOnUiThread(()->{if(!paused && !busy)profiles.pick(snapshot);});
        }
        @JavascriptInterface public String drivers(){return GpuChoice.catalog(PluginSettings.this).toString();}
        @JavascriptInterface public boolean hasDriver(){return DriverPack.installed(PluginSettings.this);}
        @JavascriptInterface public void pickDriver(){
            runOnUiThread(()->{
                if(paused || busy)return;
                try {startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),9);}
                catch(ActivityNotFoundException e){update("The file picker is unavailable.");}
            });
        }
        @JavascriptInterface public void confirmSong(boolean allow){
            runOnUiThread(()->{
                if(candidate==null)return;
                JSONObject mod=candidate;candidate=null;busy=false;
                if(!allow)discard(mod.optString("id"));
                web.evaluateJavascript("finishMod("+(allow?mod.toString():"null")+")",null);
            });
        }
        @JavascriptInterface public boolean gameTab(){return getIntent().getBooleanExtra("gameTab",false);}
        @JavascriptInterface public boolean profileTab(){return getIntent().getBooleanExtra("profilesTab",false);}
        @JavascriptInterface public boolean paused(){return paused;}
        @JavascriptInterface public String read(){return state(PluginSettings.this).toString();}
        @JavascriptInterface public void close(){runOnUiThread(()->onBackPressed());}
        @JavascriptInterface public void add(){
            runOnUiThread(()->{
                if(paused || busy)return;
                try {startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE),8);}
                catch(ActivityNotFoundException e){update("The folder picker is unavailable.");}
            });
        }
        @JavascriptInterface public String save(String json){
            try {
                JSONObject s=new JSONObject(json);
                PluginSettings c=PluginSettings.this;
                JSONArray old=state(c).optJSONArray("packs"), now=s.optJSONArray("packs");
                if(paused && old!=null) s.put("packs",old);
                if(!paused){
                    overlay(c,s);
                    int choice=s.optInt("driver",-1);
                    if(choice==1 && !DriverPack.installed(c))return "Import a driver ZIP first.";
                    if(choice>1 && GpuChoice.find(c,choice)==null)return "Driver unavailable on this Android version.";
                    if(choice<0 && state(c).optInt("driver",-1)>=0)DriverPack.retry(c);
                }
                if(!store(c,s))return "Could not save options.";
                if(!paused && now!=null){
                    Set<String> added=new HashSet<>();
                    for(int i=0;i<now.length();i++)added.add(now.getJSONObject(i).getString("id"));
                    runOnUiThread(()->staged.removeAll(added));
                }
                if(paused)apply(StartupProfile.runtime(c,s));
                else if(old!=null && now!=null) {
                    Set<String> keep=new HashSet<>();
                    for(int i=0;i<now.length();i++)keep.add(now.getJSONObject(i).getString("id"));
                    for(int i=0;i<old.length();i++){
                        String id=old.getJSONObject(i).getString("id");
                        if(!keep.contains(id)){
                            File removed=pack(c,id);
                            PreparedGame.remove(removed);
                            PreparedGame.remove(new File(c.getNoBackupFilesDir(),"song-movies/"+removed.getName()));
                        }
                    }
                }
                return "";
            } catch(IOException e){return e.getMessage();}
              catch(JSONException e){return "Invalid settings.";}
        }
    }
    private boolean savesAvailable(){return !paused && !TrialGame.active && SongJob.current==null;}
    private static void discardSave(File stage){
        try{SaveArchive.remove(stage);}catch(IOException ignored){}
    }
    private void clearPendingSave(){
        File stage=pendingSave;pendingSave=null;
        if(stage!=null)new Thread(()->discardSave(stage),"discard-save").start();
    }
    private void pickSave(String id,boolean previous){
        if(busy)return;
        if(!savesAvailable()){update("Close the game before transferring saves.");return;}
        boolean export=id!=null;
        Intent pick=new Intent(export?Intent.ACTION_CREATE_DOCUMENT:Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType(export?"application/zip":"*/*");
        if(export){
            try{SaveArchive.folder(getFilesDir(),id);}catch(IOException e){update("Choose a save first.");return;}
            String date=new java.text.SimpleDateFormat("yyyyMMdd-HHmmss",Locale.ROOT).format(new Date());
            pick.putExtra(Intent.EXTRA_TITLE,"DivaMix-"+SaveArchive.label(id).replace(" · ","-").replace(' ','-')+
                (previous?"-previous":"")+"-"+date+".zip");
        }
        saveId=id;previousSave=previous;
        try{startActivityForResult(pick,export?EXPORT_SAVE:IMPORT_SAVE);}
        catch(ActivityNotFoundException e){update("No file picker available.");}
    }
    private void finishTransfer(String message){
        runOnUiThread(()->{
            busy=false;
            if(!isDestroyed() && !isFinishing()){
                web.evaluateJavascript("importing(false)",null);
                update(message);
            }
        });
    }
    private void transferSave(boolean export,Uri uri){
        if(busy || !savesAvailable()){update("Close the game before transferring saves.");return;}
        if(uri==null || !"content".equals(uri.getScheme()) || (export && saveId==null)){
            update("Choose the save file again.");return;
        }
        busy=true;
        String id=saveId;
        boolean previous=previousSave;
        web.evaluateJavascript("importing(true)",null);
        update(export?"Exporting game data…":"Checking save ZIP…");
        new Thread(()->{
            File stage=null;
            try{
                if(export){
                    File dir=SaveArchive.folder(getFilesDir(),id);
                    if(previous)dir=SaveArchive.backup(dir);
                    try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                        if(out==null)throw new IOException();
                        SaveArchive.write(dir,id,out);
                    }
                    finishTransfer("Exported "+SaveArchive.label(id)+" to a ZIP.");
                }else{
                    stage=Files.createTempDirectory(getFilesDir().toPath(),".incoming-").toFile();
                    String loaded;
                    try(InputStream in=getContentResolver().openInputStream(uri)){
                        if(in==null)throw new IOException();
                        loaded=SaveArchive.read(in,stage);
                    }
                    File dir=SaveArchive.folder(getFilesDir(),loaded);
                    SaveArchive.recover(dir);
                    String question="Import "+SaveArchive.label(loaded)+"? "+
                        (SaveArchive.hasSave(dir)?"This replaces your progress now. One previous save will be kept. ":"This creates a save now. ")+
                        (loaded.startsWith("main")?"":"Use the same song packs to play it. ")+
                        "Other profiles stay unchanged.";
                    File ready=stage;
                    runOnUiThread(()->{
                        if(isFinishing() || isDestroyed()){discardSave(ready);return;}
                        pendingSave=ready;saveId=loaded;
                        web.evaluateJavascript("ask("+JSONObject.quote(question)+",answer=>Options.confirmSave(answer))",null);
                    });
                    stage=null;
                }
            }catch(Exception e){
                finishTransfer(export?"Export failed. Check free space or try another folder.":
                    "Import failed. Choose an intact DivaMix+ save ZIP (up to 128 MiB).");
            }finally{if(stage!=null)discardSave(stage);}
        },"transfer-save").start();
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request==EXPORT_SAVE || request==IMPORT_SAVE){
            if(result==RESULT_OK && data!=null)transferSave(request==EXPORT_SAVE,data.getData());
            else update("Save transfer canceled.");
            return;
        }
        if(profiles.result(request,result,data))return;
        if((request!=8 && request!=9) || paused || result!=RESULT_OK || data==null || data.getData()==null || busy)return;
        Uri uri=data.getData();
        busy=true;
        web.evaluateJavascript("importing(true)",null);
        if(request==9){
            update("Checking driver ZIP…");
            new Thread(()->{
                String resultText;
                try {resultText="Imported "+DriverPack.install(this,uri)+". Select Imported, then Save.";}
                catch(Exception e){resultText="Import failed. Choose an arm64 AdrenoTools ZIP with meta.json.";}
                String notice=resultText;
                runOnUiThread(()->{
                    busy=false;
                    if(!isDestroyed()){web.evaluateJavascript("importing(false);draw()",null);update(notice);}
                });
            },"driver-import").start();
            return;
        }
        new Thread(()->{
            String id=UUID.randomUUID().toString();
            File dest=new File(home(this),id);
            String error="Import failed. Check free space and the selected mod.";
            boolean success=false;
            try {
                if(!dest.mkdirs())throw new IOException("Cannot create mod folder.");
                PreparedGame.copyMod(this,uri,dest,(done,total)->runOnUiThread(()->update("Importing "+done/1048576+" MiB…")));
                SongLibrary songs=new SongLibrary(dest);
                songs.discover(ModPacks.roots(dest,false));
                for(SongLibrary.Song song:songs.songs.values())song.validate();
                String path=DocumentsContract.getTreeDocumentId(uri);
                String name=path.substring(Math.max(path.lastIndexOf('/'),path.lastIndexOf(':'))+1);
                JSONObject mod=new JSONObject().put("id",id).put("name",name).put("enabled",ModPacks.enabled(ModPacks.config(dest)));
                mod.put("songs",songs.songs.size());
                success=true;
                runOnUiThread(()->{
                    if(isFinishing() || isDestroyed()){new Thread(()->PreparedGame.remove(dest)).start();return;}
                    staged.add(id);
                    candidate=mod;
                    web.evaluateJavascript("reviewMod("+songs.songs.size()+")",null);
                });
            } catch(Exception e){ if(e instanceof IOException && e.getMessage()!=null && !e.getMessage().contains("/"))error=e.getMessage(); }
            finally {
                String message=error;
                if(!success){
                  PreparedGame.remove(dest);
                  runOnUiThread(()->{
                    busy=false;
                    if(!isDestroyed() && !isFinishing()) {
                        web.evaluateJavascript("importing(false)",null);
                        update(message);
                    }
                  });
                }
            }
        },"mod-import").start();
    }
}
