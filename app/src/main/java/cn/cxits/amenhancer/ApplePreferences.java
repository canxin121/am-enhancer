package cn.cxits.amenhancer;
import android.content.Context;
import android.util.AttributeSet;
import java.lang.reflect.*;
import java.util.*;

/** AndroidX preference adapter for Apple Music 6.5.3. */
final class ApplePreferences {
    private static final String SETTINGS_FRAGMENT="com.apple.android.music.settings.fragment.SettingsFragment";
    final Class<?> preference,group,screen,category,listener,manager;
    final Class<?> twoState;
    final Method title,summary,add,find,remove,enabled;
    final Field context,key,order,click,changeListener,persistent,rowLayout,widgetLayout;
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
    private static Class<?> load(ClassLoader loader,String... names)throws ClassNotFoundException{
        for(String name:names)try{return Class.forName(name,false,loader);}catch(ClassNotFoundException ignored){}
        throw new ClassNotFoundException(Arrays.toString(names));
    }
    private Field listenerField(int arity)throws NoSuchFieldException{
        Field found=null;
        for(Field member:preference.getDeclaredFields()){
            Class<?> contract=member.getType();
            if(Modifier.isStatic(member.getModifiers())||!contract.isInterface()
                    ||!contract.getName().startsWith(preference.getName()+"$"))continue;
            Method[] methods=contract.getDeclaredMethods();
            if(methods.length!=1||methods[0].getReturnType()!=boolean.class)continue;
            Class<?>[] args=methods[0].getParameterTypes();
            if(args.length!=arity||args[0]!=preference
                    ||(arity==2&&args[1]!=Object.class&&args[1]!=java.io.Serializable.class))continue;
            if(found!=null)throw new NoSuchFieldException("Ambiguous Preference listener with "+arity+" arguments");
            found=member;
        }
        if(found==null)throw new NoSuchFieldException("Preference listener with "+arity+" arguments");
        found.setAccessible(true);
        return found;
    }
    ApplePreferences(ClassLoader loader)throws Exception{
        preference=Class.forName("androidx.preference.Preference",false,loader);
        group=Class.forName("androidx.preference.PreferenceGroup",false,loader);
        screen=Class.forName("androidx.preference.PreferenceScreen",false,loader);
        category=Class.forName("androidx.preference.PreferenceCategory",false,loader);
        twoState=Class.forName("androidx.preference.TwoStatePreference",false,loader);
        context=optionalNamed(preference,"a",Context.class);
        key=optionalNamed(preference,"x",String.class);
        order=optionalNamed(preference,"g",int.class);
        title=method(preference,new Class<?>[]{CharSequence.class},"K","setTitle");
        summary=method(preference,new Class<?>[]{CharSequence.class},"J","setSummary");
        enabled=method(preference,new Class<?>[]{boolean.class},"G","setEnabled");
        add=method(group,new Class<?>[]{preference},"P","addPreference");
        find=method(group,new Class<?>[]{CharSequence.class},"Q","findPreference");
        remove=method(group,new Class<?>[]{preference},"S","removePreference");
        contextGetter=context==null?method(preference,new Class<?>[0],"getContext"):null;
        keySetter=key==null?method(preference,new Class<?>[]{String.class},"setKey"):null;
        orderSetter=order==null?method(preference,new Class<?>[]{int.class},"setOrder"):null;
        orderGetter=order==null?method(preference,new Class<?>[0],"getOrder"):null;
        click=listenerField(1);
        listener=click.getType();
        changeListener=listenerField(2);
        Field managerField=RendererCompatibility.namedField(preference,"b");
        manager=managerField!=null?managerField.getType():load(loader,"androidx.preference.PreferenceManager");
        persistent=optionalNamed(preference,"O",boolean.class);
        Field row=optionalNamed(preference,"b0",int.class);
        Field widget=optionalNamed(preference,"c0",int.class);
        rowLayout=row!=null&&widget!=null?row:null;
        widgetLayout=rowLayout!=null?widget:null;
        persistentSetter=optionalMethod(preference,new Class<?>[]{boolean.class},"setPersistent");
        if(persistentSetter==null&&persistent==null)throw new NoSuchFieldException("Preference persistence ABI");
        checkedSetter=method(twoState,new Class<?>[]{boolean.class},"P","setChecked");
    }
    Class<?> settingsFragment()throws Exception{
        Class<?> fragment=Class.forName(SETTINGS_FRAGMENT,false,preference.getClassLoader());
        fragment.getDeclaredMethod("onResume");
        fragment.getDeclaredMethod("onPause");
        fragment.getDeclaredMethod("onStop");
        if(!hasScreenField(fragment))throw new NoSuchFieldException("Apple settings screen ABI");
        return fragment;
    }
    private boolean hasScreenField(Class<?> fragment){
        for(Class<?> type=fragment;type!=null;type=type.getSuperclass()){
            for(Field member:type.getDeclaredFields()){
                if(!Modifier.isStatic(member.getModifiers())&&(manager==member.getType()||screen==member.getType()))return true;
            }
        }
        return false;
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
        if(templateKey!=0){
            Object soundCheck=find.invoke(root,c.getString(templateKey));
            if(twoState.isInstance(soundCheck)){template=soundCheck;switchType=template.getClass();}
        }
        Object p=newPreference(switchType,c);configure(p,id,position,label);
        if(persistentSetter!=null)persistentSetter.invoke(p,false);
        else persistent.setBoolean(p,false);
        if(template!=null&&rowLayout!=null){
            rowLayout.setInt(p,rowLayout.getInt(template));
            widgetLayout.setInt(p,widgetLayout.getInt(template));
        }
        Class<?> contract=changeListener.getType();
        Object callback=Proxy.newProxyInstance(contract.getClassLoader(),new Class<?>[]{contract},(proxy,m,args)->{
            if(m.getDeclaringClass()==Object.class){if(m.getName().equals("hashCode"))return System.identityHashCode(proxy);if(m.getName().equals("equals"))return proxy==args[0];return "AMEnhancer confirmed USB switch";}
            if(args==null||args.length!=2||!(args[1] instanceof Boolean))return false;change.accept((Boolean)args[1]);return false;
        });changeListener.set(p,callback);return p;
    }
    void checked(Object p,boolean checked)throws Exception{checkedSetter.invoke(p,checked);}
    void enabled(Object p,boolean value){try{enabled.invoke(p,value);}catch(Exception ignored){}}
    int insertionOrder(Object root,Context c){
        try{int id=c.getResources().getIdentifier("KEY_CATEGORY_AUDIO","string",HostApp.PACKAGE);if(id!=0){Object audio=find.invoke(root,c.getString(id));if(audio!=null)return (order!=null?order.getInt(audio):(Integer)orderGetter.invoke(audio))+1;}}catch(Exception ignored){}
        return Integer.MAX_VALUE-100;
    }
    void summary(Object row,String value){try{summary.invoke(row,value);}catch(Exception e){HostRuntime.log("SETTINGS_SUMMARY_FAILED",e.getClass().getSimpleName());}}
}
