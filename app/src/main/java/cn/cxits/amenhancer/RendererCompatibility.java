package cn.cxits.amenhancer;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** Bounded structural checks; never guess an obfuscated field by order or index. */
final class RendererCompatibility {
    private RendererCompatibility(){}

    static Field namedField(Class<?> type,String name){
        for(Class<?> c=type;c!=null;c=c.getSuperclass()){
            try{return c.getDeclaredField(name);}catch(NoSuchFieldException ignored){}
        }
        return null;
    }
    static Field requiredField(Class<?> type,String name)throws ReflectiveOperationException{
        Field f=namedField(type,name);
        if(f==null||Modifier.isStatic(f.getModifiers()))throw new NoSuchFieldException(type.getName()+"."+name);
        f.setAccessible(true);return f;
    }
    static Field sinkField(Class<?> renderer,Class<?> audioSink)throws ReflectiveOperationException{
        if(!audioSink.isInterface())throw new IllegalArgumentException("AudioSink is not an interface");
        Field exact=namedField(renderer,"audioSink");
        if(exact!=null){
            if(Modifier.isStatic(exact.getModifiers())||exact.getType()!=audioSink)
                throw new IllegalStateException("Named audioSink is not the expected host interface");
            exact.setAccessible(true);return exact;
        }
        // For renamed fields, require precisely ONE field typed as the same verified interface.
        Field only=null;
        for(Class<?> c=renderer;c!=null;c=c.getSuperclass())for(Field f:c.getDeclaredFields()){
            if(Modifier.isStatic(f.getModifiers())||f.getType()!=audioSink)continue;
            if(only!=null)throw new IllegalStateException("Ambiguous AudioSink fields; no injection");
            only=f;
        }
        if(only==null)throw new NoSuchFieldException("No uniquely typed AudioSink on "+renderer.getName());
        only.setAccessible(true);return only;
    }
    static void validateGuardFields(Class<?> renderer)throws ReflectiveOperationException{
        Field gain=requiredField(renderer,"isSoundCheckEnabled");
        if(gain.getType()!=boolean.class)throw new IllegalStateException("Sound Check field type changed");
        Field format=requiredField(renderer,"inputFormat");
        if(format.getType().isPrimitive())throw new IllegalStateException("Input format type changed");
        Field vocal=requiredField(renderer,"vocalAttenuationStateProvider");
        if(vocal.getType().isPrimitive())throw new IllegalStateException("Vocal guard type changed");
        // Actual sample MIME / vocal state is still checked at configure & PCM time by AppleSinkAdapter.
    }
    static Method vocalMode(Class<?> provider,ClassLoader loader)throws ReflectiveOperationException{
        try{return provider.getMethod("getMode");}
        catch(NoSuchMethodException ignored){
            try{return Class.forName("com.apple.android.music.playback.player.VocalAttenuationStateProvider",false,loader).getMethod("getMode");}
            catch(ClassNotFoundException e){throw new NoSuchMethodException("No verified getMode provider");}
        }
    }
}
