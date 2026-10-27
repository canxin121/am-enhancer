package org.research.amhifi;
import android.media.*;
import android.media.session.*;
import android.os.*;
import java.lang.ref.WeakReference;
import java.util.*;

/** Reuse the host's local media session; never create a competing notification/session or touch system_server. */
final class UsbVolumeSessions {
    private static final Handler main=new Handler(Looper.getMainLooper());
    private static final Map<MediaSession,Entry> sessions=Collections.synchronizedMap(new WeakHashMap<>());
    private static final ThreadLocal<Boolean> internal=ThreadLocal.withInitial(()->false);
    private static volatile Entry current;
    private static long order;
    private static String routeState="";
    private static void state(String value){if(!value.equals(routeState)){routeState=value;HostRuntime.log("USB_VOLUME_ROUTE",value);}}
    private static final class Entry {
        final WeakReference<MediaSession> session;
        final String tag;
        AudioAttributes local=new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
        VolumeProvider provider;volatile boolean remoteOwned,foreign;long activity;
        Entry(MediaSession s,String t){session=new WeakReference<>(s);tag=t;activity=++order;}
    }
    static int ownedCount(){int count=0;synchronized(sessions){for(Entry e:sessions.values())if(e.remoteOwned)count++;}return count;}
    static boolean internalCall(){return internal.get();}
    static void register(MediaSession s,String tag){
        if(s==null)return;
        main.post(()->{synchronized(sessions){if(!sessions.containsKey(s)){Entry e=new Entry(s,tag==null?"":tag);try{MediaController.PlaybackInfo p=s.getController().getPlaybackInfo();if(p!=null){e.foreign=p.getPlaybackType()==MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE;e.local=p.getAudioAttributes();}}catch(Throwable ignored){}sessions.put(s,e);}}synchronize();});
    }
    static void changed(MediaSession s){if(internalCall())return;main.post(()->{Entry e=sessions.get(s);if(e!=null)e.activity=++order;synchronize();});}
    static void releasing(MediaSession s){main.post(()->{Entry e=sessions.remove(s);if(e==current)current=null;synchronize();});}
    static boolean beforeLocal(MediaSession s,AudioAttributes attrs){
        if(internalCall())return false;Entry e=sessions.get(s);if(e==null)return false;e.local=attrs;e.foreign=false;
        // Retain our volume route while Apple refreshes ordinary local audio attributes.
        boolean intercept=e.remoteOwned&&UsbVolumeController.available();if(intercept)main.post(UsbVolumeSessions::synchronize);return intercept;
    }
    static void beforeRemote(MediaSession s,VolumeProvider provider){
        if(internalCall())return;Entry e=sessions.get(s);if(e==null)return;
        if(provider==e.provider)return;
        boolean wasOwned=e.remoteOwned;e.remoteOwned=false;e.foreign=true;if(current==e)current=null;
        if(wasOwned&&UsbVolumeController.available())PlaybackSafety.trip("usb_volume_route_changed",new IllegalStateException("Stop USB exclusive output before switching to a different remote audio route"),"foreign volume provider");
    }
    static void synchronize(){
        if(Looper.myLooper()!=Looper.getMainLooper()){main.post(UsbVolumeSessions::synchronize);return;}
        if(!UsbVolumeController.available()){restoreAllLocal();state("inactive; system/local routing retained");return;}
        Entry chosen=null;int best=-1;long latest=-1;
        synchronized(sessions){for(Entry e:sessions.values()){
            MediaSession session=e.session.get();if(session==null||e.foreign||e.tag.toLowerCase(Locale.ROOT).contains("cast"))continue;
            try{if(!session.isActive())continue;PlaybackState p=session.getController().getPlaybackState();int state=p==null?PlaybackState.STATE_NONE:p.getState();
                int score=state==PlaybackState.STATE_PLAYING||state==PlaybackState.STATE_BUFFERING?3:state==PlaybackState.STATE_PAUSED?2:1;
                if(e==current)score++;if(score>best||(score==best&&e.activity>latest)){best=score;latest=e.activity;chosen=e;}
            }catch(Throwable ignored){}
        }}
        if(chosen!=current){if(current!=null)restore(current);current=chosen;}
        if(current==null){state("waiting_for_active_local_media_session; foreground keys still available");return;}MediaSession session=current.session.get();if(session==null){current=null;return;}
        final Entry selected=current;
        try{
            if(selected.provider==null)selected.provider=new VolumeProvider(VolumeProvider.VOLUME_CONTROL_ABSOLUTE,UsbVolumeScale.MAX,UsbVolumeController.level()){
                public void onAdjustVolume(int direction){if(current==selected&&UsbVolumeController.available())UsbVolumeController.adjust(direction,"media_session_keys");}
                public void onSetVolumeTo(int volume){if(current==selected&&UsbVolumeController.available())UsbVolumeController.setLevel(volume,"system_volume_slider");}
            };
            if(selected.provider.getCurrentVolume()!=UsbVolumeController.level())selected.provider.setCurrentVolume(UsbVolumeController.level()); // Avoid redundant AudioInfoChanged feedback loops.
            MediaController.PlaybackInfo info=session.getController().getPlaybackInfo();if(selected.remoteOwned&&info!=null&&info.getPlaybackType()!=MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE)selected.remoteOwned=false;
            if(!selected.remoteOwned){
                internal.set(true);try{session.setPlaybackToRemote(selected.provider);selected.remoteOwned=true;}finally{internal.set(false);}
                state("media_session_bound; background/system slider enabled");
                HostRuntime.log("USB_MEDIA_VOLUME_ATTACHED","existing active local session; absolute level 0..100; no synthetic playback session");
            }
        }catch(Throwable e){selected.remoteOwned=false;HostRuntime.log("USB_MEDIA_VOLUME_FAILED",e.getClass().getSimpleName()+": "+e.getMessage());}
    }
    static void restoreAllLocal(){if(Looper.myLooper()!=Looper.getMainLooper()){main.post(UsbVolumeSessions::restoreAllLocal);return;}ArrayList<Entry> all;synchronized(sessions){all=new ArrayList<>(sessions.values());}for(Entry entry:all)if(entry.remoteOwned)restore(entry);current=null;}
    private static void restore(Entry e){
        MediaSession session=e.session.get();if(!e.remoteOwned||session==null){e.remoteOwned=false;return;}
        try{internal.set(true);session.setPlaybackToLocal(e.local==null?new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build():e.local);e.remoteOwned=false;HostRuntime.log("USB_MEDIA_VOLUME_RESTORED","original local volume routing restored; no stream-volume write");}
        catch(Throwable error){HostRuntime.log("USB_MEDIA_VOLUME_RESTORE_FAILED",error.getClass().getSimpleName());}
        finally{internal.set(false);}
    }
}
