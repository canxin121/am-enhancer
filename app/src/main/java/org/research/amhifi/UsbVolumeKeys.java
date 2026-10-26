package org.research.amhifi;
import android.app.Activity;
import android.content.Context;
import android.media.AudioManager;
import android.view.KeyEvent;
import java.util.HashSet;

/** Consume both halves so Apple's onKeyUp does not also apply the obsolete system-stream value. */
final class UsbVolumeKeys {
    private static final HashSet<Integer> held=new HashSet<>();
    private static long lastRepeat;
    private UsbVolumeKeys(){}
    static boolean handle(Activity activity,KeyEvent event){
        if(event==null)return false;int code=event.getKeyCode();
        if(code!=KeyEvent.KEYCODE_VOLUME_UP&&code!=KeyEvent.KEYCODE_VOLUME_DOWN&&code!=KeyEvent.KEYCODE_VOLUME_MUTE)return false;
        if(event.getAction()==KeyEvent.ACTION_UP&&held.remove(code))return true;
        if(!UsbVolumeController.available()||PlaybackSafety.blocked())return false;
        try{AudioManager am=(AudioManager)activity.getSystemService(Context.AUDIO_SERVICE);if(am!=null&&am.getMode()!=AudioManager.MODE_NORMAL)return false;}catch(Throwable ignored){}
        if(event.getAction()==KeyEvent.ACTION_DOWN){
            held.add(code);UsbVolumeHud.foreground(activity);UsbVolumeController.show();
            if(event.getRepeatCount()>0){if(code==KeyEvent.KEYCODE_VOLUME_MUTE)return true;if(event.getEventTime()-lastRepeat<65)return true;}
            lastRepeat=event.getEventTime();int direction=code==KeyEvent.KEYCODE_VOLUME_UP?AudioManager.ADJUST_RAISE:code==KeyEvent.KEYCODE_VOLUME_DOWN?AudioManager.ADJUST_LOWER:AudioManager.ADJUST_TOGGLE_MUTE;
            UsbVolumeController.adjust(direction,"apple_activity_keys");return true;
        }
        return event.getAction()==KeyEvent.ACTION_UP;
    }
    static void clear(){held.clear();lastRepeat=0;}
}
