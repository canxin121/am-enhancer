package cn.cxits.amenhancer;
import java.util.*;
/** Synthetic request boundary and publication recorder for HostSource fixtures. */
final class ContentLanguageRequestHooks {
    static boolean observed=true,rejectOrigin,rejectEditorial;
    static long epoch=1;
    static int ordinaryPublications,editorialPublications;
    static String confirmedStorefront="",publishedAccount="",publishedAccountStorefront="",publishedTarget="",publishedDefault="";
    static Set<String> publishedSupported=Collections.emptySet();
    static Runnable onOriginPublish;
    static Scope begin(String l,String p){return new Scope(l,p);}
    static Scope beginReadOnly(String p){return new Scope("",p);}
    static void invalidateCapabilities(){epoch++;confirmedStorefront="";}
    static long capabilityEpoch(){return epoch;}
    static boolean publishCapabilities(long e,String s,Collection<String> t,long time){
        if(e!=epoch||rejectOrigin)return false;
        ordinaryPublications++;confirmedStorefront=s;
        Runnable action=onOriginPublish;if(action!=null){onOriginPublish=null;action.run();}
        return true;
    }
    static boolean publishEditorialCapabilities(long e,String account,String original,String target,Collection<String> supported,String defaultLanguage,long observedAt){
        long now=System.currentTimeMillis();
        if(e!=epoch||rejectEditorial||account==null||!account.matches("[a-f0-9]{64}")||original==null||!original.matches("[a-z]{2}")
                ||target==null||!target.matches("[a-z]{2}")||supported==null||supported.isEmpty()||supported.size()>64
                ||!supported.contains(defaultLanguage)||observedAt<=0||now<observedAt||now-observedAt>=600000)return false;
        editorialPublications++;publishedAccount=account;publishedAccountStorefront=original;
        publishedTarget=target;publishedDefault=defaultLanguage;publishedSupported=new LinkedHashSet<>(supported);
        return true;
    }
    static void reset(){
        epoch++;ordinaryPublications=editorialPublications=0;confirmedStorefront=publishedAccount=publishedAccountStorefront=publishedTarget=publishedDefault="";
        publishedSupported=Collections.emptySet();observed=true;rejectOrigin=rejectEditorial=false;onOriginPublish=null;
    }
    static final class Scope implements AutoCloseable {
        final String l,p;Scope(String l,String p){this.l=l;this.p=p;}
        Map<String,String> parameters(Map<String,String> orig){Map<String,String> r=new HashMap<>(orig);r.put("l",l);return r;}
        String requestUrl(){return p;}boolean finalObserved(){return observed;}public void close(){}
    }
}
