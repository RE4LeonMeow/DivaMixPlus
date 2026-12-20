package org.megamix.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.system.Os;
import android.system.ErrnoException;
import org.json.JSONObject;

final class DisplayOptions {
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("library",0);}
    static int layout(Context c){
        int requested=prefs(c).getInt("screens",0);
        // A Galaxy Z Fold has a cover and an inner panel, not two play surfaces.
        // Keep both halves in the Activity. The renderer rechecks the visible
        // aspect on each resize, including folding during a running session.
        return requested==2 && bookFold()?1:requested;
    }
    static boolean bookFold(){
        return android.os.Build.MODEL.toUpperCase(java.util.Locale.ROOT).startsWith("SM-F9");
    }
    static String read(Context c){
        SharedPreferences p=prefs(c);
        return new org.json.JSONArray().put(layout(c)).put(p.getInt("aspect",0))
            .put(p.getBoolean("skipIntro",false)).put(PluginSettings.state(c).optInt("oversample")==1).put(bookFold()).toString();
    }
    static void set(Context c,int screens,int aspect,boolean skip,boolean aa){
        if(screens<0 || screens>2 || aspect<0 || aspect>4)return;
        prefs(c).edit().putInt("screens",screens).putInt("aspect",aspect).putBoolean("skipIntro",skip).apply();
        JSONObject s=PluginSettings.state(c);
        if(PluginSettings.height(c)!=720)aa=false;
        try{s.put("oversample",aa?1:-1);}catch(org.json.JSONException impossible){return;}
        PluginSettings.store(c,s);
    }
    static void activate(Context c,JSONObject s) throws ErrnoException {
        int screen=layout(c),aspect=prefs(c).getInt("aspect",0);
        if(bookFold())Os.setenv("DIVAMIX_BOOK_FOLD","1",true);
        else Os.unsetenv("DIVAMIX_BOOK_FOLD");
        if(screen==1)Os.setenv("DIVAMIX_HALVES","1",true);
        else Os.unsetenv("DIVAMIX_HALVES");
        if(aspect>0)Os.setenv("DIVAMIX_FIT",Integer.toString(aspect==2?1:aspect==3?2:0),true);
        else Os.unsetenv("DIVAMIX_FIT");
        if(aspect==4)Os.setenv("DM_PRESENT_ASPECT","21:9",true);
        else Os.unsetenv("DM_PRESENT_ASPECT");
        int compat=s.optInt("modelFix",-1);
        boolean safer=compat==1 || (compat<0 && "SM-F916B".equalsIgnoreCase(android.os.Build.MODEL));
        for(String flag:new String[]{"DM_VK_QUIRK_VB_REBIND","DM_VK_QUIRK_FEEDBACK_COPY"}){
            if(safer)Os.setenv(flag,"1",true);
            else Os.unsetenv(flag);
        }
        PlaytestLog.event(c,"Screens "+screen+", aspect "+aspect+", model workaround "+safer+
            ", oversampling "+(s.optInt("oversample")==1)+", extra FT "+(s.optInt("ftFull")==1));
    }
}
