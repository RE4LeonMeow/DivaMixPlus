package org.megamix.launcher;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.os.*;

/** A notification and foreground lifetime for an explicitly requested batch.
 * Conversion runs in SongJob, independent of the launcher Activity. */
public final class SongService extends Service {
    private static final String CHANNEL="song-conversion", CANCEL="cancel";
    private static final int RUNNING=51,FINISHED=52;
    private static SongService active;
    private SongJob batch;
    private long last;
    private NotificationManager notifications;

    static boolean allowed(Context c){
        NotificationManager nm=c.getSystemService(NotificationManager.class);
        NotificationChannel channel=new NotificationChannel(CHANNEL,"Song conversion",NotificationManager.IMPORTANCE_LOW);
        nm.createNotificationChannel(channel);
        return nm.areNotificationsEnabled() && nm.getNotificationChannel(CHANNEL).getImportance()!=NotificationManager.IMPORTANCE_NONE;
    }
    static void enable(Library l){
        SongJob job=SongJob.current;
        if(job==null || job.done || job.cancelled || job.background)return;
        try{
            if(!allowed(l)){l.noNotifications();return;}
            l.startForegroundService(new Intent(l,SongService.class));
        }catch(RuntimeException e){l.noNotifications();}
    }
    @Override public IBinder onBind(Intent intent){return null;}
    private Notification build(String text,boolean running){
        Intent open=new Intent(this,Library.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        Notification.Builder b=new Notification.Builder(this,CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("DivaMix+ · Song conversion")
            .setContentText(text).setOnlyAlertOnce(true).setOngoing(running)
            .setAutoCancel(!running).setShowWhen(false)
            .setContentIntent(PendingIntent.getActivity(this,0,open,PendingIntent.FLAG_IMMUTABLE));
        if(running){
            PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,SongService.class)
                .setAction(CANCEL),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_CANCEL_CURRENT);
            b.setProgress(100,Math.max(0,batch.percent),batch.percent<0)
                .addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel,"Cancel",stop).build());
        }
        return b.build();
    }
    @Override public int onStartCommand(Intent intent,int flags,int id){
        if(intent!=null && CANCEL.equals(intent.getAction())){
            if(batch!=null)batch.cancel();else stopSelf();
            return START_NOT_STICKY;
        }
        batch=SongJob.current;
        if(batch==null||batch.done||batch.cancelled){stopSelf();return START_NOT_STICKY;}
        notifications=getSystemService(NotificationManager.class);
        try{
            notifications.cancel(FINISHED);
            startForeground(RUNNING,build(batch.status(),true),Build.VERSION.SDK_INT>=35?
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING:ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            active=this;
            batch.background=true;
            batch.publish();
        }catch(RuntimeException e){
            PlaytestLog.event(this,"Background conversion unavailable: "+e.getClass().getSimpleName());
            stopSelf();
        }
        return START_NOT_STICKY;
    }
    static void progress(SongJob job){
        SongService s=active;
        if(s==null||s.batch!=job)return;
        long now=SystemClock.elapsedRealtime();
        if(now-s.last<750 && !job.cancelled && job.percent!=100)return;
        s.last=now;
        s.notifications.notify(RUNNING,s.build(job.status(),true));
    }
    static void finish(SongJob job,boolean away){
        SongService s=active;
        if(s==null||s.batch!=job)return;
        s.stopForeground(STOP_FOREGROUND_REMOVE);
        if(away){
            String text=job.cancelled?"Cancelled. Finished videos kept.":job.error==null?
                "Ready. Tap to return to DivaMix+.":"Conversion stopped. Tap for details.";
            s.notifications.notify(FINISHED,s.build(text,false));
        }
        active=null;s.stopSelf();
    }
    @Override public void onTimeout(int startId,int type){
        if(batch!=null)batch.cancel();
        stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();
    }
    @Override public void onDestroy(){
        if(active==this)active=null;
        if(batch!=null&&!batch.done){batch.background=false;batch.publish();}
        super.onDestroy();
    }
}
