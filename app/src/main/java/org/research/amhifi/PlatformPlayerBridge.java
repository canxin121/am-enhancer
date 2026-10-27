package org.research.amhifi;
import android.content.Context;
import android.media.*;
import android.os.*;
import java.lang.reflect.*;
import java.util.*;

/** Registers the real framework-external USB player. Never creates AudioTrack/audio output or changes freezer policy. */
final class PlatformPlayerBridge implements AutoCloseable {
    interface Commands {void request(String method,Object[] args);}
    static final int IDLE=1,STARTED=2,PAUSED=3,STOPPED=4;
    private final Object audioService;private final Method event,release;private final boolean arrayDeviceIds;
    private final CallbackBinder callback;private final IBinder serviceBinder;private final IBinder.DeathRecipient death;
    private final int piid,externalType;private volatile boolean closed,serviceAlive=true;private int state=IDLE;
    private PlatformPlayerBridge(Context context,Commands commands)throws Exception{
        Class<?> sm=Class.forName("android.os.ServiceManager");Method get=AudioPlatformAccess.method(sm,"getService",String.class);get.setAccessible(true);serviceBinder=(IBinder)get.invoke(null,Context.AUDIO_SERVICE);if(serviceBinder==null)throw new IllegalStateException("Android AudioService unavailable");
        Class<?> api=Class.forName("android.media.IAudioService"),stub=Class.forName("android.media.IAudioService$Stub");Method as=AudioPlatformAccess.method(stub,"asInterface",IBinder.class);as.setAccessible(true);audioService=as.invoke(null,serviceBinder);
        Class<?> card=Class.forName("android.media.PlayerBase$PlayerIdCard"),player=Class.forName("android.media.IPlayer");
        externalType=15; // AOSP PLAYER_TYPE_EXTERNAL_PROXY since API26; never substitute an AudioTrack player type.
        callback=new CallbackBinder(player,commands);
        AudioAttributes attributes=new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_NONE).build();
        Object identity=null;
        for(Constructor<?> c:AudioPlatformAccess.constructors(card)){
            Class<?>[] p=c.getParameterTypes();
            if(Arrays.equals(p,new Class<?>[]{int.class,AudioAttributes.class,player,int.class})){c.setAccessible(true);identity=c.newInstance(externalType,attributes,callback.player,AudioManager.AUDIO_SESSION_ID_GENERATE);break;}
            if(Arrays.equals(p,new Class<?>[]{int.class,AudioAttributes.class,player})){c.setAccessible(true);identity=c.newInstance(externalType,attributes,callback.player);break;}
        }
        if(identity==null)throw new IllegalStateException("Unsupported PlayerIdCard ABI");
        Method events=null;boolean array=false;
        for(Method m:AudioPlatformAccess.methods(api))if(m.getName().equals("playerEvent")){
            Class<?>[] p=m.getParameterTypes();if(Arrays.equals(p,new Class<?>[]{int.class,int.class,int[].class})){events=m;array=true;break;}
            if(Arrays.equals(p,new Class<?>[]{int.class,int.class,int.class})){events=m;array=false;}
        }
        if(events==null)throw new IllegalStateException("Unsupported playerEvent ABI");event=events;event.setAccessible(true);arrayDeviceIds=array;release=AudioPlatformAccess.method(api,"releasePlayer",int.class);release.setAccessible(true);
        Method register=AudioPlatformAccess.method(api,"trackPlayer",card);register.setAccessible(true);piid=(Integer)invoke(register,audioService,identity);if(piid<0)throw new IllegalStateException("AudioService did not allocate a player id");
        death=()->{serviceAlive=false;callback.active=false;};
        try{serviceBinder.linkToDeath(death,0);}catch(RemoteException e){close();throw e;}
    }
    static PlatformPlayerBridge open(Context c,Commands commands)throws Exception{return new PlatformPlayerBridge(c,commands);}
    int id(){return piid;}int type(){return externalType;}boolean healthy(){return !closed&&serviceAlive&&serviceBinder.isBinderAlive();}
    synchronized void state(int next)throws Exception{
        if(closed||!serviceAlive)return;if(next!=IDLE&&next!=STARTED&&next!=PAUSED&&next!=STOPPED)throw new IllegalArgumentException("Invalid external-player state");if(state==next)return;
        Object devices=arrayDeviceIds?new int[0]:0;invoke(event,audioService,piid,next,devices);state=next;
    }
    int state(){return state;}
    public synchronized void close(){if(closed)return;closed=true;callback.active=false;try{invoke(release,audioService,piid);}catch(Exception ignored){}try{serviceBinder.unlinkToDeath(death,0);}catch(Exception ignored){}}
    private static Object invoke(Method m,Object target,Object... args)throws Exception{try{return m.invoke(target,args);}catch(InvocationTargetException e){Throwable t=e.getCause();if(t instanceof Exception)throw (Exception)t;throw new IllegalStateException(t);}}
    /** A system-owned IPlayer callback: exact runtime AIDL names, no hard-coded transaction numbers. */
    private static final class CallbackBinder extends Binder {
        final Object player;final String descriptor="android.media.IPlayer";final Map<Integer,Method> methods=new HashMap<>();final Commands commands;volatile boolean active=true;
        CallbackBinder(Class<?> iface,Commands target)throws Exception{
            commands=target;Class<?> stub=Class.forName("android.media.IPlayer$Stub");
            for(Method m:AudioPlatformAccess.methods(iface)){
                if(m.getReturnType()!=void.class)continue;
                if(!Arrays.asList("start","pause","stop","setVolume","setPan","setStartDelayMs","applyVolumeShaper").contains(m.getName()))throw new IllegalStateException("Unknown platform player callback "+m.getName());
                Field f=AudioPlatformAccess.field(stub,"TRANSACTION_"+m.getName());f.setAccessible(true);methods.put(f.getInt(null),m);
            }
            if(methods.size()<6)throw new IllegalStateException("Incomplete IPlayer ABI");
            player=Proxy.newProxyInstance(iface.getClassLoader(),new Class<?>[]{iface},(p,m,a)->{
                if(m.getName().equals("asBinder"))return this;
                if(m.getDeclaringClass()==Object.class){if(m.getName().equals("hashCode"))return System.identityHashCode(p);if(m.getName().equals("equals"))return p==a[0];return "Real external USB audio player";}
                dispatch(m.getName(),a==null?new Object[0]:a);return null;
            });attachInterface((IInterface)player,descriptor);
        }
        private void dispatch(String method,Object[] args){int uid=Binder.getCallingUid();if(!active)return;if(uid!=android.os.Process.SYSTEM_UID&&uid!=android.os.Process.myUid())throw new SecurityException("Audio control requires AudioService UID");commands.request(method,args);}
        protected boolean onTransact(int code,Parcel data,Parcel reply,int flags)throws RemoteException{
            if(code==INTERFACE_TRANSACTION){if(reply!=null)reply.writeString(descriptor);return true;}
            Method method=methods.get(code);if(method==null)return super.onTransact(code,data,reply,flags);data.enforceInterface(descriptor);
            int uid=Binder.getCallingUid();if(uid!=android.os.Process.SYSTEM_UID&&uid!=android.os.Process.myUid())throw new SecurityException("Audio control caller not permitted");
            Class<?>[] types=method.getParameterTypes();Object[] args=new Object[types.length];
            try{for(int i=0;i<types.length;i++){Class<?> t=types[i];if(t==float.class)args[i]=data.readFloat();else if(t==int.class)args[i]=data.readInt();else if(t==boolean.class)args[i]=data.readInt()!=0;else if(t==String.class)args[i]=data.readString();else if(Parcelable.class.isAssignableFrom(t)){Field c=AudioPlatformAccess.field(t,"CREATOR");c.setAccessible(true);args[i]=data.readTypedObject((Parcelable.Creator<?>)c.get(null));}else throw new IllegalArgumentException("Unsupported platform callback parameter");}if(data.dataAvail()!=0)throw new IllegalArgumentException("Unexpected player callback payload");dispatch(method.getName(),args);if(reply!=null)reply.writeNoException();return true;}
            catch(ReflectiveOperationException e){throw new IllegalArgumentException("Cannot decode framework player command",e);}
        }
    }
}
