package cn.cxits.amenhancer;
import android.content.Context;
import android.util.AttributeSet;
import java.lang.reflect.*;
import java.util.*;

/** Use installed Apple Music's preference toolkit. A missing/ambiguous contract only skips our rows. */
final class ApplePreferences {
    final Class<?> preference,group,screen,category,listener,manager;
    final boolean legacyAbi,legacyFieldLayout;
    final Method title,summary,add,find,remove,enabled;
    final Field context,key,order,click,persistent;
    final Method contextGetter,keySetter,orderSetter,orderGetter,persistentSetter,checkedSetter;
    private static Method method(Class<?> owner,Class<?>[] args,String... names)throws NoSuchMethodException{
        for(String name:names)try{return owner.getMethod(name,args);}catch(NoSuchMethodException ignored){}
        throw new NoSuchMethodException(owner.getName()+" "+Arrays.toString(names));
    }
    private static Method optionalMethod(Class<?> owner,Class<?>[] args,String... names){
        try{return method(owner,args,names);}catch(NoSuchMethodException ignored){return null;}
    }
    private static Field optionalNamed(Class<?> owner,String name,Class<?> type)throws Exception{
        Field f=RendererCompatibility.namedField(owner,name);
        if(f==null)return null;
        // Minifiers may reuse a short field name for another member in new releases.
        // Ignore a mismatched alias and use the public API or a uniquely typed field.
        if(f.getType()!=type||Modifier.isStatic(f.getModifiers()))return null;
        f.setAccessible(true);return f;
    }
    private static Field uniqueField(Class<?> owner,Class<?> type)throws Exception{
        Field found=null;
        for(Class<?> c=owner;c!=null;c=c.getSuperclass())for(Field f:c.getDeclaredFields()){
            if(Modifier.isStatic(f.getModifiers())||f.getType()!=type)continue;
            if(found!=null)throw new IllegalStateException("Ambiguous Preference field of "+type.getName());
            found=f;
        }
        if(found==null)throw new NoSuchFieldException("No Preference field of "+type.getName());
        found.setAccessible(true);return found;
    }
    private static Class<?> load(ClassLoader loader,String... names)throws ClassNotFoundException{
        for(String name:names)try{return Class.forName(name,false,loader);}catch(ClassNotFoundException ignored){}
        throw new ClassNotFoundException(Arrays.toString(names));
    }
    ApplePreferences(ClassLoader loader)throws Exception{
        preference=Class.forName("androidx.preference.Preference",false,loader);
        group=Class.forName("androidx.preference.PreferenceGroup",false,loader);
        screen=Class.forName("androidx.preference.PreferenceScreen",false,loader);
        category=Class.forName("androidx.preference.PreferenceCategory",false,loader);
        listener=load(loader,"androidx.preference.Preference$d","androidx.preference.Preference$OnPreferenceClickListener");
        // Apple 4.9.x/5.1.x and 6.5.x ship different obfuscation maps for
        // androidx.preference. Identify the profile by several independent
        // runtime members, not by the Apple Music version label.
        Field oldContext=optionalNamed(preference,"e",Context.class);
        Field oldKey=optionalNamed(preference,"E",String.class);
        Field oldOrder=optionalNamed(preference,"z",int.class);
        legacyFieldLayout=oldContext!=null&&oldKey!=null&&oldOrder!=null;
        legacyAbi=optionalMethod(preference,new Class<?>[]{CharSequence.class},"L")!=null&&
                optionalMethod(preference,new Class<?>[]{boolean.class},"H")!=null&&
                optionalMethod(preference,new Class<?>[]{CharSequence.class},"J")==null&&
                optionalMethod(group,new Class<?>[]{CharSequence.class},"R")!=null;
        // Prefer proven obfuscated signatures; support standard AndroidX names where the
        // host did not minify the library. Never infer setTitle vs setSummary by signature.
        title=method(preference,new Class<?>[]{CharSequence.class},legacyAbi?"L":"K","setTitle");
        summary=method(preference,new Class<?>[]{CharSequence.class},legacyAbi?"K":"J","setSummary");
        enabled=method(preference,new Class<?>[]{boolean.class},legacyAbi?"H":"G","setEnabled");
        add=method(group,new Class<?>[]{preference},legacyAbi?"Q":"P","addPreference");
        find=method(group,new Class<?>[]{CharSequence.class},legacyAbi?"R":"Q","findPreference");
        remove=method(group,new Class<?>[]{preference},legacyAbi?"U":"S","removePreference");
        context=legacyFieldLayout?oldContext:optionalNamed(preference,"a",Context.class);
        key=legacyFieldLayout?oldKey:optionalNamed(preference,"x",String.class);
        order=legacyFieldLayout?oldOrder:optionalNamed(preference,"g",int.class);
        contextGetter=context==null?method(preference,new Class<?>[0],"getContext"):null;
        keySetter=key==null?method(preference,new Class<?>[]{String.class},"setKey"):null;
        orderSetter=order==null?method(preference,new Class<?>[]{int.class},"setOrder"):null;
        orderGetter=order==null?method(preference,new Class<?>[0],"getOrder"):null;
        Field foundClick=optionalNamed(preference,legacyFieldLayout?"y":"f",listener);
        click=foundClick!=null?foundClick:uniqueField(preference,listener);
        Field managerField=RendererCompatibility.namedField(preference,legacyFieldLayout?"u":"b");
        manager=managerField!=null?managerField.getType():load(loader,"androidx.preference.PreferenceManager");
        Method[] callbacks=listener.getDeclaredMethods();
        if(!listener.isInterface()||callbacks.length!=1||callbacks[0].getReturnType()!=boolean.class||
                !Arrays.equals(callbacks[0].getParameterTypes(),new Class<?>[]{preference}))
            throw new IllegalStateException("Preference click ABI mismatch");
        persistent=optionalNamed(preference,legacyFieldLayout?"K":legacyAbi?"J":"O",boolean.class);
        persistentSetter=persistent!=null?null:method(preference,new Class<?>[]{boolean.class},"setPersistent");
        Class<?> twoState=load(loader,"androidx.preference.TwoStatePreference");
        checkedSetter=method(twoState,new Class<?>[]{boolean.class},legacyAbi?"Q":"P","setChecked");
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
    Context context(Object p)throws Exception{return context!=null?(Context)context.get(p):(Context)contextGetter.invoke(p);}
    private void configure(Object p,String id,int position,String label)throws Exception{
        if(key!=null)key.set(p,id);else keySetter.invoke(p,id);
        if(order!=null)order.setInt(p,position);else orderSetter.invoke(p,position);
        title.invoke(p,label);
    }
    private Object newPreference(Class<?> type,Context c)throws Exception{
        try{return type.getConstructor(Context.class,AttributeSet.class).newInstance(c,null);}
        catch(NoSuchMethodException ignored){return type.getConstructor(Context.class).newInstance(c);}
    }
    Object category(Context c,String id,String label,int position)throws Exception{
        Object p=newPreference(category,c);configure(p,id,position,label);return p;
    }
    Object item(Context c,String id,String label,int position,Runnable action)throws Exception{
        Object p;
        try{p=preference.getConstructor(Context.class).newInstance(c);}
        catch(NoSuchMethodException ignored){p=newPreference(preference,c);}
        configure(p,id,position,label);
        Object handler=Proxy.newProxyInstance(listener.getClassLoader(),new Class<?>[]{listener},(proxy,m,args)->{
            if(m.getDeclaringClass()==Object.class){if(m.getName().equals("hashCode"))return System.identityHashCode(proxy);if(m.getName().equals("equals"))return proxy==args[0];return "AMEnhancer native settings callback";}
            action.run();return true;
        });click.set(p,handler);return p;
    }
    Object switchItem(Context c,Object root,String id,String label,int position,java.util.function.Consumer<Boolean> change)throws Exception{
        Class<?> switchType=Class.forName("androidx.preference.SwitchPreferenceCompat",false,preference.getClassLoader());Object template=null;
        int templateKey=c.getResources().getIdentifier("KEY_SOUND_CHECK","string",HostApp.PACKAGE);
        if(templateKey!=0){template=find.invoke(root,c.getString(templateKey));if(template!=null&&Class.forName("androidx.preference.TwoStatePreference",false,preference.getClassLoader()).isInstance(template))switchType=template.getClass();}
        Object p=newPreference(switchType,c);configure(p,id,position,label);
        if(persistentSetter!=null)persistentSetter.invoke(p,false);
        else persistent.setBoolean(p,false);
        if(template!=null)for(String name:new String[]{"b0","c0"}){
            Field f=RendererCompatibility.namedField(preference,name);
            if(f!=null&&f.getType()==int.class){f.setAccessible(true);f.setInt(p,f.getInt(template));}
        }
        Field changeField=legacyFieldLayout?optionalNamed(preference,"x",load(preference.getClassLoader(),"androidx.preference.Preference$c")):RendererCompatibility.namedField(preference,"e");
        if(changeField==null){Class<?> changeContract=load(preference.getClassLoader(),"androidx.preference.Preference$OnPreferenceChangeListener");changeField=uniqueField(preference,changeContract);}
        changeField.setAccessible(true);Class<?> contract=changeField.getType();
        Method[] callbacks=contract.getDeclaredMethods();
        Class<?>[] types=callbacks.length==1?callbacks[0].getParameterTypes():new Class<?>[0];
        if(!contract.isInterface()||callbacks.length!=1||callbacks[0].getReturnType()!=boolean.class||
                types.length!=2||types[0]!=preference||(types[1]!=Object.class&&types[1]!=java.io.Serializable.class))
            throw new IllegalStateException("Preference change listener ABI mismatch");
        Object callback=Proxy.newProxyInstance(contract.getClassLoader(),new Class<?>[]{contract},(proxy,m,args)->{
            if(m.getDeclaringClass()==Object.class){if(m.getName().equals("hashCode"))return System.identityHashCode(proxy);if(m.getName().equals("equals"))return proxy==args[0];return "AMEnhancer confirmed USB switch";}
            if(args==null||args.length!=2||!(args[1] instanceof Boolean))return false;change.accept((Boolean)args[1]);return false;
        });changeField.set(p,callback);return p;
    }
    void checked(Object p,boolean checked)throws Exception{checkedSetter.invoke(p,checked);}
    void enabled(Object p,boolean value){try{enabled.invoke(p,value);}catch(Exception ignored){}}
    int insertionOrder(Object root,Context c){
        try{int id=c.getResources().getIdentifier("KEY_CATEGORY_AUDIO","string",HostApp.PACKAGE);if(id!=0){Object audio=find.invoke(root,c.getString(id));if(audio!=null)return (order!=null?order.getInt(audio):(Integer)orderGetter.invoke(audio))+1;}}catch(Exception ignored){}
        return Integer.MAX_VALUE-100;
    }
    void summary(Object row,String value){try{summary.invoke(row,value);}catch(Exception e){HostRuntime.log("SETTINGS_SUMMARY_FAILED",e.getClass().getSimpleName());}}
}
