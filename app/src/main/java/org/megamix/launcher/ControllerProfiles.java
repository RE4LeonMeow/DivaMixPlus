package org.megamix.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.system.Os;
import android.system.ErrnoException;
import android.view.InputDevice;
import java.util.*;


final class ControllerProfiles {
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("pad-profiles",0);}
    static String key(InputDevice d){
        if(d==null || d.isVirtual() || (!d.supportsSource(InputDevice.SOURCE_GAMEPAD) && !d.supportsSource(InputDevice.SOURCE_JOYSTICK)))return null;
        String id=d.getDescriptor();
        return id!=null && id.matches("[a-zA-Z0-9_-]{1,63}")?id:null;
    }
    static String read(Context c,String key){
        SharedPreferences p=prefs(c);
        String value=p.getString(key,p.getString("ALL",PadBindings.DEFAULT));
        return PadBindings.valid(value)?value:PadBindings.DEFAULT;
    }
    static boolean save(Context c,String key,String mapping){
        if(key==null || !key.matches("[a-zA-Z0-9_-]{1,63}") || !PadBindings.valid(mapping))return false;
        SharedPreferences p=prefs(c);
        SharedPreferences.Editor edit=p.edit();
        if(mapping.equals(PadBindings.DEFAULT) && ("ALL".equals(key)||!p.contains("ALL")))edit.remove(key);
        else edit.putString(key,mapping);
        return edit.commit();
    }
    static void activate(Context c)throws ErrnoException{
        for(Map.Entry<String,?> entry:prefs(c).getAll().entrySet()){
            String value=String.valueOf(entry.getValue());
            if(PadBindings.valid(value) && entry.getKey().matches("[a-zA-Z0-9_-]{1,63}"))
                Os.setenv("DIVAMIX_PAD_"+entry.getKey(),value,true);
        }
    }
}
