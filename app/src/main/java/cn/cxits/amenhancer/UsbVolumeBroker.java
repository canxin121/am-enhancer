package cn.cxits.amenhancer;
import android.content.*;
import android.os.*;
import java.util.*;

/** Authoritative volume state in the permission broker; IPC admission is still checked by ConfigProvider. */
final class UsbVolumeBroker {
    static final String DESCRIPTOR="cn.cxits.amenhancer.UsbVolumeObserver";
    static final int TRANSACTION=IBinder.FIRST_CALL_TRANSACTION;
    private final Context context;private final DiagnosticLog logs;
    private final long serverEpoch=SystemClock.elapsedRealtimeNanos();
    private final LinkedHashMap<IBinder,IBinder.DeathRecipient> observers=new LinkedHashMap<>();
    private boolean ready;private long sequence,connection;
    private String origin="initial";
    UsbVolumeBroker(Context c,DiagnosticLog l){context=c;logs=l;}
    static void armPreferences(SharedPreferences.Editor editor,SharedPreferences prefs,String identity){
        int saved=prefs.getInt("usb_volume_device_"+identity,UsbVolumeScale.DEFAULT);
        int initial=UsbVolumeScale.freshConnection(saved);
        editor.putInt("usbVolumeLevel",initial).putInt("usbVolumeLastAudible",initial>0?initial:UsbVolumeScale.DEFAULT);
    }
    synchronized Bundle snapshot(){
        SharedPreferences p=ConfigProvider.prefs(context);Bundle b=new Bundle();int level=UsbVolumeScale.clamp(p.getInt("usbVolumeLevel",UsbVolumeScale.DEFAULT));
        b.putBoolean("ready",ready);b.putInt("level",level);b.putFloat("gain",UsbVolumeScale.gain(level));b.putLong("sequence",sequence);b.putLong("connection",connection);b.putLong("serverEpoch",serverEpoch);b.putString("origin",origin);return b;
    }
    synchronized Bundle subscribe(IBinder client){
        if(client==null)throw new IllegalArgumentException("Missing observer");
        if(!observers.containsKey(client)){
            if(observers.size()>=8)throw new IllegalStateException("Too many volume observers");
            IBinder.DeathRecipient death=()->{synchronized(UsbVolumeBroker.this){observers.remove(client);}};
            try{client.linkToDeath(death,0);observers.put(client,death);}catch(RemoteException e){throw new IllegalStateException("Observer process exited",e);}
        }
        return snapshot();
    }
    synchronized void unsubscribe(IBinder client){IBinder.DeathRecipient d=observers.remove(client);if(d!=null)try{client.unlinkToDeath(d,0);}catch(Exception ignored){}}
    synchronized void opened(){connection++;ready=false;publish("lease_open");}
    synchronized Bundle ready(){ready=true;publish("lease_ready");return snapshot();}
    synchronized void disconnected(){if(ready){ready=false;publish("lease_closed");}}
    synchronized Bundle command(Bundle command){
        if(!ready)throw new IllegalStateException("USB output is not ready for volume keys");
        if(command==null)throw new IllegalArgumentException("Missing volume command");
        if(command.getLong("serverEpoch",-1)!=serverEpoch||command.getLong("connection",-1)!=connection)throw new IllegalStateException("Stale USB volume connection");
        SharedPreferences prefs=ConfigProvider.prefs(context);int previous=UsbVolumeScale.clamp(prefs.getInt("usbVolumeLevel",UsbVolumeScale.DEFAULT));
        String action=command.getString("action","");int next;
        if("set".equals(action))next=UsbVolumeScale.clamp(command.getInt("level",previous));
        else if("adjust".equals(action))next=UsbVolumeScale.adjust(previous,command.getInt("direction",0),prefs.getInt("usbVolumeLastAudible",UsbVolumeScale.DEFAULT));
        else throw new IllegalArgumentException("Unknown volume action");
        SharedPreferences.Editor edit=prefs.edit().putInt("usbVolumeLevel",next);
        if(next>0)edit.putInt("usbVolumeLastAudible",next);else if(previous>0)edit.putInt("usbVolumeLastAudible",previous);
        String identity=prefs.getString("identity","");if(!identity.isEmpty())edit.putInt("usb_volume_device_"+identity,next);
        edit.apply();String source=LogPrivacy.event(command.getString("origin","control"));publish(source);
        logs.record("USB_USER_VOLUME","level="+next+" gain="+UsbVolumeScale.gain(next)+" origin="+source+" software_attenuation=true","I","host",Binder.getCallingUid(),Binder.getCallingPid());
        return snapshot();
    }
    private void publish(String source){sequence++;origin=source;Bundle state=snapshot();
        for(IBinder observer:new ArrayList<>(observers.keySet())){
            Parcel data=Parcel.obtain();try{data.writeInterfaceToken(DESCRIPTOR);data.writeBundle(state);observer.transact(TRANSACTION,data,null,IBinder.FLAG_ONEWAY);}catch(Exception dead){unsubscribe(observer);}finally{data.recycle();}
        }
    }
}
