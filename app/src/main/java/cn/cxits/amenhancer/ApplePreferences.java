package cn.cxits.amenhancer;
import android.content.Context;
import android.util.AttributeSet;
import java.lang.reflect.*;
import java.util.*;

/** Uses the host's real preference classes/layout/theme, never bundles replacement AndroidX classes. */
final class ApplePreferences {
    final Class<?> preference,group,screen,category,listener,manager;
    final Method title,summary,add,find,remove,enabled;
    final Field context,key,order,click;
    ApplePreferences(ClassLoader loader)throws Exception{
        preference=Class.forName("androidx.preference.Preference",false,loader);group=Class.forName("androidx.preference.PreferenceGroup",false,loader);screen=Class.forName("androidx.preference.PreferenceScreen",false,loader);category=Class.forName("androidx.preference.PreferenceCategory",false,loader);listener=Class.forName("androidx.preference.Preference$d",false,loader);
        // These signatures are checked against the actual 6.5.3 DEX. A mismatch fails closed for settings only.
        title=preference.getMethod("K",CharSequence.class);summary=preference.getMethod("J",CharSequence.class);enabled=preference.getMethod("G",boolean.class);
        add=group.getMethod("P",preference);find=group.getMethod("Q",CharSequence.class);remove=group.getMethod("S",preference);
        context=preference.getDeclaredField("a");key=preference.getDeclaredField("x");order=preference.getDeclaredField("g");click=preference.getDeclaredField("f");manager=preference.getDeclaredField("b").getType();
        for(Field f:new Field[]{context,key,order,click})f.setAccessible(true);
        if(context.getType()!=Context.class||key.getType()!=String.class||order.getType()!=int.class||click.getType()!=listener||!listener.isInterface())throw new IllegalStateException("Preference contract mismatch");
        Method[] callbacks=listener.getDeclaredMethods();if(callbacks.length!=1||callbacks[0].getReturnType()!=boolean.class||!Arrays.equals(callbacks[0].getParameterTypes(),new Class<?>[]{preference}))throw new IllegalStateException("Preference click ABI mismatch");
    }
    Object root(Object fragment)throws Exception{
        try{Method getter=fragment.getClass().getMethod("getPreferenceScreen");Object s=getter.invoke(fragment);if(screen.isInstance(s))return s;}catch(NoSuchMethodException ignored){}
        for(Class<?> type=fragment.getClass();type!=null;type=type.getSuperclass())for(Field field:type.getDeclaredFields()){
            if(Modifier.isStatic(field.getModifiers()))continue;
            if(screen.isAssignableFrom(field.getType())){field.setAccessible(true);Object value=field.get(fragment);if(value!=null)return value;}
            if(manager.isAssignableFrom(field.getType())){field.setAccessible(true);Object value=field.get(fragment);if(value==null)continue;for(Field nested:manager.getDeclaredFields())if(screen.isAssignableFrom(nested.getType())){nested.setAccessible(true);Object value2=nested.get(value);if(value2!=null)return value2;}}
        }
        return null;
    }
    Context context(Object p)throws Exception{return (Context)context.get(p);}
    Object category(Context c,String id,String label,int position)throws Exception{Object p=category.getConstructor(Context.class,AttributeSet.class).newInstance(c,null);key.set(p,id);order.setInt(p,position);title.invoke(p,label);return p;}
    Object item(Context c,String id,String label,int position,Runnable action)throws Exception{
        Object p=preference.getConstructor(Context.class).newInstance(c);key.set(p,id);order.setInt(p,position);title.invoke(p,label);
        Object handler=Proxy.newProxyInstance(listener.getClassLoader(),new Class<?>[]{listener},(proxy,method,args)->{
            if(method.getDeclaringClass()==Object.class){if(method.getName().equals("hashCode"))return System.identityHashCode(proxy);if(method.getName().equals("equals"))return proxy==args[0];return "AMEnhancer native settings callback";}
            action.run();return true;
        });click.set(p,handler);return p;
    }
    Object switchItem(Context c,Object root,String id,String label,int position,java.util.function.Consumer<Boolean> change)throws Exception{
        Class<?> switchType=Class.forName("androidx.preference.SwitchPreferenceCompat",false,preference.getClassLoader());Object template=null;
        int templateKey=c.getResources().getIdentifier("KEY_SOUND_CHECK","string",HostApp.PACKAGE);
        if(templateKey!=0){template=find.invoke(root,c.getString(templateKey));if(template!=null&&Class.forName("androidx.preference.TwoStatePreference",false,preference.getClassLoader()).isInstance(template))switchType=template.getClass();}
        Object p=switchType.getConstructor(Context.class,AttributeSet.class).newInstance(c,null);key.set(p,id);order.setInt(p,position);title.invoke(p,label);
        Field persistent=preference.getDeclaredField("O");persistent.setAccessible(true);persistent.setBoolean(p,false); // State belongs to module broker, never host preference storage.
        if(template!=null){for(String name:new String[]{"b0","c0"}){Field f=preference.getDeclaredField(name);f.setAccessible(true);f.setInt(p,f.getInt(template));}}
        Field changeField=preference.getDeclaredField("e");changeField.setAccessible(true);Class<?> contract=changeField.getType();
        Object callback=Proxy.newProxyInstance(contract.getClassLoader(),new Class<?>[]{contract},(proxy,method,args)->{
            if(method.getDeclaringClass()==Object.class){if(method.getName().equals("hashCode"))return System.identityHashCode(proxy);if(method.getName().equals("equals"))return proxy==args[0];return "AMEnhancer confirmed USB switch";}
            if(args==null||args.length!=2||!(args[1] instanceof Boolean))return false;change.accept((Boolean)args[1]);return false; // No optimistic/persisted success before USB permission/stop completes.
        });changeField.set(p,callback);return p;
    }
    void checked(Object p,boolean enabled)throws Exception{Class.forName("androidx.preference.TwoStatePreference",false,preference.getClassLoader()).getMethod("P",boolean.class).invoke(p,enabled);}
    void enabled(Object p,boolean value){try{enabled.invoke(p,value);}catch(Exception ignored){}}
    int insertionOrder(Object root,Context c){
        try{int id=c.getResources().getIdentifier("KEY_CATEGORY_AUDIO","string",HostApp.PACKAGE);if(id!=0){Object audio=find.invoke(root,c.getString(id));if(audio!=null)return order.getInt(audio)+1;}}catch(Exception ignored){}
        return Integer.MAX_VALUE-100;
    }
    void summary(Object row,String text){try{summary.invoke(row,text);}catch(Exception e){HostRuntime.log("SETTINGS_SUMMARY_FAILED",e.getClass().getSimpleName());}}
}
