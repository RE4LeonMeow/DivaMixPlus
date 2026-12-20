package org.megamix.launcher;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

public final class LayoutEditor extends Activity {
    private static native float[] defaultBox(String name, int width, int height, int dpi);
    private boolean nativeLayout;
    private Profiles profiles;
    @Override protected void onActivityResult(int request,int result,android.content.Intent data){
        super.onActivityResult(request,result,data);
        profiles.result(request,result,data);
    }
    static final String[] IDS = {"a","b","x","y","l","r","zl","zr","minus","plus","ls","rs","stick_l","stick_r","dpad","menu"};
    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("controls", MODE_PRIVATE);
    }
    static float[] savedBox(Context context, String id) {
        String encoded = prefs(context).getString("box/" + id, null);
        if (encoded == null) return null;
        try { return decode(new JSONArray(encoded)); }
        catch (JSONException e) { return null; }
    }
    static float[] decode(JSONArray row) throws JSONException {
        if (row.length() != 5) throw new JSONException("Invalid control");
        float[] result = new float[5];
        for (int i = 0; i < 5; i++) {
            double value = row.getDouble(i);
            if (!Double.isFinite(value) || value < 0 || value > 1 || ((i == 2 || i == 3) && value < .01))
                throw new JSONException("Invalid control dimension");
            result[i] = (float)value;
        }
        return result;
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        try {
            System.loadLibrary("dmhost");
            nativeLayout = true;
        } catch (UnsatisfiedLinkError unavailable) {
            nativeLayout = false;
        }
        getWindow().getDecorView().setSystemUiVisibility(5894);
        WebView view = new WebView(this);
        profiles=new Profiles(this,view,true);
        view.getSettings().setJavaScriptEnabled(true);
        view.getSettings().setAllowFileAccess(false);
        view.getSettings().setAllowContentAccess(false);
        view.getSettings().setBlockNetworkLoads(true);
        view.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return true; }
        });
        view.addJavascriptInterface(new Editor(), "Editor");
        view.loadUrl("file:///android_asset/controls.html");
        setContentView(view);
    }
    private int gamepadOpacity() {
        File game = PreparedGame.folder(this);
        if (game == null) return 50;
        try (BufferedReader settings = Files.newBufferedReader(new File(game,"settings.txt").toPath())) {
            for (String line; (line = settings.readLine()) != null;) {
                if (line.startsWith("opacity="))
                    return Math.max(20, Math.min(80, Integer.parseInt(line.substring(8).trim())));
            }
        } catch (IOException | NumberFormatException ignored) {
            // Before the first launch the runtime uses its default.
        }
        return 50;
    }

    static boolean write(Context c,JSONObject all)throws JSONException{
        SharedPreferences.Editor change=prefs(c).edit();
        for(String id:IDS){
            if(!all.has(id)){change.remove("box/"+id);continue;}
            JSONArray row=all.getJSONArray(id);
            decode(row);
            change.putString("box/"+id,row.toString());
        }
        return change.commit();
    }
    private final class Editor {
        @JavascriptInterface public void profile(String snapshot){
            runOnUiThread(()->profiles.pick(snapshot));
        }
        @JavascriptInterface public String theme(boolean layout){
            try(BufferedReader reader=new BufferedReader(new java.io.InputStreamReader(getAssets().open(layout?"overlay/layout.tsv":"overlay/theme.tsv"),"UTF-8"))){
                StringBuilder rows=new StringBuilder();
                for(String line;(line=reader.readLine())!=null;)rows.append(line).append('\n');
                return rows.toString();
            }catch(IOException e){return "";}
        }
        @JavascriptInterface public String load(int width, int height) throws JSONException {
            JSONObject data = new JSONObject(), defaults = new JSONObject(), edits = new JSONObject();
            int dpi = getResources().getDisplayMetrics().densityDpi;
            for (String id : IDS) {
                float[] base = nativeLayout ? defaultBox(id,width,height,dpi) : null;
                if (base != null) defaults.put(id,new JSONArray(base));
                float[] box = savedBox(LayoutEditor.this, id);
                if (box != null) edits.put(id,new JSONArray(box));
            }
            return data.put("defaults",defaults).put("edits",edits)
                    .put("opacity",gamepadOpacity()).toString();
        }
        @JavascriptInterface public boolean save(String json) {
            try {
                JSONObject all = new JSONObject(json);
                if(!write(LayoutEditor.this,all))return false;
                close();
                return true;
            } catch (JSONException e) { return false; }
        }
        @JavascriptInterface public void close() { runOnUiThread(LayoutEditor.this::finish); }
    }
}
