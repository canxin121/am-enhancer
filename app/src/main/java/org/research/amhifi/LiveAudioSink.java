package org.research.amhifi;
import java.lang.reflect.*;
import java.nio.ByteBuffer;
import java.util.*;
/** Always installed. Ordinary output is delegated untouched until an explicit, authorized USB route change. */
final class LiveAudioSink implements InvocationHandler {
    interface Factory {Object create()throws Exception;}
    private final Object renderer,ordinary;private final Class<?> iface;private final Factory factory;
    private Object current;private boolean usb,playing,held,seenPcm;private long revision=-1;
    private Object[] configuration;private final LinkedHashMap<String,Saved> setters=new LinkedHashMap<>();
    private static final class Saved {final Method method;final Object[] args;Saved(Method m,Object[] a){method=m;args=a;}}
    private LiveAudioSink(Object renderer,Object ordinary,Class<?> iface,Factory factory){this.renderer=renderer;this.ordinary=ordinary;this.current=ordinary;this.iface=iface;this.factory=factory;}
    static Object create(Object renderer,Object ordinary,Class<?> iface)throws Exception{
        AppleSinkAdapter.validate(iface);LiveAudioSink route=new LiveAudioSink(renderer,ordinary,iface,()->AppleSinkAdapter.create(renderer,iface));
        return MemoryBridge.create(route,iface.getClassLoader());
    }
    static Object createForTest(Object renderer,Object ordinary,Class<?> iface,Factory factory)throws Exception{AppleSinkAdapter.validate(iface);return MemoryBridge.create(new LiveAudioSink(renderer,ordinary,iface,factory),iface.getClassLoader());}
    private Object invokeTarget(Object target,Method m,Object[] args)throws Throwable{try{return m.invoke(target,args);}catch(InvocationTargetException e){throw e.getCause();}}
    private void method(Object target,String name)throws Throwable{invokeTarget(target,iface.getMethod(name),new Object[0]);}
    private static Object[] copy(Object[] args){Object[] a=args==null?new Object[0]:args.clone();for(int i=0;i<a.length;i++)if(a[i] instanceof int[])a[i]=((int[])a[i]).clone();return a;}
    private void transition(LiveRouteState.State desired,String method)throws Throwable{
        if(usb==desired.usb&&(!usb||revision==desired.revision)){revision=desired.revision;return;}
        // Close old output on the SAME renderer thread before preparing the replacement. Never overlap routes.
        method(current,"pause");method(current,"reset");
        boolean previousUsb=usb;current=desired.usb?factory.create():ordinary;usb=desired.usb;revision=desired.revision;held=previousUsb&&!usb&&!"play".equals(method);
        if(usb)HostRuntime.strictAdapterReady=true;
        else HostRuntime.strictAdapterReady=false; // Ordinary audio is restored only after the old USB transport was closed.
        for(Saved saved:setters.values())invokeTarget(current,saved.method,copy(saved.args));
        if(configuration!=null&&!"configure".equals(method)){
            Object[] config=copy(configuration);
            if(seenPcm)config[5]=0; // A mid-stream route switch must not trim encoder delay a second time.
            invokeTarget(current,iface.getMethod("configure",int.class,int.class,int.class,int.class,int[].class,int.class,int.class),config);
        }
        if(playing&&!held&&!"play".equals(method)&&!"pause".equals(method)&&!"reset".equals(method))method(current,"play");
        HostRuntime.report("实时输出切换完成："+(usb?"USB 独占":"普通输出已恢复，保持暂停")+"；无需重启 Apple Music。");
        HostRuntime.log("LIVE_ROUTE_APPLIED","usb="+usb+" revision="+revision+" renderThread="+Thread.currentThread().getName()+" held="+held);
    }
    public synchronized Object invoke(Object proxy,Method m,Object[] arguments)throws Throwable{
        String name=m.getName();Object[] args=arguments==null?new Object[0]:arguments;
        if(m.getDeclaringClass()==Object.class){if(name.equals("toString"))return "AMHiFi live AudioSink router";if(name.equals("hashCode"))return System.identityHashCode(proxy);if(name.equals("equals"))return proxy==args[0];}
        if(name.equals("configure")){configuration=copy(args);seenPcm=false;}
        if(name.startsWith("set")||name.equals("disableTunneling")||name.equals("enableTunnelingV21"))setters.put(name,new Saved(m,copy(args)));
        if(name.equals("play")){playing=true;held=false;}else if(name.equals("pause"))playing=false;
        LiveRouteState.State desired=LiveRouteState.get();
        boolean boundary=name.equals("configure")||name.equals("play")||name.equals("pause")||name.equals("flush")||name.equals("reset")||name.equals("handleBuffer")||name.equals("playToEndOfStream");
        if(name.equals("handleBuffer")&&!usb&&desired.usb&&((ByteBuffer)args[0]).position()!=0)boundary=false; // Complete an ordinary partial buffer before switching.
        if(boundary&&!PlaybackSafety.blocked()){
            try{transition(desired,name);}catch(Throwable failure){PlaybackSafety.trip("live_route_switch",failure,"requestedUsb="+desired.usb+" method="+name);return stopped(name,args);}
        }
        if(PlaybackSafety.blocked()||held){
            if(name.equals("pause")||name.equals("reset"))try{method(current,name);}catch(Throwable ignored){}
            return stopped(name,args);
        }
        Object result=invokeTarget(current,m,args);
        if(name.equals("handleBuffer")&&((ByteBuffer)args[0]).position()>0)seenPcm=true;
        if(name.equals("reset")){configuration=null;seenPcm=false;playing=false;}
        return result;
    }
    private Object stopped(String name,Object[] args)throws Throwable{
        if(name.equals("handleBuffer")||name.equals("isEnded")||name.equals("hasPendingData"))return false;
        if(name.equals("supportsOutput"))return ((Integer)args[0]==-1||(Integer)args[0]==2)&&PcmFormat.normalize((Integer)args[1])!=0;
        if(name.equals("getCurrentPositionUs"))return Long.MIN_VALUE;
        if(name.equals("getPlaybackParameters"))return Class.forName("com.google.android.exoplayer2.PlaybackParameters",false,iface.getClassLoader()).getField("DEFAULT").get(null);
        return null;
    }
}
