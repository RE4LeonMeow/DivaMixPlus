package org.megamix.launcher;

import android.content.Context;
import android.os.Build;
import org.json.*;

final class StartupProfile {
    static boolean recovery(Context c){
        int choice=PluginSettings.state(c).optInt("startup",-1);
        return choice==1 || (choice<0 && (Build.MODEL.equalsIgnoreCase("2311DRK48G") ||
            Build.MODEL.equalsIgnoreCase("Infinix X6885") || Build.MODEL.equalsIgnoreCase("X6885")));
    }
    static JSONObject runtime(Context c,JSONObject saved){
        if(!recovery(c))return saved;
        try{
            JSONObject copy=new JSONObject(saved.toString());
            // Only change this launch. Keep save selection, personal settings and the library intact.
            copy.put("skipLogos",1).put("difficultyTest",-1).put("touchMode",0)
                .put("oversample",-1).put("upscale",-1).put("memory",1)
                .put("ftLight",-1).put("ftFull",-1).put("taa",-1).put("driver",0);
            return copy;
        }catch(JSONException impossible){throw new AssertionError(impossible);}
    }
}
