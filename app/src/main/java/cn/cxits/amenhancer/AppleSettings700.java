package cn.cxits.amenhancer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.os.Bundle;
import android.net.Uri;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** Native Compose SettingsPreference model adapter for audited Apple Music 7.0 releases.
 *
 * Hook only the live PageContent -> getPreferenceItems call: copy Apple's
 * immutable list, insert one real Compose category, and leave every original
 * row, setting and callback unchanged. No overlay, launcher or global hook. */
final class AppleSettings700 {
    static final String CATEGORY="AM Enhancer";
    static final String FRAGMENT="com.apple.android.music.settings2.fragment.SettingsFragment";
    static final String VIEW_MODEL="com.apple.android.music.settings2.model.SettingsViewModel";
    static final String MODEL="com.apple.android.music.settings2.model.b";
    private static final String CATEGORY_MODEL=MODEL+"$a";
    // Use raw DEX descriptors, not the synthetic Java names assigned by JADX.
    private static final String BASIC_MODEL=MODEL+"$b$b";
    private static final String SWITCH_MODEL=MODEL+"$b$e";
    private static final ThreadLocal<Object> rendering=new ThreadLocal<>();
    private static volatile Adapter installed;
    private static volatile boolean attachedReported;
    private AppleSettings700(){}

    private static final class Adapter {
        final Class<?> category,regular,toggle,unit;
        final Constructor<?> categoryConstructor,regularConstructor,switchConstructor;
        final Class<?> clickType,toggleType;
        final Object unitInstance;
        final AppleMusic7Release.ComposeState<Boolean> usbAutoEnabled;
        Adapter(AppleMusic7Release release,ClassLoader loader)throws Exception{
            category=Class.forName(CATEGORY_MODEL,false,loader);
            regular=Class.forName(BASIC_MODEL,false,loader);
            toggle=Class.forName(SWITCH_MODEL,false,loader);
            categoryConstructor=category.getConstructor(String.class,List.class,CharSequence.class,int.class);
            Constructor<?> ordinary=null,sw=null;
            for(Constructor<?> c:regular.getConstructors()){
                Class<?>[] p=c.getParameterTypes();
                if(p.length==7&&p[0]==String.class&&p[1]==String.class
                        &&p[2]==boolean.class&&p[3]==String.class&&p[5].isInterface()
                        &&p[6]==int.class)ordinary=c;
            }
            for(Constructor<?> c:toggle.getConstructors()){
                Class<?>[] p=c.getParameterTypes();
                if(p.length==5&&p[0]==boolean.class&&p[1]==String.class
                        &&p[2]==String.class&&p[3]==boolean.class&&p[4].isInterface())sw=c;
            }
            if(ordinary==null||sw==null)throw new NoSuchMethodException("7.0 settings item ABI");
            regularConstructor=ordinary;switchConstructor=sw;
            clickType=ordinary.getParameterTypes()[5];
            toggleType=sw.getParameterTypes()[4];
            if(!hasInvocation(clickType,0)||!hasInvocation(toggleType,1))
                throw new NoSuchMethodException("7.0 settings click callback ABI");
            unit=Class.forName("kotlin.Unit",false,loader);
            Object found=null;
            for(Field f:unit.getDeclaredFields())
                if(Modifier.isStatic(f.getModifiers())&&f.getType()==unit){
                    f.setAccessible(true);found=f.get(null);if(found!=null)break;
                }
            if(found==null)throw new NoSuchFieldException("Kotlin Unit singleton");
            unitInstance=found;
            AppleMusic7Release.ComposeState<Boolean> state=null;
            try{
                state=release.composeState(loader,HostRuntime.config.getBoolean("usbAutoEnabled",false));
            }catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){
                HostRuntime.log("HOST_SETTINGS_700_USB_STATE_UNAVAILABLE",unavailable.getClass().getSimpleName());
            }
            usbAutoEnabled=state;
        }
        private boolean hasInvocation(Class<?> c,int args){
            for(Method m:c.getMethods())
                if(m.getName().equals("invoke")&&m.getParameterTypes().length==args)return true;
            return false;
        }
        Object callback(Class<?> type,WeakReference<Object> owner,String action){
            return Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},(proxy,method,args)->{
                if(method.getDeclaringClass()==Object.class){
                    if(method.getName().equals("hashCode"))return System.identityHashCode(proxy);
                    if(method.getName().equals("equals"))return proxy==args[0];
                    return "AM Enhancer native settings "+action;
                }
                if(method.getName().equals("getArity"))return type==toggleType?1:0;
                if(method.getName().equals("invoke")){
                    final Object value=args!=null&&args.length!=0?args[0]:null;
                    UiCalls.main.post(()->clicked(owner,action,value));
                    return unitInstance;
                }
                // Unknown ABI never writes preferences or guesses a result.
                throw new UnsupportedOperationException("Unsupported settings callback");
            });
        }
        Object basic(WeakReference<Object> owner,String action,String title,String summary)throws Exception{
            // 7.0 masked constructor: 382 is Apple's working click-row profile,
            // clear bit 4 to retain the module-provided explanatory summary.
            return regularConstructor.newInstance(title,summary,false,null,null,
                callback(clickType,owner,action),378);
        }
        Object nativeSwitch(WeakReference<Object> owner)throws Exception{
            // This read is inside PageContent's composition, while it builds the row.
            boolean enabled=usbAutoEnabled==null?HostRuntime.config.getBoolean("usbAutoEnabled",false):usbAutoEnabled.get();
            String summary=enabled?"已开启 · 连接 DAC 后自动切换":"已关闭 · 当前使用系统输出";
            return switchConstructor.newInstance(enabled,"USB 独占",summary,true,
                callback(toggleType,owner,"usb"));
        }
        Object decorate(Object original,Object fragment)throws Exception{
            if(!(original instanceof List)||fragment==null)return original;
            List<?> list=(List<?>)original;
            // A previously appended category must never multiply on a repeated
            // Compose recomposition or if the host reuses a mutable List.
            for(Object item:list){
                if(item==null||!category.isInstance(item))continue;
                // Do not use a JADX-generated alias such as f49976a.
                // The actual 7.0 DEX field is named "a"; identify it by
                // its unique instance String contract to avoid minifier alias
                // accidents while preserving idempotence on recomposition.
                Field titleField=null;
                for(Field field:category.getDeclaredFields()){
                    if(Modifier.isStatic(field.getModifiers())||field.getType()!=String.class)continue;
                    if(titleField!=null)throw new NoSuchFieldException("Ambiguous Compose category title");
                    titleField=field;
                }
                if(titleField==null)throw new NoSuchFieldException("Compose category title missing");
                titleField.setAccessible(true);
                if(CATEGORY.equals(titleField.get(item)))return original;
            }
            WeakReference<Object> owner=new WeakReference<>(fragment);
            ArrayList<Object> rows=new ArrayList<>(10);
            rows.add(nativeSwitch(owner));
            rows.add(basic(owner,"devices","输出设备","查看已连接的 DAC"));
            rows.add(basic(owner,"audio","音频信息","查看音源与实际输出"));
            rows.add(basic(owner,"formats","输出规格","设置采样率与格式"));
            rows.add(basic(owner,"language","语言与地区",ContentLanguagePanel.summary(HostRuntime.config)));
            rows.add(basic(owner,"logs","日志","查看、筛选和导出模块日志"));
            rows.add(basic(owner,"check","检查更新","检查官方签名发布通道"));
            rows.add(basic(owner,"project","项目 GitHub","查看 APK 发布记录"));
            rows.add(basic(owner,"author","作者 GitHub","查看作者主页"));
            rows.add(basic(owner,"blog","作者博客","查看项目资讯"));
            Object entry=categoryConstructor.newInstance(CATEGORY,rows,null,58);
            ArrayList<Object> result=new ArrayList<>(list);
            // Apple renders category 0=library, 1=audio. Place the module
            // immediately after audio (before downloads), not below version.
            result.add(Math.min(2,result.size()),entry);
            return result;
        }
    }

    static synchronized void install(Context context,ClassLoader loader)throws Exception{
        if(installed!=null||context==null||loader==null
                ||!HostApp.PACKAGE.equals(context.getPackageName()))return;
        PackageInfo version=context.getPackageManager().getPackageInfo(HostApp.PACKAGE,0);
        AppleMusic7Release release=AppleMusic7Release.match(version.versionName,version.getLongVersionCode());
        if(release==null)return;
        Class<?> fragment=Class.forName(FRAGMENT,false,loader);
        Class<?> model=Class.forName(VIEW_MODEL,false,loader);
        Method page=null,preferences=null;
        for(Method m:fragment.getDeclaredMethods())
            if(m.getName().equals("PageContent")&&m.getParameterTypes().length==2
                    &&m.getReturnType()==void.class)page=m;
        for(Method m:model.getDeclaredMethods())
            if(m.getName().equals("getPreferenceItems")&&List.class.isAssignableFrom(m.getReturnType())
                    &&m.getParameterTypes().length>=20&&m.getParameterTypes()[0]==boolean.class)
                preferences=m;
        if(page==null||preferences==null)throw new NoSuchMethodException("7.0 settings Compose ABI");
        Adapter contract=new Adapter(release,loader);
        // Register under a single synchronized lock, fail closed if any ABI
        // shifts. Nothing adds rows to any other screen/process.
        XposedBridge.hookMethod(preferences,new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p){
                if(p.hasThrowable())return;
                Object fragmentOwner=rendering.get();
                if(fragmentOwner==null)return;
                try{
                    Object value=contract.decorate(p.getResult(),fragmentOwner);
                    if(value!=p.getResult()){
                        p.setResult(value);
                        if(!attachedReported){
                            attachedReported=true;
                            HostRuntime.log("HOST_SETTINGS_700_ATTACHED","category=AM_Enhancer rows=10 compose=true");
                        }
                    }
                }catch(Throwable unexpected){
                    if(unexpected instanceof VirtualMachineError||unexpected instanceof ThreadDeath)
                        throw (Error)unexpected;
                    HostRuntime.log("HOST_SETTINGS_700_MODEL_FAILED",unexpected.getClass().getSimpleName());
                }
            }
        });
        XposedBridge.hookMethod(page,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p){
                rendering.set(p.thisObject);
            }
            @Override protected void afterHookedMethod(MethodHookParam p){
                rendering.remove();
            }
        });
        installed=contract;
        HostRuntime.log("HOST_SETTINGS_700_HOOK_INSTALLED","exact="+release+" compose_native_model=true");
    }

    static void onUsbPolicyChanged(boolean enabled){
        Adapter adapter=installed;
        if(adapter==null||adapter.usbAutoEnabled==null)return;
        UiCalls.main.post(()->{
            try{
                adapter.usbAutoEnabled.set(enabled);
            }catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){
                HostRuntime.log("HOST_SETTINGS_700_USB_STATE_FAILED",unavailable.getClass().getSimpleName());
            }
        });
    }

    private static Activity owner(WeakReference<Object> reference){
        Object fragment=reference.get();
        if(fragment==null)return null;
        try{
            Activity a=(Activity)fragment.getClass().getMethod("getActivity").invoke(fragment);
            return UiStyle.alive(a)?a:null;
        }catch(Exception unavailable){return null;}
    }
    private static void clicked(WeakReference<Object> reference,String action,Object value){
        Activity a=owner(reference);
        if(a==null)return; // Detached preferences never control a newer host.
        HostRuntime.log("HOST_SETTINGS_700_ROW_CLICK","row="+action);
        if(HostRuntime.runtimeMismatch&&("usb".equals(action)||"devices".equals(action)
                ||"audio".equals(action)||"formats".equals(action)||"language".equals(action))){
            if("usb".equals(action))onUsbPolicyChanged(false);
            showRuntimeMismatch(a);
            return;
        }
        switch(action){
            case "usb":
                if(!(value instanceof Boolean))return;
                boolean requested=((Boolean)value).booleanValue();
                UiCalls.run(a,"state",null,state->{
                    if(state.getBoolean("usbAutoEnabled",false)==requested)return;
                    AutomaticUsbUi.set(a,requested,state,
                        HostRuntime::applyConfiguration,()->{},err->error(a,err));
                },err->error(a,err));
                break;
            case "devices":UsbSettingsPanel.show(a);break;
            case "audio":
                UiCalls.run(a,"state",null,state->AudioInfoPanel.show(a,state),err->error(a,err));
                break;
            case "formats":OutputSettingsPanel.show(a);break;
            case "language":
                UiCalls.run(a,"state",null,state->
                    ContentLanguagePanel.show(a,state,HostRuntime::applyConfiguration),err->error(a,err));
                break;
            case "logs":LogPanel.show(a);break;
            case "check":UpdateCheckUi.show(a,dialog->{});break;
            case "project":openLink(a,EnhancerUpdateChannel.PUBLIC_REPO);break;
            case "author":openLink(a,EnhancerUpdateChannel.AUTHOR);break;
            case "blog":openLink(a,EnhancerUpdateChannel.BLOG);break;
            default:break;
        }
    }
    private static void showRuntimeMismatch(Activity a){
        if(!UiStyle.alive(a))return;
        String loaded=BuildStamp.ID.substring(0,Math.min(8,BuildStamp.ID.length()));
        String installed=HostRuntime.runtimeMismatchInstalledBuild;
        String installedShort=installed==null||installed.isEmpty()?"未知":installed.substring(0,Math.min(8,installed.length()));
        if(HostRuntime.runtimeMismatchPatchedHost){
            new AlertDialog.Builder(a).setTitle("版本不一致，功能已暂停")
                .setMessage("Apple Music 便携版内嵌构建（"+loaded+"）与外部 AM Enhancer 模块（"+installedShort+"）版本不一致。\n\n为防止出现异常，增强功能已暂停工作。请将两个安装包更新到相同版本后重新打开 Apple Music。")
                .setNegativeButton("关闭",null)
                .setPositiveButton("检查并更新",(d,w)->UpdateCheckUi.show(a,dialog->{}))
                .show();
        }else{
            new AlertDialog.Builder(a).setTitle("模块更新尚未生效")
                .setMessage("当前 Apple Music 进程加载的构建（"+loaded+"）与已安装模块（"+installedShort+"）不一致。\n\n为防止异常，增强功能已暂停。请重启手机让 LSPosed 加载新版模块。")
                .setPositiveButton("知道了",null)
                .show();
        }
    }
    private static void error(Activity a,Throwable error){
        if(!UiStyle.alive(a))return;
        new AlertDialog.Builder(a).setTitle("AM Enhancer 服务未连接")
            .setMessage("无法读取模块设置。可以通过系统验证的连接流程重新连接。")
            .setNegativeButton("取消",null)
            .setPositiveButton("连接模块",(d,w)->{
                try{ModuleAccess.connect(a);}
                catch(RuntimeException unavailable){
                    new AlertDialog.Builder(a).setTitle("连接失败")
                        .setMessage(UiStyle.clean(unavailable.getMessage(),170))
                        .setPositiveButton("关闭",null).show();
                }
            }).show();
    }
    private static void openLink(Activity a,String link){
        if(!Objects.equals(link,EnhancerUpdateChannel.PUBLIC_REPO)
                &&!Objects.equals(link,EnhancerUpdateChannel.AUTHOR)
                &&!Objects.equals(link,EnhancerUpdateChannel.BLOG))return;
        try{
            Intent intent=new Intent(Intent.ACTION_VIEW,Uri.parse(link));
            intent.addCategory(Intent.CATEGORY_BROWSABLE);
            a.startActivity(intent);
        }catch(RuntimeException cannotOpen){error(a,cannotOpen);}
    }
}
