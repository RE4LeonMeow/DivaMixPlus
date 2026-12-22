package org.megamix.launcher;

import android.app.Application;
import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import java.time.Instant;
import java.io.*;
import java.util.ArrayDeque;

public final class PlaytestLog extends Application {
    private static final int LIMIT = 24000;

    @Override public void onCreate() {
        super.onCreate();
        event(this, "Application started");
        Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        if (previous != null) Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try {
                StringBuilder details = new StringBuilder("Uncaught Java exception");
                Throwable cause = error;
                for (int depth = 0; cause != null && depth < 4; depth++, cause = cause.getCause()) {
                    details.append("\n").append(cause.getClass().getName());
                    StackTraceElement[] frames = cause.getStackTrace();
                    for (int i = 0; i < Math.min(12, frames.length); i++)
                        details.append("\n  ").append(frames[i]);
                }
                append(this, details.toString(), true);
            } finally { previous.uncaughtException(thread, error); }
        });
    }

    static void event(Context context, String message) { append(context, message, false); }

    private static synchronized void append(Context context, String message, boolean sync) {
        SharedPreferences store = context.getSharedPreferences("playtest", MODE_PRIVATE);
        String text = store.getString("events", "") + Instant.now() + "  " + message + "\n";
        if (text.length() > LIMIT) text = text.substring(text.indexOf('\n',text.length()-LIMIT)+1);
        SharedPreferences.Editor change = store.edit().putString("events",text);
        if (sync) change.commit(); else change.apply();
    }

    static String report(Context context, int height) {
        String version = "unknown";
        try {
            version = context.getPackageManager().getPackageInfo(context.getPackageName(),0).versionName;
        } catch (android.content.pm.PackageManager.NameNotFoundException ignored) { }
        return "DivaMix+ " + version + "\nDevice: " + Build.MANUFACTURER + " " + Build.MODEL
            + "\nAndroid: " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")"
            + "\nRender height preference: " + height + "p\n\n"
            + context.getSharedPreferences("playtest", MODE_PRIVATE).getString("events","")
            + (Build.VERSION.SDK_INT >= 30 ? ExitHistory.recent(context) : "")
            + nativeSummary(context);
    }

    // Include bounded diagnostic lines, never a full native dump or paths.
    private static String nativeSummary(Context c) {
        File game=PreparedGame.folder(c);
        if(game==null)return "";
        StringBuilder text=new StringBuilder();
        for(String name:new String[]{"log.txt","log.prev.txt"}){
            File source=new File(game,name);
            if(!source.isFile())continue;
            ArrayDeque<String> tail=new ArrayDeque<>();
            try(RandomAccessFile file=new RandomAccessFile(source,"r")){
                text.append("\n").append(name.equals("log.txt")?"Current runtime":"Previous runtime").append("\n");
                long length=file.length();
                for(int part=0;part<2;part++){
                    long offset=part==0?0:Math.max(131072,length-131072);
                    if(offset>=length)break;
                    file.seek(offset);
                    byte[] data=new byte[(int)Math.min(131072,length-offset)];
                    file.readFully(data);
                    for(String line:new String(data,"UTF-8").split("\n")){
                        if(!line.startsWith("[dm]") || line.contains("/") && (line.contains("/data/") ||
                                line.contains("/storage/") || line.contains("/sdcard/")) || line.contains("content:"))continue;
                        if(line.contains("[vk] GPU ") || line.contains("[vk] driver ") || line.contains("[dm] pacing:") ||
                           line.contains("present tick ") || line.contains("super resolution on:") ||
                           line.contains("window frame rate ") || line.contains("DM_VK_DRIVER") || line.contains("Vulkan driver ") || line.contains("[DivaMix+] ")){
                            if(text.length()<6000)text.append(line,0,Math.min(220,line.length())).append('\n');
                        }else if(line.contains("[mem] process:") || line.contains("FATAL") || line.contains("CRASH sig=") ||
                           line.contains("[RED]") || line.contains("failed to open") || line.contains("not found") || line.contains("out of memory") || line.contains("replay up to present") || line.contains("replay per frame") || line.contains("VK_ERROR_") ||
                           line.contains("[nvn] on-screen up to frame") || line.contains("[perf] latency (last")){
                            if(tail.size()==28)tail.removeFirst();
                            tail.addLast(line.substring(0,Math.min(320,line.length())));
                        }
                    }
                }
                for(String line:tail)text.append(line).append('\n');
            }catch(IOException ignored){}
        }
        return text.toString();
    }

    static boolean previousLowMemory(Context c){
        if(Build.VERSION.SDK_INT<30)return false;
        try {
            for(ApplicationExitInfo exit:c.getSystemService(ActivityManager.class)
                    .getHistoricalProcessExitReasons(c.getPackageName(),0,8)){
                if(c.getPackageName().equals(exit.getProcessName()))
                    return exit.getReason()==ApplicationExitInfo.REASON_LOW_MEMORY;
            }
        }catch(RuntimeException ignored){}
        return false;
    }

    private static final class ExitHistory {
        static String recent(Context context) {
            StringBuilder result = new StringBuilder();
            try {
                ActivityManager manager = context.getSystemService(ActivityManager.class);
                for (ApplicationExitInfo exit : manager.getHistoricalProcessExitReasons(context.getPackageName(),0,4)) {
                    if(!context.getPackageName().equals(exit.getProcessName()))continue;
                    if (result.length() == 0) result.append("\nRecent process exits\n");
                    int reason = exit.getReason();
                    String label;
                    switch (reason) {
                        case ApplicationExitInfo.REASON_CRASH: label = "Java crash"; break;
                        case ApplicationExitInfo.REASON_CRASH_NATIVE: label = "Native crash"; break;
                        case ApplicationExitInfo.REASON_ANR: label = "App unresponsive"; break;
                        case ApplicationExitInfo.REASON_LOW_MEMORY: label = "Low memory"; break;
                        default: label = "Android exit reason " + reason;
                    }
                    result.append(Instant.ofEpochMilli(exit.getTimestamp())).append("  ").append(label)
                        .append(" (status ").append(exit.getStatus()).append(", PSS ")
                        .append(exit.getPss()/1024).append(" MiB, RSS ").append(exit.getRss()/1024).append(" MiB)\n");
                }
            } catch (RuntimeException e) { result.append("\nProcess exit history unavailable.\n"); }
            return result.toString();
        }
    }
}
