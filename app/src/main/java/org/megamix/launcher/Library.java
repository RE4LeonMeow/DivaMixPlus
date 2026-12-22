package org.megamix.launcher;

import android.app.Activity;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.View;
import android.webkit.*;
import java.io.*;
import java.nio.file.*;
import java.security.GeneralSecurityException;
import java.util.*;
import org.json.*;

public final class Library extends Activity {
    private static final String APP_HOST = "appassets.androidplatform.net";
    private static final String HOME = "https://" + APP_HOST + "/index.html";
    private SharedPreferences saved;
    private SharedPreferences labels;
    private WebView web;
    private boolean reading, pageReady, resumed;
    private static final int NOTICE_REQUEST=81;
    private SongJob permissionJob;
    private static final int SAVE_LOG = 10;
    private static final int IMPORT_KEYS = 11;
    private static final int IMPORT_FOLDER = 12;
    private static final String BASE_ID = "1/01001cc00fa1a000";
    private static final String UPDATE_ID = "2/01001cc00fa1a800";
    private static final int DEFAULT_HEIGHT = 720;
    private String initialPage;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        saved = getSharedPreferences("library", MODE_PRIVATE);
        labels = getSharedPreferences("package_names", MODE_PRIVATE);
        initialPage = state == null ? "home" : state.getString("page", "home");
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        web = new WebView(this);
        web.setBackgroundColor(0xff000000);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setAllowContentAccess(false);
        web.getSettings().setAllowFileAccess(false);
        web.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                Uri url = request.getUrl();
                String path = url.getPath();
                if ("https".equals(url.getScheme()) && APP_HOST.equals(url.getHost()) &&
                    path != null && path.matches("/(icons/)?[A-Za-z0-9_.+-]+")) {
                    try {
                        String mime = java.net.URLConnection.guessContentTypeFromName(path);
                        if (path.endsWith(".js")) mime = "application/javascript";
                        if (path.endsWith(".css")) mime = "text/css";
                        if (path.endsWith(".ttf")) mime = "font/ttf";
                        return new WebResourceResponse(mime, null, getAssets().open(path.substring(1)));
                    } catch (IOException ignored) { }
                }
                return new WebResourceResponse("text/plain", "UTF-8", 404, "Not Found",
                    Collections.emptyMap(), new ByteArrayInputStream(new byte[0]));
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return true;
            }
            @Override public void onPageFinished(WebView view, String url) {
                if (!url.equals(HOME)) return;
                PlaytestLog.event(Library.this,"Launcher page loaded");
                refresh();
                boolean first = !saved.contains("welcome") && !saved.contains(BASE_ID) && !PreparedGame.ready(PreparedGame.folder(Library.this));
                boolean returning=state!=null || getIntent().getBooleanExtra("returning",false);
                web.evaluateJavascript("init(" + JSONObject.quote(initialPage) + "," + first + "," + returning + ")", null);
                saved.edit().putBoolean("welcome", true).apply();
                pageReady=true;
                if(resumed)SongJob.attach(Library.this);
            }
        });
        web.addJavascriptInterface(new Actions(), "Diva");
        web.loadUrl(HOME);
        setContentView(web);
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("page", initialPage);
    }

    @Override protected void onResume(){
        super.onResume();resumed=true;
        if(pageReady)SongJob.attach(this);
    }
    @Override protected void onPause(){
        resumed=false;web.setKeepScreenOn(false);SongJob.detach(this);super.onPause();
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] grants){
        super.onRequestPermissionsResult(code,permissions,grants);
        if(code!=NOTICE_REQUEST || permissionJob==null || permissionJob!=SongJob.current)return;
        permissionJob=null;
        if(grants.length>0 && grants[0]==android.content.pm.PackageManager.PERMISSION_GRANTED)SongService.enable(this);
        else noNotifications();
    }
    void noNotifications(){
        web.evaluateJavascript("notificationUnavailable()",null);
    }
    @Override public void onBackPressed() {
        if(SongJob.current!=null){
            if(SongJob.current.background)moveTaskToBack(true);
            return;
        }
        web.evaluateJavascript("goBack()", result -> {
            if (!"true".equals(result)) finish();
        });
    }

    private void refresh() {
        JSONArray rows = new JSONArray();
        for (String id : new TreeSet<>(saved.getAll().keySet())) {
            if (!id.matches("[123]/[0-9a-f]{16}")) continue;
            String fallback = Uri.parse(saved.getString(id, "")).getLastPathSegment();
            String name = labels.getString(id, fallback == null ? id : fallback.substring(fallback.lastIndexOf('/') + 1));
            rows.put(new JSONArray().put(id).put(name));
        }
        int height=hasRuntime()?PluginSettings.height(this):saved.getInt("height",DEFAULT_HEIGHT);
        File game=PreparedGame.folder(this);
        boolean installed=hasRuntime() && PreparedGame.ready(game);
        int pending=0;
        if(installed)try{pending=InstalledDlc.missing(game,PreparedGame.selected(saved)).size();}
        catch(IOException e){pending=-1;}
        web.evaluateJavascript("sync(" + rows + "," + height + "," + reading + "," + installed + ","+pending+")", null);
    }

    private void message(String title, String detail) {
        web.evaluateJavascript("notice(" + JSONObject.quote(title) + "," + JSONObject.quote(detail) + ")", null);
    }

    private void info(String title,String detail){
        web.evaluateJavascript("notice("+JSONObject.quote(title)+","+JSONObject.quote(detail)+",null,true)",null);
    }
    private static final String[] SOCIAL={
        "https://ko-fi.com/4wu4teto","https://github.com/RE4LeonMeow","https://discord.gg/NkWB7E4nxV",
        "https://www.youtube.com/@4wu4","https://x.com/4wu4_","https://www.twitch.tv/4wu4_"
    };
    public final class Actions {
        @JavascriptInterface public String displayOptions(){return DisplayOptions.read(Library.this);}
        @JavascriptInterface public void setDisplay(int screens,int aspect,boolean skip,boolean aa){
            DisplayOptions.set(Library.this,screens,aspect,skip,aa);
        }
        @JavascriptInterface public void social(int i){
            if(i<0||i>=SOCIAL.length||!Branding.validLinks(SOCIAL))return;
            runOnUiThread(()->{
                try {startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(SOCIAL[i])));}
                catch(ActivityNotFoundException ex){message("Socials","No app can open this link.");}
            });
        }
        @JavascriptInterface public String about(){
            android.app.ActivityManager.MemoryInfo m=new android.app.ActivityManager.MemoryInfo();
            getSystemService(android.app.ActivityManager.class).getMemoryInfo(m);
            try {
                String v=getPackageManager().getPackageInfo(getPackageName(),0).versionName;
                return new JSONArray().put(v).put(android.os.Build.MODEL).put(m.availMem>>20).put(m.totalMem>>20).toString();
            }catch(Exception e){return "[]";}
        }
        @JavascriptInterface public void holiday(){
            runOnUiThread(()->{if(!reading && resumed)startActivity(new Intent(Library.this,Holiday.class));});
        }
        @JavascriptInterface public void holding(boolean down){
            runOnUiThread(()->web.setKeepScreenOn(down && resumed));
        }
        @JavascriptInterface public void cancelSongs(){
            runOnUiThread(()->{if(SongJob.current!=null)SongJob.current.cancel();});
        }
        @JavascriptInterface public void backgroundSongs(){
            runOnUiThread(()->{
                if(!resumed || SongJob.current==null || SongJob.current.done)return;
                if(android.os.Build.VERSION.SDK_INT>=33 &&
                    checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
                    permissionJob=SongJob.current;
                    requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},NOTICE_REQUEST);
                }else SongService.enable(Library.this);
            });
        }
        @JavascriptInterface public void profiles() { openOptions(false,true); }
        @JavascriptInterface public void pluginSettings(boolean gameTab) { openOptions(gameTab,false); }
        private void openOptions(boolean gameTab,boolean profilesTab) {
            runOnUiThread(() -> {
                if (hasRuntime() && !reading && !TrialGame.active)
                    startActivityForResult(new Intent(Library.this, PluginSettings.class)
                        .putExtra("gameTab",gameTab).putExtra("profilesTab",profilesTab),13);
            });
        }
        @JavascriptInterface public boolean runtimeInstalled() { return hasRuntime(); }
        @JavascriptInterface public void choosePreparedFolder() {
            runOnUiThread(() -> {
                if (reading || TrialGame.active) return;
                if (!saved.contains(BASE_ID) || !saved.contains(UPDATE_ID)) {
                    web.evaluateJavascript("missingForBoot("+saved.contains(BASE_ID)+")",null);
                    return;
                }
                try { startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE),IMPORT_FOLDER); }
                catch(ActivityNotFoundException e) { message("Game data","Android's folder picker is unavailable."); }
            });
        }
        @JavascriptInterface public void clearShaders() {
            runOnUiThread(() -> {
                if (!hasRuntime() || reading || TrialGame.active) return;
                File root=PreparedGame.folder(Library.this);
                if(root==null) { message("Shader cache","Game storage is unavailable."); return; }
                try {
                    ShaderCache.clear(getCacheDir().toPath(),root.toPath());
                    PlaytestLog.event(Library.this,"Shader caches cleared");
                    info("Shader cache","Cache cleared. DivaMix+ will rebuild it the next time you press Start.");
                } catch(IOException e) { message("Shader cache","Could not clear the cache."); }
            });
        }
        @JavascriptInterface public String report() {
            return PlaytestLog.report(Library.this,PluginSettings.height(Library.this));
        }
        @JavascriptInterface public void saveLog() {
            runOnUiThread(() -> {
                Intent save = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE);
                save.setType("text/plain");
                save.putExtra(Intent.EXTRA_TITLE,"DivaMix-playtest.txt");
                try { startActivityForResult(save,SAVE_LOG); }
                catch (ActivityNotFoundException e) { message("Logs","Android's save dialog is unavailable."); }
            });
        }
        @JavascriptInterface public void startPressed() {
            final String error=Branding.check(getAssets(),SOCIAL);
            runOnUiThread(() -> {
                if(error!=null){message("DivaMix+",error);return;}
                if(hasRuntime()) startGame(); else prepare(null);
            });
        }
        @JavascriptInterface public void importKeys() {
            runOnUiThread(() -> {
                if (reading) return;
                Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE);
                picker.setType("*/*");
                try { startActivityForResult(picker,IMPORT_KEYS); }
                catch (ActivityNotFoundException e) { message("Prepare game","Android's document picker is unavailable."); }
            });
        }
        @JavascriptInterface public void page(String value) {
            runOnUiThread(() -> initialPage = value);
        }
        @JavascriptInterface public void choose(int slot) {
            if (slot < 1 || slot > 3) return;
            runOnUiThread(() -> {
                if (reading) return;
                PlaytestLog.event(Library.this,"Package picker opened for slot " + slot);
                Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE);
                picker.setType("*/*");
                picker.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, slot == PackageIndex.DLC);
                try { startActivityForResult(picker, slot); }
                catch (ActivityNotFoundException e) { message("ROM selection", "Android's document picker is unavailable."); }
            });
        }
        @JavascriptInterface public void remove(String id) {
            runOnUiThread(() -> {
                if (reading || !id.matches("[123]/[0-9a-f]{16}")) return;
                saved.edit().remove(id).apply();
                labels.edit().remove(id).apply();
                PlaytestLog.event(Library.this,"Selection removed from slot " + id.charAt(0));
                releaseUnused();
                refresh();
            });
        }
        @JavascriptInterface public void resolution(int height) {
            if (Arrays.asList(216,288,360,432,480,486,540,576,648,720,1080,1440).contains(height)) {
                saved.edit().putInt("height",height).apply();
                if(hasRuntime())PluginSettings.selectHeight(Library.this,height);
                PlaytestLog.event(Library.this,"Render height set to " + height + "p");
            }
        }
        @JavascriptInterface public int gameStorage(){
            return GameStorage.card(Library.this)?(GameStorage.root(Library.this)==null?3:2):
                (GameStorage.removable(Library.this)==null?0:1);
        }
        @JavascriptInterface public void moveStorage(boolean card){
            runOnUiThread(()->{
                if(reading||TrialGame.active||SongJob.current!=null)return;
                reading=true;refresh();
                getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                web.evaluateJavascript("setupProgress(0,0)",null);
                new Thread(()->{
                    long[] last={0};String result;boolean ok;
                    try{
                        result=GameStorage.change(Library.this,card,(done,total)->{
                            if(done-last[0]<(32L<<20)&&done!=total)return;
                            last[0]=done;
                            runOnUiThread(()->{if(!isDestroyed())web.evaluateJavascript("setupProgress("+done+","+total+")",null);});
                        });
                        ok=true;
                    }catch(Exception e){result="Could not move game data. Check free space and the SD card. "+e.getMessage();ok=false;}
                    final String text=result;final boolean success=ok;
                    runOnUiThread(()->{
                        reading=false;
                        if(isDestroyed())return;
                        getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                        web.evaluateJavascript("endShaderProgress()",null);refresh();
                        if(success)info("Storage",text);else message("Storage",text);
                    });
                },"game-storage").start();
            });
        }
        @JavascriptInterface public void editController() {
            runOnUiThread(()->{if(!reading && resumed)startActivity(new Intent(Library.this, ControllerEditor.class));});
        }
        @JavascriptInterface public void wish(){
            runOnUiThread(()->{if(!reading && resumed)startActivity(new Intent(Library.this,Holiday.class).putExtra("wish",true));});
        }
        @JavascriptInterface public void editControls() {
            PlaytestLog.event(Library.this,"Touch editor opened");
            runOnUiThread(() -> startActivity(new Intent(Library.this, LayoutEditor.class)));
        }
    }

    private String displayName(Uri uri) {
        try (Cursor cursor = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) return cursor.getString(0);
        }
        return uri.getLastPathSegment();
    }

    private boolean hasRuntime() {
        return new File(getApplicationInfo().nativeLibraryDir,"libdmhost.so").isFile();
    }

    private void startGame() {
        if(reading || TrialGame.active) return;
        File game=PreparedGame.folder(this);
        Set<String> selected=PreparedGame.selected(saved);
        if(PreparedGame.ready(game) && !InstalledDlc.matches(game,selected)){
            try{
                // Pending add-ons are installed only by the explicit ROM action.
                selected.removeAll(InstalledDlc.missing(game,selected));
                InstalledDlc.activate(game,null,selected);
                refresh();
            }catch(IOException e){message("DLC",e.getMessage());return;}
        }
        if(game==null && GameStorage.card(this)){message("Storage","Reconnect the SD card containing your game data.");return;}
        if(!PreparedGame.ready(game)) {
            if(!selected.contains(BASE_ID) || !selected.contains(UPDATE_ID)){
                web.evaluateJavascript("missingForBoot("+selected.contains(BASE_ID)+")",null);
            } else web.evaluateJavascript("requestImportKeys()",null);
            return;
        }
        reading=true;
        refresh();
        SongJob.start(this,game);
    }
    void showJob(SongJob job){
        if(!resumed || !pageReady || isFinishing() || isDestroyed())return;
        if(!reading){reading=true;refresh();}
        if(!job.done){
            getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            web.evaluateJavascript("songProgress("+job.percent+","+job.index+","+job.total+","+job.background+","+job.cancelled+")",null);
            return;
        }
        getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        SongJob.current=null;
        if(job.cancelled || job.error!=null){
            reading=false;
            web.evaluateJavascript("endShaderProgress()",null);
            refresh();
            if(job.cancelled)info("Conversion cancelled","Completed videos are saved. To skip mods, open Settings → Game & Mods → Mods and turn off Enable data mods.");
            else message("Songs and saves",job.error+" Check your storage and enabled mods.");
            return;
        }
        buildShaders(job.game);
    }

    private void buildShaders(File game){
        web.evaluateJavascript("endShaderProgress()",null);
        new Thread(() -> {
            String error=null;
            try {
                boolean built=ShaderCache.prepare(game.toPath().resolve("shaders.dmsv"),getCacheDir().toPath(),
                    (done,total) -> runOnUiThread(() -> {
                        if(!isDestroyed() && !isFinishing()) web.evaluateJavascript("shaderProgress("+done+","+total+")",null);
                    }));
                PlaytestLog.event(this,built ? "Shader cache built; starting native runtime" : "Verified shader cache reused; starting native runtime");
            } catch(IOException | RuntimeException | UnsatisfiedLinkError e) {
                error="Could not read installed data or build its shader cache. Check storage and available space.";
                PlaytestLog.event(this,"Shader preparation failed: "+e.getClass().getSimpleName());
            }
            final String feedback=error;
            runOnUiThread(() -> {
                if(isDestroyed() || isFinishing()) return;
                reading=false;
                web.evaluateJavascript("endShaderProgress()",null);
                refresh();
                if(feedback==null){
                    if(!resumed)return;
                    try{
                        System.loadLibrary("dmhost");
                    }catch(UnsatisfiedLinkError loadFailure){
                        String detail=String.valueOf(loadFailure.getMessage()).replaceAll("/[^ ]+","[file]");
                        PlaytestLog.event(this,"Android loader API "+android.os.Build.VERSION.SDK_INT+": "+detail.substring(0,Math.min(220,detail.length())));
                        message("Game library","Android could not load the game library. Open Settings > Logs for details.");
                        return;
                    }
                    startActivity(new Intent(this,TrialGame.class));
                }
                else message("Shader cache",feedback);
            });
        },"shader-cache").start();
    }

    private void prepare(Uri keyUri) {
        if (reading) return;
        if (!saved.contains(BASE_ID) || !saved.contains(UPDATE_ID)) {
            web.evaluateJavascript("missingForBoot("+saved.contains(BASE_ID)+")",null);
            return;
        }
        reading=true;
        refresh();
        PlaytestLog.event(this,"Start: checking US base and update");
        final Uri base=Uri.parse(saved.getString(BASE_ID,""));
        final Uri update=Uri.parse(saved.getString(UPDATE_ID,""));
        new Thread(() -> {
            String result;
            boolean needsKeys=false;
            try {
                try (InputStream stream=getContentResolver().openInputStream(base)) {
                    if(stream==null) throw new IOException("Base game unavailable.");
                    PackageIndex.identify(stream,PackageIndex.BASE);
                }
                try (InputStream stream=getContentResolver().openInputStream(update)) {
                    if(stream==null) throw new IOException("Update unavailable.");
                    PackageIndex.identify(stream,PackageIndex.UPDATE);
                }
                Path modules=getNoBackupFilesDir().toPath().resolve("exefs-us-1.0.6");
                synchronized (UpdateExeFs.class) {
                    if (!UpdateExeFs.verified(modules)) {
                        if (keyUri==null) needsKeys=true;
                        else {
                            PlaytestLog.event(this,"Import: verifying update and extracting executable modules");
                            android.os.ParcelFileDescriptor fd=getContentResolver().openFileDescriptor(update,"r");
                            if(fd==null) throw new IOException("Update unavailable.");
                            try(FileInputStream data=new android.os.ParcelFileDescriptor.AutoCloseInputStream(fd);
                                InputStream keys=getContentResolver().openInputStream(keyUri)) {
                                if(keys==null) throw new IOException("Key file unavailable.");
                                if(Files.exists(modules)) UpdateExeFs.removePrepared(modules);
                                UpdateExeFs.extract(data.getChannel(),UpdateExeFs.readKeys(keys),null,modules);
                            }
                        }
                    }
                }
                result="";
                if(!needsKeys) {
                    PlaytestLog.event(this,"ExeFS verified: six modules and process metadata. Mapping game memory.");
                    try(MappedGame game=MappedGame.open(modules,getCacheDir().toPath())) {
                        PlaytestLog.event(this,"Mapped all six modules in "+game.span()+" bytes of virtual address space. Stopped before rtld execution.");
                        result="All six game modules loaded into memory. This build stops before the game's first instruction. You can save the startup report in Settings > Logs.";
                    }
                }
            } catch(IOException | GeneralSecurityException | android.system.ErrnoException | RuntimeException e) {
                String cause=e instanceof android.system.ErrnoException ? " errno "+((android.system.ErrnoException)e).errno : "";
                PlaytestLog.event(this,"Startup preparation failed ("+e.getClass().getSimpleName()+cause+")");
                result=e instanceof FileSystemException || e instanceof FileNotFoundException || e instanceof SecurityException ?
                    "Could not access a selected file or write the prepared files. Check free space and select the base and update again from local storage." :
                    "Preparation failed. "+(e.getMessage()==null ? "Check the selected files." : e.getMessage());
            }
            final String feedback=result;
            final boolean prompt=needsKeys;
            runOnUiThread(() -> {
                if(isDestroyed() || isFinishing()) return;
                reading=false;
                refresh();
                if(prompt) web.evaluateJavascript("requestImportKeys()",null);
                else message("Game startup",feedback);
            });
        },"game-prepare").start();
    }

    @Override protected void onActivityResult(int slot, int result, Intent data) {
        super.onActivityResult(slot, result, data);
        if(slot==13){refresh();return;}
        if(slot==IMPORT_FOLDER || (slot==IMPORT_KEYS && hasRuntime())) {
            if(result!=RESULT_OK || data==null || data.getData()==null || reading) return;
            boolean phone=slot==IMPORT_KEYS;
            boolean addonsOnly=phone && PreparedGame.ready(PreparedGame.folder(this));
            Uri tree=data.getData();
            Set<String> ids=PreparedGame.selected(saved);
            reading=true; refresh();
            getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            if(phone)web.evaluateJavascript("setupProgress(0,0)",null);
            new Thread(() -> {
                String outcome=addonsOnly?"DLC installed. Press Start to play.":"Game data is ready. Press Start to play.";
                boolean success=false;
                try {
                    long[] last={0};
                    PreparedGame.install(this,tree,ids,(done,total) -> {
                        if(done!=0 && done!=total && done-last[0]<(16L<<20))return;
                        last[0]=done;
                        runOnUiThread(() -> {
                            if(!isFinishing() && !isDestroyed())
                                web.evaluateJavascript((phone?"setupProgress(":"importProgress(")+done+","+total+")",null);
                        });
                    },phone);
                    success=true;
                    PlaytestLog.event(this,phone?"Phone installation verified":"Prepared folder imported");
                } catch(Exception e) {
                    StackTraceElement[] trace=e.getStackTrace();
                    String at=trace.length>0?trace[0].getFileName()+" line "+trace[0].getLineNumber():"unknown";
                    PlaytestLog.event(this,(addonsOnly?"DLC":"Game")+" installation failed: "+e.getClass().getSimpleName()+" at "+at);
                    outcome=e instanceof IOException && e.getMessage()!=null && !e.getMessage().contains("/") ? e.getMessage()
                        : "Check free space and access to the selected files. Use local storage and your own prod.keys.";
                }
                String resultText=outcome;
                boolean launch=phone&&success&&!addonsOnly;
                runOnUiThread(() -> {
                    reading=false;
                    getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    if(isFinishing() || isDestroyed())return;
                    if(phone)web.evaluateJavascript("endShaderProgress()",null);
                    refresh();
                    if(launch)startGame();
                    else if(addonsOnly && resultText.startsWith("DLC installed."))info("DLC",resultText);
                    else message(addonsOnly?"DLC":"Game data",resultText+(addonsOnly?" You can still press Start to play without pending DLC.":""));
                });
            },"game-data-import").start();
            return;
        }
        if(slot==IMPORT_KEYS) {
            if(result==RESULT_OK && data!=null && data.getData()!=null) prepare(data.getData());
            return;
        }
        if (slot == SAVE_LOG) {
            if (result == RESULT_OK && data != null && data.getData() != null) {
                Uri target = data.getData();
                new Thread(() -> {
                    String feedback = "Playtest log saved.";
                    try (OutputStream out = getContentResolver().openOutputStream(target,"wt")) {
                        if (out == null) throw new IOException();
                        String report = PlaytestLog.report(this,PluginSettings.height(this));
                        out.write(report.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    } catch (IOException | RuntimeException e) { feedback = "The log could not be saved."; }
                    final String text = feedback;
                    runOnUiThread(() -> {
                        if (!isDestroyed() && !isFinishing()) {if(text.equals("Playtest log saved."))info("Logs",text);else message("Logs",text);}
                    });
                },"log-export").start();
            }
            return;
        }
        if (result != RESULT_OK || data == null || slot < 1 || slot > 3) return;
        List<Uri> uris = new ArrayList<>();
        if (data.getClipData() != null) {
            for (int i = 0; i < data.getClipData().getItemCount(); i++)
                uris.add(data.getClipData().getItemAt(i).getUri());
        } else if (data.getData() != null) uris.add(data.getData());
        reading = true;
        refresh();
        new Thread(() -> {
            String error = null;
            try {
                Map<String, Uri> choices = new LinkedHashMap<>();
                SharedPreferences.Editor names = labels.edit();
                for (Uri uri : uris) {
                    try (InputStream stream = getContentResolver().openInputStream(uri)) {
                        if (stream == null) throw new IOException("Unable to open selection.");
                        String id = slot + "/" + PackageIndex.identify(stream, slot);
                        choices.put(id, uri);
                        names.putString(id, displayName(uri));
                    }
                }
                synchronized (Library.class) {
                    SharedPreferences.Editor change = saved.edit();
                    try {
                        for (Map.Entry<String, Uri> choice : choices.entrySet()) {
                            getContentResolver().takePersistableUriPermission(choice.getValue(), Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            change.putString(choice.getKey(), choice.getValue().toString());
                        }
                        change.apply();
                        names.apply();
                        PlaytestLog.event(this,"Slot " + slot + ": accepted " + choices.size() + " package(s)");
                    } finally { releaseUnused(); }
                }
            } catch (IOException | RuntimeException e) {
                PlaytestLog.event(this,"Slot " + slot + ": selection failed (" + e.getClass().getSimpleName() + ")");
                error = e.getMessage() == null ? "Unable to read the selected package." : e.getMessage();
            }
            final String resultMessage = error;
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing()) return;
                reading = false;
                refresh();
                if (resultMessage != null) message("ROM selection", resultMessage);
            });
        }, "NSP-directory").start();
    }

    private void releaseUnused() {
        Collection<?> selected = saved.getAll().values();
        for (UriPermission grant : getContentResolver().getPersistedUriPermissions()) {
            if (!selected.contains(grant.getUri().toString()))
                getContentResolver().releasePersistableUriPermission(grant.getUri(), Intent.FLAG_GRANT_READ_URI_PERMISSION);
        }
    }
}
