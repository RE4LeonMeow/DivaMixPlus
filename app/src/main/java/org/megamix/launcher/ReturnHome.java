package org.megamix.launcher;

import android.app.Activity;
import android.content.Intent;
import android.os.*;

// NativeActivity ends the runtime process on destroy. This private activity
// lives in :return so it can relaunch Library once the old process has exited.
public final class ReturnHome extends Activity {
    private IBinder runtime;
    private final IBinder.DeathRecipient ended=()->runOnUiThread(this::launch);
    private boolean launched;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        runtime=getIntent().getExtras().getBinder("runtime");
        if(runtime!=null)try {runtime.linkToDeath(ended,0);}
        catch(RemoteException gone){runtime=null;}
    }
    @Override protected void onResume(){
        super.onResume();
        if(runtime==null || !runtime.isBinderAlive())launch();
    }
    private void launch(){
        if(launched || isFinishing() || isDestroyed())return;
        launched=true;
        startActivity(new Intent(this,Library.class).putExtra("returning",true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
        finish();
    }
    @Override protected void onDestroy(){
        if(runtime!=null && runtime.isBinderAlive())runtime.unlinkToDeath(ended,0);
        super.onDestroy();
    }
}
