package org.megamix.launcher;

import android.app.NativeActivity;
import android.content.Intent;
import android.os.Bundle;
import android.system.Os;
import android.system.ErrnoException;

public final class TrialGame extends org.nx2a.ExternalActivity {
    @Override protected boolean useExternalDisplay() {
        return DisplayOptions.layout(this)==2;
    }
    static volatile boolean active;
    private static native void thermalLimit(boolean enabled);
    private android.os.PowerManager power;
    private boolean warm, exiting;
    private int lastStatus=-1;
    private final android.os.PowerManager.OnThermalStatusChangedListener thermal=this::temperature;
    private void temperature(int status) {
        if(status==lastStatus || isFinishing() || isDestroyed())return;
        lastStatus=status;
        if(status>=android.os.PowerManager.THERMAL_STATUS_MODERATE)warm=true;
        else if(status==android.os.PowerManager.THERMAL_STATUS_NONE)warm=false;
        thermalLimit(warm);
        PlaytestLog.event(this,"Android thermal status "+status+", cooling cap "+warm);
        if(!warm || status<android.os.PowerManager.THERMAL_STATUS_MODERATE)return;
        android.widget.TextView banner=new android.widget.TextView(this);
        banner.setText(status>=android.os.PowerManager.THERMAL_STATUS_SEVERE ?
            "Thermal throttling  •  Pause to let your phone cool" :
            "Phone warming up  •  30 FPS limit active");
        banner.setTextColor(0xfffafafa);
        banner.setTextSize(14);
        int dp=Math.max(1,Math.round(getResources().getDisplayMetrics().density));
        banner.setPadding(16*dp,10*dp,16*dp,10*dp);
        android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();
        bg.setColor(0xed171a25);bg.setCornerRadius(12*dp);banner.setBackground(bg);
        android.widget.FrameLayout.LayoutParams lp=new android.widget.FrameLayout.LayoutParams(-2,-2,
            android.view.Gravity.TOP|android.view.Gravity.END);
        lp.setMargins(0,14*dp,64*dp,0);
        addContentView(banner,lp);
        banner.setAlpha(0);banner.animate().alpha(1).setDuration(180).start();
        banner.postDelayed(()->banner.animate().alpha(0).setDuration(240).withEndAction(()->{
            if(banner.getParent() instanceof android.view.ViewGroup)
                ((android.view.ViewGroup)banner.getParent()).removeView(banner);
        }).start(),4200);
    }
    public void returnHome(){
        runOnUiThread(()->{
            if(exiting || isFinishing() || isDestroyed())return;
            exiting=true;
            new android.app.AlertDialog.Builder(this).setTitle("Return to DivaMix+?")
                .setMessage("This ends the current session. Unsaved progress will be lost.")
                .setNegativeButton("Cancel",null)
                .setPositiveButton("Return",(dialog,which)->{
                    Bundle token=new Bundle();
                    token.putBinder("runtime",new android.os.Binder());
                    startActivity(new Intent(this,ReturnHome.class).putExtras(token));
                    finish();
                }).setOnDismissListener(dialog->exiting=false).show();
        });
    }
    static native void setControl(String name, float[] box);
    public void openGraphics() {
        runOnUiThread(() -> {
            if (!isFinishing() && !isDestroyed())
                startActivity(new Intent(this, PluginSettings.class).putExtra("paused",true));
        });
    }

    public void openControlEditor() {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            startActivity(new Intent(this, LayoutEditor.class));
        });
    }

    @Override public void onResume() {
        super.onResume();
        for (String id : LayoutEditor.IDS) setControl(id, LayoutEditor.savedBox(this, id));
    }
    @Override public void onCreate(Bundle state) {
        try {
            java.io.File game=PreparedGame.folder(this);
            if(game==null)throw new IllegalStateException("Game storage is unavailable.");
            ControllerProfiles.activate(this);
            Os.setenv("DIVAMIX_CONTENT_DIR",game.getAbsolutePath(),true);
            Os.setenv("DM_SHARED_FONT_EXT",new java.io.File(game,"nintendo_ext.ttf").getAbsolutePath(),true);
            java.io.File addons = new java.io.File(game,"aoc");
            if (addons.isDirectory()) Os.setenv("DM_AOC_DIR",addons.getAbsolutePath(),true);
            else Os.unsetenv("DM_AOC_DIR");
            Os.setenv("DM_VK_SHADERS",getCacheDir().toPath().resolve(ShaderCache.FILE).toString(),true);
            Os.setenv("DIVAMIX_AVC_FOUR_SLOTS","1",true);
            if ("RMX3630".equalsIgnoreCase(android.os.Build.MODEL)) {
                Os.setenv("DIVAMIX_PRESENT_720","1",false);
                // On the G99, avoid spending two milliseconds polling each
                // long wait. Keep short handoffs and the game clock intact.
                Os.setenv("DM_YIELD_BACKOFF","100:750",false);
            }
        } catch (ErrnoException e) { throw new IllegalStateException("Could not configure the game runtime.",e); }
        active=true;
        System.loadLibrary("dmhost");
        PluginSettings.start(this);
        super.onCreate(state);
        power=getSystemService(android.os.PowerManager.class);
        power.addThermalStatusListener(getMainExecutor(),thermal);
        temperature(power.getCurrentThermalStatus());
    }
    @Override public void onDestroy() {
        if(power!=null)power.removeThermalStatusListener(thermal);
        try { super.onDestroy(); } finally { active=false; }
    }
}
