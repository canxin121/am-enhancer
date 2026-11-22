package cn.cxits.amenhancer.tests;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.os.*;
import android.util.AttributeSet;
import android.util.Xml;
import android.view.ContextThemeWrapper;
import java.io.*;
import java.lang.reflect.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import dalvik.system.DexClassLoader;
import de.robv.android.xposed.XposedBridge;
import org.xmlpull.v1.XmlPullParser;

/** Installed only on the test emulator. Not included in the release APK. */
public final class AndroidChecks extends Instrumentation {
    int count,failedSections;StringBuilder report=new StringBuilder();Bundle args;
    public void onCreate(Bundle b){super.onCreate(b);args=b;start();}
    void check(boolean ok,String message){if(!ok)throw new AssertionError(message);count++;report.append("PASS ").append(message).append('\n');}
    Object invoke(Class<?> c,String name,Class<?>[] params,Object... values)throws Exception{Method m=c.getDeclaredMethod(name,params);m.setAccessible(true);return m.invoke(null,values);}
    void permission(boolean mutable)throws Exception{
        Context c=getTargetContext();String action=c.getPackageName()+".TEST_"+mutable+System.nanoTime();
        CountDownLatch latch=new CountDownLatch(1);AtomicReference<String> got=new AtomicReference<>();
        BroadcastReceiver receiver=new BroadcastReceiver(){public void onReceive(Context x,Intent i){got.set(i.getStringExtra("result_marker"));latch.countDown();}};
        if(Build.VERSION.SDK_INT>=33)c.registerReceiver(receiver,new IntentFilter(action),Context.RECEIVER_NOT_EXPORTED);else c.registerReceiver(receiver,new IntentFilter(action));
        PendingIntent p=null;
        try{int flags=PendingIntent.FLAG_ONE_SHOT|(mutable?PendingIntent.FLAG_MUTABLE:PendingIntent.FLAG_IMMUTABLE);
            p=PendingIntent.getBroadcast(c,mutable?42:43,new Intent(action).setPackage(c.getPackageName()),flags);
            p.send(c,0,new Intent().putExtra("result_marker","system-fill-in"));
            check(latch.await(4,TimeUnit.SECONDS),"PendingIntent receiver delivery "+mutable);
            check(mutable?"system-fill-in".equals(got.get()):got.get()==null,"PendingIntent fill-in mutability "+mutable);
        }finally{if(p!=null)p.cancel();c.unregisterReceiver(receiver);}
    }
    public static final class FakeRenderer {
        private boolean isSoundCheckEnabled;private Object inputFormat;private Object vocalAttenuationStateProvider;
        public int session;public void onAudioSessionId(int id){session=id;}
        public void onPositionDiscontinuity(){}
    }
    private interface Section { void run() throws Exception; }
    private void section(String version,String feature,Section test){
        try{
            test.run();
            report.append("ABI ").append(version).append(' ').append(feature).append(" PASS\n");
        }catch(Exception|LinkageError|AssertionError failure){
            Throwable cause=failure;
            while(cause instanceof InvocationTargetException&&cause.getCause()!=null)cause=cause.getCause();
            if(cause instanceof VirtualMachineError||cause instanceof ThreadDeath)throw (Error)cause;
            failedSections++;
            report.append("ABI ").append(version).append(' ').append(feature).append(" FAIL ")
                .append(cause.getClass().getSimpleName()).append(' ').append(cause.getMessage()).append('\n');
        }
    }
    private static Field field(Class<?> type,String name)throws Exception{
        Field value=type.getDeclaredField(name);
        value.setAccessible(true);
        return value;
    }
    private Class<?> moduleClass(String simple)throws Exception{
        return Class.forName("cn.cxits.amenhancer."+simple,false,getTargetContext().getClassLoader());
    }
    private static Constructor<?> constructor(Class<?> type,Class<?>... parameters)throws Exception{
        Constructor<?> result=type.getDeclaredConstructor(parameters);
        result.setAccessible(true);
        return result;
    }
    private static Method method(Class<?> type,String name,Class<?>... parameters)throws Exception{
        Method result=type.getDeclaredMethod(name,parameters);
        result.setAccessible(true);
        return result;
    }
    private static Field instanceField(Class<?> owner,Class<?> exactType)throws NoSuchFieldException{
        for(Class<?> type=owner;type!=null;type=type.getSuperclass()){
            for(Field member:type.getDeclaredFields()){
                if(!Modifier.isStatic(member.getModifiers())&&member.getType()==exactType){
                    member.setAccessible(true);
                    return member;
                }
            }
        }
        throw new NoSuchFieldException(owner.getName()+" field of "+exactType.getName());
    }
    void classload(String sample)throws Exception{
        if(!sample.matches("[0-9]+\\.[0-9]+\\.[0-9]+(?:-[0-9]+)?"))throw new IllegalArgumentException("Expected a numeric Apple Music version");
        String version=sample.split("-",2)[0];
        Context c=getTargetContext();
        File dir=new File(c.getCodeCacheDir(),"apple-abi-tests");
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Cannot create test directory");
        File file=File.createTempFile("apple-"+sample+"-", ".apk",dir);
        try{
            ParcelFileDescriptor remote=getUiAutomation().executeShellCommand("cat /data/local/tmp/amhifi-apple-"+sample+".apk");
            try(InputStream in=new ParcelFileDescriptor.AutoCloseInputStream(remote);FileOutputStream out=new FileOutputStream(file)){
                check(file.setReadOnly(),"Read-only DEX input "+version);
                byte[] buf=new byte[131072];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);
            }
            if(file.length()==0)throw new IOException("Missing staged Apple APK "+version);
            PackageInfo archive=c.getPackageManager().getPackageArchiveInfo(file.getAbsolutePath(),0);
            check(archive!=null&&"com.apple.android.music".equals(archive.packageName)&&version.equals(archive.versionName),
                  "Apple package and version in staged APK "+version);
            long code=archive.getLongVersionCode();
            check(sample.equals(version)||sample.equals(version+"-"+code),"Apple build code in staged APK "+sample);
            report.append("HOST ").append(version).append('/').append(code).append('\n');
            Class<?> policy=moduleClass("Compatibility");
            check((Boolean)invoke(policy,"isSupported",new Class<?>[]{String.class},version),
                "Host is in the maintenance range "+version);
            boolean legacy=(Boolean)invoke(policy,"isLegacy",new Class<?>[]{String.class},version);
            DexClassLoader cl=new DexClassLoader(file.getAbsolutePath(),dir.getAbsolutePath(),null,c.getClassLoader());
            section(sample,"audio_sink",()->audioSink(cl,version));
            section(sample,"playback_lifecycle",()->playbackLifecycle(cl,version));
            section(sample,"settings",()->settings(cl,version,code,legacy));
            if(legacy)section(sample,"settings_widget",()->settingsWidget(cl,file,version));
            section(sample,"catalog_model",()->catalogModel(cl,version));
            section(sample,"lyrics",()->lyrics(cl,version,code,legacy));
            section(sample,"pronunciation_layout",()->pronunciationLayout(cl,file,version,code));
            if(legacy)section(sample,"legacy_catalog_source",()->legacyCatalogSource(cl,version));
            else{
                section(sample,"catalog_client",()->catalogClient(cl,version,code));
                section(sample,"catalog_display",()->catalogDisplay(cl,version,code));
            }
        }finally{
            check(file.delete(),"Delete temporary Apple test copy "+version);
        }
    }
    private void audioSink(ClassLoader cl,String version)throws Exception{
        Class<?> iface=Class.forName("com.google.android.exoplayer2.audio.AudioSink",false,cl);
        Class<?> adapter=moduleClass("AppleSinkAdapter");
        invoke(adapter,"validate",new Class<?>[]{Class.class},iface);check(true,"ART AudioSink full ABI accepted "+version);
        Class<?> probeClass=moduleClass("HostAudioCompatibility");
        Object discovered=invoke(probeClass,"discover",new Class<?>[]{ClassLoader.class},cl);
        List<?> candidates=(List<?>)field(discovered.getClass(),"candidates").get(discovered);
        Class<?> renderer=Class.forName("com.apple.android.music.playback.renderer.SVAudioRendererV2",false,cl);
        check(renderer.getDeclaredField("audioSink").getType()==iface,"ART renderer audioSink type "+version);
        check(renderer.getDeclaredField("isSoundCheckEnabled").getType()==boolean.class,"ART sound-check field "+version);
        check(renderer.getDeclaredField("vocalAttenuationStateProvider")!=null,"ART vocal provider field "+version);
        boolean matched=false;
        for(Object candidate:candidates){if(field(candidate.getClass(),"renderer").get(candidate)==renderer)matched=true;}
        check(matched,"runtime automatic renderer/guard discovery accepts real host "+version);
        Class<?> original=Class.forName("com.google.android.exoplayer2.audio.DefaultAudioSink",false,cl);
        check(iface.isAssignableFrom(original),"real Apple DefaultAudioSink implements the validated interface "+version);
        Class<?> parameters=Class.forName("com.google.android.exoplayer2.PlaybackParameters",true,cl);
        Object defaults=parameters.getField("DEFAULT").get(null);check(parameters.getField("speed").getFloat(defaults)==1f,"ART default playback speed "+version);
        check(parameters.getField("pitch").getFloat(defaults)==1f,"ART default playback pitch "+version);
        Class<?> error=Class.forName("com.google.android.exoplayer2.audio.AudioSink$WriteException",true,cl);check(error.getConstructor(int.class).newInstance(-6) instanceof Throwable,"ART sink error ABI "+version);
        FakeRenderer fake=new FakeRenderer();Object proxy=invoke(adapter,"create",new Class<?>[]{Object.class,Class.class},fake,iface);
        check((Boolean)iface.getMethod("supportsOutput",int.class,int.class).invoke(proxy,2,2),"real-ABI proxy accepts stereo PCM "+version);
        check(!((Boolean)iface.getMethod("supportsOutput",int.class,int.class).invoke(proxy,6,2)),"real-ABI proxy rejects multichannel "+version);
        check(!((Boolean)iface.getMethod("supportsOutput",int.class,int.class).invoke(proxy,2,4)),"real-ABI proxy rejects unsupported float "+version);
        check(((Long)iface.getMethod("getCurrentPositionUs",boolean.class).invoke(proxy,false))==Long.MIN_VALUE,"real-ABI proxy has no fabricated clock "+version);
        iface.getMethod("configure",int.class,int.class,int.class,int.class,int[].class,int.class,int.class).invoke(proxy,2,2,44100,0,null,2,0);
        check(fake.session>0,"real-ABI session callback "+version);
        iface.getMethod("flush").invoke(proxy);iface.getMethod("flush").invoke(proxy);iface.getMethod("reset").invoke(proxy);
        check(proxy.getClass().getName().equals("cn.cxits.amenhancer.bridge.LegacyAudioSinkBridge"),"concrete host-interface bridge loaded "+version);
    }
    private void playbackLifecycle(ClassLoader cl,String version)throws Exception{
        Class<?> simple=Class.forName("com.google.android.exoplayer2.SimpleExoPlayer",false,cl);
        check(simple.getMethod("setPlayWhenReady",boolean.class).getReturnType()==void.class,"actual player pause/play hook signature "+version);
        check(simple.getMethod("getApplicationLooper").getReturnType()==Looper.class,"actual player owning-looper accessor "+version);
        Class<?> applePlayer=Class.forName("com.apple.android.music.playback.player.ExoMediaPlayer",false,cl);
        Class<?> exo=Class.forName("com.google.android.exoplayer2.ExoPlayer",false,cl);
        Class<?> impl=Class.forName("com.google.android.exoplayer2.ExoPlayerImpl",false,cl);
        check(applePlayer.getDeclaredField("player").getType()==exo&&exo.isAssignableFrom(impl),"actual music wrapper and ExoPlayerImpl capture match "+version);
        Method ready=impl.getMethod("setPlayWhenReady",boolean.class),looper=impl.getMethod("getApplicationLooper");ready.setAccessible(true);looper.setAccessible(true);
        check(ready.getReturnType()==void.class&&looper.getReturnType()==Looper.class,"package-private ExoPlayerImpl pause methods accessible "+version);
        Class<?> constants=Class.forName("com.google.android.exoplayer2.C",false,cl);
        check(constants.getField("ENCODING_PCM_24BIT").getInt(null)==0x20000000&&constants.getField("ENCODING_PCM_32BIT").getInt(null)==0x30000000,"real Apple integer-PCM constants match transport mapping "+version);
        check(impl.getMethod("seekTo",long.class).getReturnType()==void.class,"actual player supports live same-position route refresh "+version);
        check(impl.getMethod("getCurrentPosition").getReturnType()==long.class,"actual player exposes route-refresh media position "+version);
        Class<?> mediaService=Class.forName("com.apple.android.music.player.MediaPlaybackService",false,cl);
        check(android.app.Service.class.isAssignableFrom(mediaService)&&mediaService.getDeclaredMethod("onCreate")!=null,"actual Apple mediaPlayback service lifecycle hook exists "+version);
        Class<?> focusController=Class.forName("com.apple.android.music.playback.controller.LocalMediaPlayerController",false,cl);
        check(focusController.getMethod("onAudioFocusChange",int.class).getReturnType()==void.class,"actual focus callback can be traced without suppressing it "+version);
    }
    private void settings(ClassLoader cl,String version,long code,boolean legacy)throws Exception{
        if(legacy){
            Class<?> preferences=moduleClass("ApplePreferences");
            Object adapter=constructor(preferences,ClassLoader.class).newInstance(cl);
            Method resolve=preferences.getDeclaredMethod("settingsFragment");
            resolve.setAccessible(true);
            Class<?> fragment=(Class<?>)resolve.invoke(adapter);
            report.append("Native preference fragment ").append(version).append(' ').append(fragment.getName()).append('\n');
            check(fragment.getDeclaredMethod("onResume").getReturnType()==void.class,"legacy settings resume hook "+version);
            check(fragment.getDeclaredMethod("onPause").getReturnType()==void.class,"legacy settings pause hook "+version);
            check(fragment.getDeclaredMethod("onStop").getReturnType()==void.class,"legacy settings stop hook "+version);
            for(String operation:new String[]{"title","summary","enabled","add","find","remove","checkedSetter"}){
                Method method=(Method)field(preferences,operation).get(adapter);
                check(method!=null,"legacy settings "+operation+"="+method.getName()+" "+version);
            }
            return;
        }
        Class<?> compose=Class.forName("com.apple.android.music.settings2.fragment.SettingsFragment",false,cl);
        check(Arrays.stream(compose.getDeclaredMethods()).anyMatch(m->m.getName().equals("PageContent")
              &&m.getReturnType()==void.class&&m.getParameterCount()==2),"Compose page hook "+version);
        Class<?> model=Class.forName("com.apple.android.music.settings2.model.SettingsViewModel",false,cl);
        check(Arrays.stream(model.getDeclaredMethods()).anyMatch(m->m.getName().equals("getPreferenceItems")
              &&List.class.isAssignableFrom(m.getReturnType())&&m.getParameterCount()>=20
              &&m.getParameterTypes()[0]==boolean.class),"Compose preference model hook "+version);
        Class<?> adapter=moduleClass("AppleSettings700$Adapter");
        Object instance=constructor(adapter,moduleClass("AppleMusic7Release"),ClassLoader.class).newInstance(release(version,code),cl);
        check(field(adapter,"usbAutoEnabled").get(instance)!=null,"real Compose state ABI for the USB switch "+version);
        Method decorate=adapter.getDeclaredMethod("decorate",Object.class,Object.class);
        decorate.setAccessible(true);
        Object owner=new Object(),existing=new Object();
        List<?> original=Collections.singletonList(existing);
        List<?> updated=(List<?>)decorate.invoke(instance,original,owner);
        check(updated.size()==2&&updated.get(0)==existing,"real Compose category built without replacing host rows "+version);
        List<?> rows=null;
        for(Field member:updated.get(1).getClass().getDeclaredFields()){
            if(!Modifier.isStatic(member.getModifiers())&&List.class.isAssignableFrom(member.getType())){
                member.setAccessible(true);
                rows=(List<?>)member.get(updated.get(1));
                break;
            }
        }
        check(rows!=null&&rows.size()==10&&((Class<?>)field(adapter,"toggle").get(instance)).isInstance(rows.get(0)),
              "Compose builds native USB switch and nine settings rows "+version);
        check(decorate.invoke(instance,updated,owner)==updated,"Compose settings insertion remains idempotent "+version);
    }
    private Resources archiveResources(File file)throws Exception{
        ApplicationInfo info=new ApplicationInfo();
        info.packageName="com.apple.android.music";
        info.sourceDir=info.publicSourceDir=file.getAbsolutePath();
        return getTargetContext().getPackageManager().getResourcesForApplication(info);
    }
    private void settingsWidget(ClassLoader cl,File file,String version)throws Exception{
        Resources resources=archiveResources(file);
        String pkg="com.apple.android.music";
        int theme=resources.getIdentifier("AppTheme","style",pkg);
        Context context=new ContextThemeWrapper(getTargetContext(),theme){
            @Override public Resources getResources(){return resources;}
            @Override public ClassLoader getClassLoader(){return cl;}
        };
        AtomicReference<Exception> error=new AtomicReference<>();
        runOnMainSync(()->{
            try{
                Class<?> adapter=moduleClass("ApplePreferences");
                Object api=constructor(adapter,ClassLoader.class).newInstance(cl);
                Class<?> pref=(Class<?>)field(adapter,"preference").get(api),screen=(Class<?>)field(adapter,"screen").get(api),
                    managerType=(Class<?>)field(adapter,"manager").get(api);
                Object manager=constructor(managerType,Context.class).newInstance(context);
                Object root=constructor(screen,Context.class,AttributeSet.class).newInstance(context,null);
                instanceField(pref,managerType).set(root,manager);
                instanceField(managerType,screen).set(manager,root);
                Class<?> fragmentType=(Class<?>)method(adapter,"settingsFragment").invoke(api);
                Object fragment=constructor(fragmentType).newInstance();
                instanceField(fragmentType,managerType).set(fragment,manager);
                check(method(adapter,"root",Object.class).invoke(api,fragment)==root,"find real host preference screen "+version);
                Method add=(Method)field(adapter,"add").get(api),find=(Method)field(adapter,"find").get(api);
                Object sound=soundCheckTemplate(cl,context,resources,pkg);
                check(sound!=null,"real host XML Sound Check row "+version);
                int key=resources.getIdentifier("KEY_SOUND_CHECK","string",pkg);
                check(!Boolean.FALSE.equals(add.invoke(root,sound))
                      &&find.invoke(root,resources.getString(key))==sound,"add host XML Sound Check row "+version);
                String persistenceCheck;
                switch(((Method)field(adapter,"enabled").get(api)).getName()){
                    case "N": persistenceCheck="W"; break;
                    case "L": persistenceCheck="U"; break;
                    case "H": persistenceCheck="O"; break;
                    default: persistenceCheck="N"; break;
                }
                Method shouldPersist=method(pref,persistenceCheck);
                boolean hostPersistence=(Boolean)shouldPersist.invoke(sound);
                Class<?> pageType=moduleClass("AppleSettings$Page");
                Object page=constructor(pageType,Activity.class,adapter,Object.class).newInstance(null,api,root);
                String category="cn.cxits.amenhancer.settings";
                Object usb=find.invoke(root,category+".usb");
                check(usb!=null&&((Class<?>)field(adapter,"twoState").get(api)).isInstance(usb),"real native two-state USB row "+version);
                check(usb.getClass()==sound.getClass(),"USB row uses host Sound Check widget class "+version);
                for(String name:new String[]{"rowLayout","widgetLayout"}){
                    Field layout=(Field)field(adapter,name).get(api);
                    check(layout.getInt(usb)==layout.getInt(sound),"USB row copies "+name+" "+version);
                }
                check(!((Boolean)shouldPersist.invoke(usb))&&hostPersistence==(Boolean)shouldPersist.invoke(sound),
                      "USB switch uses broker state and leaves host preference persistence intact "+version);
                method(adapter,"checked",Object.class,boolean.class).invoke(api,usb,true);
                for(String suffix:new String[]{"device","quality","formats","contentLanguages","logs","checkUpdate",
                          "projectGithub","authorGithub","blog"})
                    check(find.invoke(root,category+"."+suffix)!=null,"native settings row "+suffix+" "+version);
                check(find.invoke(root,category+".releaseGithub")==null,"only one project repository row "+version);
                check(find.invoke(root,category+".installUpdate")==null,"one update entry opens the check dialog "+version);
                method(pageType,"close").invoke(page);
                check(find.invoke(root,category)==null,"native settings page removes its own category "+version);
            }catch(Exception failure){error.set(failure);}
            catch(LinkageError|AssertionError failure){error.set(new Exception(failure));}
        });
        if(error.get()!=null)throw error.get();
    }
    private Object soundCheckTemplate(ClassLoader cl,Context context,Resources resources,String pkg)throws Exception{
        int key=resources.getIdentifier("KEY_SOUND_CHECK","string",pkg);
        if(key==0)return null;
        int settings=resources.getIdentifier("settings_preference","xml",pkg);
        try(XmlResourceParser xml=resources.getXml(settings)){
            while(xml.next()!=XmlPullParser.END_DOCUMENT){
                if(xml.getEventType()!=XmlPullParser.START_TAG)continue;
                for(int index=0;index<xml.getAttributeCount();index++){
                    if("key".equals(xml.getAttributeName(index))&&xml.getAttributeResourceValue(index,0)==key){
                        String tag=xml.getName();
                        Class<?> type=Class.forName(tag.contains(".")?tag:"androidx.preference."+tag,false,cl);
                        return constructor(type,Context.class,AttributeSet.class).newInstance(context,Xml.asAttributeSet(xml));
                    }
                }
            }
        }
        throw new IllegalStateException("Host XML Sound Check row unavailable");
    }
    private void catalogModel(ClassLoader cl,String version)throws Exception{
        Class<?> builder=Class.forName("com.apple.android.music.mediaapi.repository.cmd.MediaApiQueryCmd$Builder",false,cl);
        Class<?> model=Class.forName("com.apple.android.music.mediaapi.models.MediaEntity",false,cl);
        check(model.getMethod("getHref").getReturnType()==String.class,"catalog model exposes its API href "+version);
        check(builder.getDeclaredField("url").getType()==String.class&&Map.class.isAssignableFrom(builder.getDeclaredField("urlQueryParams").getType())
              &&builder.getDeclaredField("mediaEntity").getType()==model,"catalog query command model ABI "+version);
        check(builder.getDeclaredMethod("build").getReturnType().getName().equals("com.apple.android.music.mediaapi.repository.cmd.MediaApiQueryCmd"),
              "catalog builder return ABI "+version);
    }
    private Object release(String version,long code)throws Exception{
        Object profile=invoke(moduleClass("AppleMusic7Release"),"match",new Class<?>[]{String.class,long.class},version,code);
        if(profile==null)throw new IllegalStateException("Missing modern host profile: "+version+"/"+code);
        return profile;
    }
    private void lyrics(ClassLoader cl,String version,long code,boolean legacy)throws Exception{
        constructor(moduleClass("ContentLanguageLyricsNative"),ClassLoader.class).newInstance(cl);
        Class<?> model=Class.forName("com.apple.android.music.player.viewmodel.PlayerLyricsViewModel",false,cl);
        check(model.getDeclaredField("currentSystemLyricsLanguage").getType()==String.class
              &&model.getDeclaredMethod("getCurrentSystemLyricsLanguage").getReturnType()==String.class
              &&model.getDeclaredMethod("setCurrentSystemLyricsLanguage",String.class).getReturnType()==void.class,
              "official lyric-language field and accessors "+version);
        if(!legacy){
            Object profile=release(version,code);
            Class<?> profileType=profile.getClass();
            Object facts=invoke(moduleClass("AppleMusic700Abi"),"probe",new Class<?>[]{profileType,ClassLoader.class},profile,cl);
            check(field(facts.getClass(),"lyricsCore").getBoolean(facts)&&field(facts.getClass(),"lyricsFragment").getBoolean(facts)
                  &&!field(facts.getClass(),"oldMenu").getBoolean(facts),
                  "Compose-era native lyric and fragment contracts "+version);
            String prefix="com.apple.android.music.player.fragment.";
            Class<?> fragment=Class.forName(prefix+"PlayerLyricsViewFragment",false,cl);
            Class<?> binding=field(fragment,(String)field(profileType,"viewBinding").get(profile)).getType();
            Field picker=field(binding,(String)field(profileType,"pickerView").get(profile));
            check(android.view.View.class.isAssignableFrom(picker.getType()),"native lyric source picker "+version);
            Class<?> click=Class.forName(prefix+field(profileType,"menuClick").get(profile),false,cl);
            check(field(click,"a").getType()==fragment&&method(click,"onClick",android.view.View.class).getReturnType()==void.class,
                  "native lyric menu callback "+version);
            Class<?> translation=Class.forName("com.apple.android.music.navigation.deeplink."
                  +field(profileType,"translationClick").get(profile),false,cl);
            Class<?> pronunciation=Class.forName(prefix+field(profileType,"pronunciationClick").get(profile),false,cl);
            for(Class<?> toggle:new Class<?>[]{translation,pronunciation}){
                constructor(toggle,fragment,android.widget.PopupWindow.class);
                check(method(toggle,"invoke",Object.class).getReturnType()==Object.class,
                      "native lyric toggle callback "+version);
            }
        }else{
            Class<?> fragment=Class.forName("com.apple.android.music.player.fragment.PlayerLyricsViewFragment",false,cl);
            Class<?> ptr=Class.forName("com.apple.android.music.ttml.javanative.model.SongInfo$SongInfoPtr",false,cl);
            check(fragment.getDeclaredMethod("R2",ptr).getReturnType()==void.class
                  &&fragment.getDeclaredMethod("F2",ptr).getReturnType()==boolean.class
                  &&fragment.getDeclaredMethod("G2",ptr).getReturnType()==boolean.class,
                  "legacy native lyric fragment methods "+version);
        }
    }
    private void pronunciationLayout(ClassLoader cl,File file,String version,long code)throws Exception{
        Method bind=(Method)invoke(moduleClass("ContentLanguageLyricsLayoutHooks"),"wordBinder",
            new Class<?>[]{String.class,long.class,ClassLoader.class},version,code,cl);
        check(bind!=null,"audited karaoke binder "+version);
        check(bind.getParameterTypes()[2].getMethod("getAlignItems").getReturnType()==int.class,
              "host Flexbox container alignment "+version);
        Class<?> params=Class.forName("com.google.android.flexbox.FlexboxLayout$a",false,cl);
        check(params.getDeclaredField("d").getType()==int.class,"host Flexbox child alignment "+version);
        Resources resources=archiveResources(file);
        for(String id:new String[]{"lyrics_pronunciation_vertical_container","lyrics_no_break_container","song_lyrics_word","song_lyrics_bg_word"})
            check(resources.getIdentifier(id,"id","com.apple.android.music")!=0,"real karaoke resource "+id+" "+version);
    }
    private void catalogClient(ClassLoader cl,String version,long code)throws Exception{
        constructor(moduleClass("ContentLanguage700CatalogSource"),moduleClass("AppleMusic7Release"),ClassLoader.class)
            .newInstance(release(version,code),cl);
        check(true,"version-specific authorized catalog client contract "+version);
    }
    private void catalogDisplay(ClassLoader cl,String version,long code)throws Exception{
        // Instrumentation supplies the recording Xposed API to the installed module.
        Class<?> display=moduleClass("ContentLanguage700DisplayHooks");
        Object profile=release(version,code);
        Object adapter=constructor(display,profile.getClass(),ClassLoader.class).newInstance(profile,cl);
        XposedBridge.registered.clear();
        check((Boolean)method(display,"install").invoke(adapter),"catalog display hooks resolve against the real APK "+version);
        check(field(display,"failures").getInt(adapter)==0&&!XposedBridge.registered.isEmpty(),
            "all catalog display surfaces resolved "+version+" ("+XposedBridge.registered.size()+" registrations)");
    }
    private void legacyCatalogSource(ClassLoader cl,String version)throws Exception{
        Class<?> source=moduleClass("ContentLanguageHostSource");
        Object[] profiles=(Object[])field(source,"PROFILES").get(null);
        Method preflight=method(source,"profileOwner",ClassLoader.class,moduleClass("ContentLanguageHostSource$Profile"));
        for(Object candidate:profiles){
            try{
                Class<?> owner=(Class<?>)preflight.invoke(null,cl,candidate);
                check(owner!=null,"legacy catalog and inventory profile "+owner.getName()+" "+version);
                return;
            }catch(InvocationTargetException failure){
                Throwable cause=failure.getCause();
                if(!(cause instanceof ReflectiveOperationException)&&!(cause instanceof LinkageError))throw failure;
            }
        }
        throw new NoSuchMethodException("No compatible catalog and native inventory profile for "+version);
    }
    public void onStart(){
        Bundle result=new Bundle();try{
            Context c=getTargetContext();check(c.getPackageName().equals("cn.cxits.amenhancer"),"instrumentation target package");
            Bundle status=c.getContentResolver().call(android.net.Uri.parse("content://cn.cxits.amenhancer.config/control"),"read",null,null);check(status!=null,"same-UID provider config read");
            check(!status.getBoolean("armed"),"default output is disarmed");
            ActivityInfo receiver=c.getPackageManager().getReceiverInfo(new ComponentName(c,"cn.cxits.amenhancer.UsbPermissionReceiver"),0);check(!receiver.exported,"USB callback receiver is non-exported");
            permission(false);permission(true);
            ClassLoader loader=c.getClassLoader();Class<?> runtime=Class.forName("cn.cxits.amenhancer.HostRuntime",true,loader);Field context=runtime.getDeclaredField("context");context.setAccessible(true);context.set(null,c);Field path=runtime.getDeclaredField("moduleApk");path.setAccessible(true);path.set(null,c.getApplicationInfo().sourceDir);
            invoke(runtime,"loadNative",new Class<?>[0]);check(true,"real native library dlopen from aligned APK");
            Class<?> nativeClass=Class.forName("cn.cxits.amenhancer.NativeUsb",true,loader);
            check(((Long)invoke(nativeClass,"nativeOpen",new Class<?>[]{int.class,int.class,int.class,int.class,int.class},-1,44100,2,16,2))==0,"native invalid-FD fail closed");
            check(!((Boolean)invoke(nativeClass,"nativeHealthy",new Class<?>[]{long.class},0L)),"native invalid-handle health false");
            check(invoke(nativeClass,"nativeFormat",new Class<?>[]{long.class},0L)==null,"native invalid-handle format null");
            check(!((Boolean)invoke(nativeClass,"nativeExactFormat",new Class<?>[]{long.class,int.class,int.class,int.class},0L,44100,2,2)),"native exact-format rejects missing device");
            check(((Integer)invoke(nativeClass,"nativeWritePlayerPcm",new Class<?>[]{long.class,ByteBuffer.class,int.class,int.class,float.class},0L,ByteBuffer.allocateDirect(16),0,16,1f))==-1,"native PCM rejects missing device");
            invoke(nativeClass,"nativeClose",new Class<?>[]{long.class},0L);check(true,"native invalid close safe");
            check(!((Boolean)invoke(nativeClass,"nativeSetPlayerVolume",new Class<?>[]{long.class,float.class},0L,.5f)),"missing device never accepts a volume command");
            check(invoke(nativeClass,"nativeOutputStats",new Class<?>[]{long.class},0L)==null,"missing device never fabricates completion counters");
            check(invoke(nativeClass,"nativeReadHardwareState",new Class<?>[]{long.class},0L)==null,"hardware state is absent without a live DAC");
            String versions=args==null?null:args.getString("versions");
            if(versions!=null)for(String v:versions.split(","))section(v,"apk",()->classload(v));
            java.security.MessageDigest digest=java.security.MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(c.getApplicationInfo().sourceDir)){byte[] chunk=new byte[65536];int n;while((n=in.read(chunk))!=-1)digest.update(chunk,0,n);}StringBuilder sha=new StringBuilder();for(byte x:digest.digest())sha.append(String.format(java.util.Locale.ROOT,"%02x",x&255));
            result.putString("stream",report.toString()+"\nANDROID_CHECKS_PASSED="+count+"\nANDROID_ABI_SECTIONS_FAILED="+failedSections
                +"\nTESTED_APK_SHA256="+sha
                +"\nTESTED_APK_BUILD_STAMP="+field(moduleClass("BuildStamp"),"ID").get(null)
                +"\nActual USB playback NOT tested.\n");
            finish(failedSections==0?Activity.RESULT_OK:1,result);
        }catch(Throwable e){StringWriter sw=new StringWriter();e.printStackTrace(new PrintWriter(sw));result.putString("stream",report+"\nFAILED\n"+sw);finish(1,result);}
    }
}
