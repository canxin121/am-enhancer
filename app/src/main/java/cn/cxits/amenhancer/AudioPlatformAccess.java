package cn.cxits.amenhancer;
import java.lang.reflect.*;import java.util.*;import org.lsposed.hiddenapibypass.HiddenApiBypass;
/** Access only the member requested by this external-player adapter. No global hidden-API exemption is installed. */
final class AudioPlatformAccess {
 private AudioPlatformAccess(){}
 private static void allowed(Class<?> type){String n=type.getName();if(!(n.startsWith("android.media.IAudioService")||n.startsWith("android.media.IPlayer")||n.equals("android.media.PlayerBase$PlayerIdCard")||n.equals("android.media.AudioPlaybackConfiguration")||n.equals("android.media.PlayerProxy")||n.startsWith("android.media.VolumeShaper")||n.equals("android.os.ServiceManager")))throw new SecurityException("Not an audio-adapter API: "+n);}
 static Method method(Class<?> type,String name,Class<?>... args)throws NoSuchMethodException{allowed(type);try{Method m=type.getDeclaredMethod(name,args);m.setAccessible(true);return m;}catch(NoSuchMethodException denied){Method m=HiddenApiBypass.getDeclaredMethod(type,name,args);m.setAccessible(true);return m;}}
 static List<Method> methods(Class<?> type){allowed(type);ArrayList<Method> out=new ArrayList<>();for(Executable e:HiddenApiBypass.getDeclaredMethods(type))if(e instanceof Method){e.setAccessible(true);out.add((Method)e);}return out;}
 static List<Constructor<?>> constructors(Class<?> type){allowed(type);ArrayList<Constructor<?>> out=new ArrayList<>();for(Executable e:HiddenApiBypass.getDeclaredMethods(type))if(e instanceof Constructor<?>){e.setAccessible(true);out.add((Constructor<?>)e);}return out;}
 static Field field(Class<?> type,String name)throws NoSuchFieldException{allowed(type);try{Field f=type.getDeclaredField(name);f.setAccessible(true);return f;}catch(NoSuchFieldException denied){for(Field f:HiddenApiBypass.getStaticFields(type))if(f.getName().equals(name)){f.setAccessible(true);return f;}for(Field f:HiddenApiBypass.getInstanceFields(type))if(f.getName().equals(name)){f.setAccessible(true);return f;}throw denied;}}
}
