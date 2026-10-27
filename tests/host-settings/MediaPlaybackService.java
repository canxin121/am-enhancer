package com.apple.android.music.player;
import android.app.Service;import android.content.Intent;import android.os.IBinder;
/** Synthetic service. No Apple code. Drives the real module FGS helper through public platform service APIs. */
public final class MediaPlaybackService extends Service {
 public static MediaPlaybackService instance;
 public void onCreate(){super.onCreate();instance=this;}
 public int onStartCommand(Intent intent,int flags,int id){return START_NOT_STICKY;}
 public IBinder onBind(Intent i){return null;}
 public void onDestroy(){instance=null;super.onDestroy();}
}
