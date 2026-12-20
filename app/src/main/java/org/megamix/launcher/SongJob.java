package org.megamix.launcher;

import android.content.Context;
import android.os.*;
import java.io.*;
import java.lang.ref.WeakReference;

/** One conversion batch per process. Only the worker touches the codec.
 * The main thread owns the UI, service and job lifecycle. */
final class SongJob {
    static SongJob current;
    private static WeakReference<Library> screen=new WeakReference<>(null);
    final Handler main=new Handler(Looper.getMainLooper());
    final Context app;
    final File game;
    volatile boolean cancelled;
    boolean done, background;
    String error;
    int percent=-1, index, total;
    private Thread worker;
    SongJob(Context c,File f){app=c.getApplicationContext();game=f;}
    static void attach(Library l){
        screen=new WeakReference<>(l);
        if(current!=null)l.showJob(current);
    }
    static void detach(Library l){if(screen.get()==l)screen.clear();}
    static void start(Library l,File game){
        if(current!=null){attach(l);return;}
        current=new SongJob(l,game);
        SongJob job=current;
        attach(l);
        job.worker=new Thread(job::run,"custom-song-preparation");
        job.worker.start();
    }
    static void checkCancelled() throws InterruptedIOException {
        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Conversion cancelled.");
    }
    void cancel(){
        if(done || cancelled)return;
        cancelled=true;
        worker.interrupt();
        publish();
    }
    String status(){
        if(cancelled)return "Cancelling conversion…";
        if(index==0)return "Preparing songs and video…";
        return "Video "+index+" of "+total+(percent>=0?" · "+percent+"%":"");
    }
    void publish(){
        if(current!=this)return;
        if(done)SongService.finish(this,screen.get()==null);
        else SongService.progress(this);
        Library l=screen.get();
        if(l!=null)l.showJob(this);
    }
    private void run(){
        String failure=null;
        try{
            PlaytestLog.event(app,"Preparing installed songs");
            PluginSettings.prepareSongs(app,game,(number,count,value)->{
                main.post(()->{
                    if(done || cancelled)return;
                    index=number;total=count;percent=value;
                    publish();
                });
            });
        }catch(IOException|RuntimeException e){
            if(!cancelled){
                PlaytestLog.event(app,"Song preparation failed: "+e.getClass().getSimpleName());
                String text=e.getMessage();
                failure=text!=null && !text.contains("/")?text:"Check free space and the selected mods.";
            }
        }
        String result=failure;
        main.post(()->{
            done=true;error=result;
            publish();
        });
    }
}
