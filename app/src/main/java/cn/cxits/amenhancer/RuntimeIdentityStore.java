package cn.cxits.amenhancer;
import android.content.Context;import android.os.*;import java.io.*;import java.security.*;import java.util.*;
/** Bounded per-PID handshake. A normal version label cannot prove which LSPosed bytecode is executing. */
final class RuntimeIdentityStore {
    private final LinkedHashMap<Integer,Bundle> peers=new LinkedHashMap<>();private final Context context;private final DiagnosticLog log;private final String installedSha;
    RuntimeIdentityStore(Context c,DiagnosticLog l){context=c;log=l;installedSha=hash(c.getApplicationInfo().sourceDir);}
    private static String hash(String path){try{MessageDigest h=MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(path)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)h.update(b,0,n);}StringBuilder s=new StringBuilder();for(byte x:h.digest())s.append(String.format(Locale.ROOT,"%02x",x&255));return s.toString();}catch(Exception e){return "unavailable";}}
    synchronized Bundle hello(int uid,int pid,Bundle input){
        if(input==null)throw new IllegalArgumentException("Missing runtime identity");
        Bundle b=new Bundle();b.putString("buildId",LogPrivacy.clean(input.getString("buildId",""),80));b.putString("commit",LogPrivacy.clean(input.getString("commit",""),48));b.putInt("protocol",input.getInt("protocol",-1));b.putLong("buildEpoch",input.getLong("buildEpoch"));b.putString("process",LogPrivacy.clean(input.getString("process",""),100));b.putInt("pid",pid);b.putInt("uid",uid);b.putLong("seenElapsedMs",SystemClock.elapsedRealtime());
        for(String key:new String[]{"liveRouteHook","playerHook","foregroundHook","focusHook"})b.putBoolean(key,input.getBoolean(key));b.putBoolean("matchesInstalled",RuntimeIdentity.matches(b));
        Bundle f=input.getBundle("foregroundState");if(f!=null)b.putBundle("foregroundState",new Bundle(f));Bundle audio=input.getBundle("platformAudio");if(audio!=null)b.putBundle("platformAudio",new Bundle(audio));Bundle handoff=input.getBundle("outputHandoff");if(handoff!=null)b.putBundle("outputHandoff",new Bundle(handoff));Bundle route=input.getBundle("systemRoute");if(route!=null)b.putBundle("systemRoute",new Bundle(route));Bundle queue=input.getBundle("rendererQueue");if(queue!=null)b.putBundle("rendererQueue",new Bundle(queue));
        Bundle previous=peers.get(pid);boolean changed=previous==null||!previous.getString("buildId","").equals(b.getString("buildId"))||previous.getBoolean("matchesInstalled")!=b.getBoolean("matchesInstalled");
        peers.put(pid,b);while(peers.size()>8)peers.remove(peers.keySet().iterator().next());
        if(changed)log.record(b.getBoolean("matchesInstalled")?"RUNTIME_BOUND":"RUNTIME_MISMATCH","loaded="+b.getString("buildId")+" installed="+BuildStamp.ID+" protocol="+b.getInt("protocol")+" pid="+pid,"I","host",uid,pid);
        return new Bundle(b);
    }
    synchronized void noteLegacy(int uid,int pid,String event,String detail){if(peers.containsKey(pid))return;if(("HOOK_LOADED".equals(event)&&!detail.contains(" build="))||("STATUS".equals(event)&&detail.contains("SVAudioRendererV2.audioSink；"))){Bundle b=new Bundle();b.putString("buildId","legacy-unidentified");b.putInt("protocol",0);hello(uid,pid,b);}}
    synchronized void requireCurrent(int uid,int pid){
        Bundle b=peers.get(pid);
        if(b==null||!b.getBoolean("matchesInstalled")){
            if(HostApp.isPatchedHost(context)){
                throw new IllegalStateException("Apple Music 便携版与 AM Enhancer 模块版本不一致，已暂停增强功能。请点击「检查更新」将两个安装包同步更新到相同版本。");
            }
            throw new IllegalStateException("模块更新尚未加载，请重启手机一次。连接 DAC 本身不需要重启应用。");
        }
    }
    synchronized boolean current(int pid){Bundle b=peers.get(pid);return b!=null&&b.getBoolean("matchesInstalled");}
    synchronized Bundle snapshot(){Bundle b=new Bundle();b.putString("installedBuildId",BuildStamp.ID);b.putString("installedCommit",BuildStamp.COMMIT);b.putString("installedApkSha256",installedSha);b.putLong("installedBuildEpoch",BuildStamp.EPOCH);b.putInt("protocol",BuildStamp.PROTOCOL);ArrayList<Bundle> values=new ArrayList<>();for(Bundle p:peers.values())values.add(new Bundle(p));b.putParcelableArrayList("hosts",values);return b;}
}
