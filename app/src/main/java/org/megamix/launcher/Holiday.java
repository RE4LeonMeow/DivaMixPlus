package org.megamix.launcher;

import android.app.*;
import android.content.res.AssetFileDescriptor;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.view.*;
import android.widget.Toast;
import java.io.IOException;

public final class Holiday extends Activity implements SurfaceHolder.Callback {
    private static final String GREETING="Happy Christmas and thank you for all support I love you";
    private MediaPlayer movie;
    private boolean ready,visible;
    private int position;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().getDecorView().setSystemUiVisibility(5894);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        SurfaceView screen=new SurfaceView(this);
        screen.getHolder().addCallback(this);
        setContentView(screen);
        if(state==null && android.os.Build.VERSION.SDK_INT>=33 &&
            checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},82);
        else if(state==null)greet();
    }
    private void greet(){
        boolean wish=getIntent().getBooleanExtra("wish",false);
        String greeting=wish?"sayori":GREETING;
        NotificationManager n=getSystemService(NotificationManager.class);
        n.createNotificationChannel(new NotificationChannel("holiday","Holiday greetings",NotificationManager.IMPORTANCE_DEFAULT));
        if(n.areNotificationsEnabled() && n.getNotificationChannel("holiday").getImportance()!=NotificationManager.IMPORTANCE_NONE){
            try{
                n.notify(wish?1313:1312,new Notification.Builder(this,"holiday").setSmallIcon(getApplicationInfo().icon)
                    .setContentTitle(wish?null:"DivaMix+").setContentText(greeting)
                    .setStyle(new Notification.BigTextStyle().bigText(greeting)).setAutoCancel(true).build());
                return;
            }catch(SecurityException ignored){}
        }
        Toast.makeText(this,greeting,Toast.LENGTH_LONG).show();
    }
    @Override public void onRequestPermissionsResult(int code,String[] p,int[] result){
        super.onRequestPermissionsResult(code,p,result);
        if(code==82)greet();
    }
    @Override public void surfaceCreated(SurfaceHolder holder){
        try(AssetFileDescriptor fd=getAssets().openFd(getIntent().getBooleanExtra("wish",false)?"mywishforfuture.mp4":"tetooo.mp4")){
            movie=new MediaPlayer();
            movie.setDisplay(holder);
            movie.setDataSource(fd.getFileDescriptor(),fd.getStartOffset(),fd.getLength());
            movie.setOnPreparedListener(player->{
                if(movie!=player)return;
                ready=true;
                player.setVideoScalingMode(MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT);
                if(position>0)player.seekTo(position);
                if(visible)player.start();
            });
            movie.setOnCompletionListener(player->finish());
            movie.setOnErrorListener((player,what,extra)->{failed();return true;});
            movie.prepareAsync();
        }catch(IOException|RuntimeException e){failed();}
    }
    private void failed(){
        Toast.makeText(this,"This device could not play the video.",Toast.LENGTH_SHORT).show();finish();
    }
    @Override public void surfaceChanged(SurfaceHolder h,int f,int w,int height){}
    @Override public void surfaceDestroyed(SurfaceHolder h){
        if(movie!=null){if(ready)position=movie.getCurrentPosition();movie.release();movie=null;ready=false;}
    }
    @Override protected void onPause(){visible=false;if(ready && movie.isPlaying())movie.pause();super.onPause();}
    @Override protected void onResume(){super.onResume();visible=true;if(ready)movie.start();}
}
