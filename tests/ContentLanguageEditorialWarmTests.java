package cn.cxits.amenhancer;
import java.lang.reflect.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import fixture.*;
import org.json.*;

/** Production HostSource, synthetic official capability documents only. */
public final class ContentLanguageEditorialWarmTests {
    static int checks;
    static void check(boolean value,String reason){checks++;if(!value)throw new AssertionError(reason);}
    static void set(String key,Object value)throws Exception{Field f=ContentLanguageHostSource.class.getDeclaredField(key);f.setAccessible(true);f.set(null,value);}
    static ContentLanguageHostSource setup(){
        Server.requests=Server.typedRequests=0;Server.raw.clear();Server.typed.clear();Server.onRead=null;Server.onTyped=null;
        ContentLanguageRequestHooks.reset();ContentLanguageRuntime.generation++;ContentLanguageRuntime.current=true;
        com.apple.android.music.storeapi.model.Account.dsid=101;com.apple.android.music.storeapi.model.Account.sf="us";
        ContentLanguageInventoryFixtureTests.capability("us","en-US","en-US","es-MX");
        ContentLanguageInventoryFixtureTests.capability("cn","zh-Hans-CN","zh-Hans-CN","en-GB");
        return new ContentLanguageHostSource(ContentLanguageEditorialWarmTests.class.getClassLoader(),"synthetic-editorial-warm-salt");
    }
    static boolean warm(ContentLanguageHostSource source,String region,BooleanSupplier allowed)throws Exception {
        try{
            Method m=ContentLanguageHostSource.class.getDeclaredMethod("warmEditorialCapabilities",String.class,BooleanSupplier.class);
            m.setAccessible(true);return (Boolean)m.invoke(source,region,allowed);
        }catch(NoSuchMethodException oldImplementation){return false;}
        catch(InvocationTargetException failure){Throwable cause=failure.getCause();if(cause instanceof Exception)throw (Exception)cause;throw failure;}
    }
    public static void main(String[] args)throws Exception {
        Field profiles=ContentLanguageHostSource.class.getDeclaredField("PROFILES");profiles.setAccessible(true);
        set("profile",((Object[])profiles.get(null))[0]);set("api",new s8.F());set("accountHooksReady",true);
        ContentLanguageHostSource source=setup();
        check(warm(source,"cn",()->true),"selected editorial region must publish official capability without a metadata rebuild");
        check(Server.requests==2&&Server.typedRequests==0,"only original and target storefront capability documents are read");
        check(ContentLanguageRequestHooks.ordinaryPublications==1&&ContentLanguageRequestHooks.editorialPublications==1,"both capability publishers receive one validated document");
        check(ContentLanguageRequestHooks.confirmedStorefront.equals("us")&&ContentLanguageRequestHooks.publishedAccountStorefront.equals("us"),"target display region never becomes the confirmed subscription region");
        check(ContentLanguageRequestHooks.publishedTarget.equals("cn")&&ContentLanguageRequestHooks.publishedDefault.equals("zh-Hans-CN"),"target default comes from the official response");
        check(ContentLanguageRequestHooks.publishedSupported.contains("en-GB")&&ContentLanguageRequestHooks.publishedSupported.size()==2,"all and only official supported tags are published");
        check(ContentLanguageRequestHooks.publishedAccount.equals(source.accountNamespace()),"publication carries the verified salted account namespace");
        check(com.apple.android.music.storeapi.model.Account.sf.equals("us")&&com.apple.android.music.storeapi.model.Account.dsid==101,"warming never mutates host account properties");
        check(warm(source,"cn",()->true)&&Server.requests==2,"non-forced warm reuses the existing bounded capability cache");
        check(warm(source,"",()->true)&&Server.requests==2&&ContentLanguageRequestHooks.publishedTarget.equals("us")
            &&ContentLanguageRequestHooks.publishedDefault.equals("en-US"),"account-following warm uses its actual official default and one shared document");

        source=setup();check(!warm(source,"cn",()->false)&&Server.requests==0,"disallowed network performs no read or publication");
        try{warm(source,"invalid",()->true);throw new AssertionError("invalid region admitted");}catch(IllegalArgumentException expected){checks++;}
        check(Server.requests==0,"unsupported configured region cannot reach an endpoint");
        source=setup();AtomicBoolean network=new AtomicBoolean(true);Server.onRead=()->network.set(false);
        check(!warm(source,"cn",network::get)&&Server.requests==1,"network withdrawal stops before the next document");
        check(ContentLanguageRequestHooks.ordinaryPublications==0&&ContentLanguageRequestHooks.editorialPublications==0,"partial capability reads publish no target or original snapshot");
        source=setup();Server.onRead=()->ContentLanguageRuntime.generation++;
        try{warm(source,"cn",()->true);throw new AssertionError("old policy published");}catch(CancellationException expected){checks++;}
        check(ContentLanguageRequestHooks.ordinaryPublications==0&&ContentLanguageRequestHooks.editorialPublications==0,"late policy result is rejected before publication");
        source=setup();Server.onRead=()->com.apple.android.music.storeapi.model.Account.dsid++;
        try{warm(source,"cn",()->true);throw new AssertionError("old account published");}catch(ContentLanguageHostSource.AccountChangedException expected){checks++;}
        check(ContentLanguageRequestHooks.ordinaryPublications==0&&ContentLanguageRequestHooks.editorialPublications==0,"changed account namespace cannot publish old capabilities");

        source=setup();Server.raw.put(ContentLanguageSourcePolicy.rawReadUrl("/v1/storefronts/cn"),"ERROR handling raw request code: 401");
        try{warm(source,"cn",()->true);throw new AssertionError("authorization failure swallowed");}catch(ContentLanguageHostSource.AuthorizationRequiredException expected){checks++;}
        check(ContentLanguageRequestHooks.ordinaryPublications==0&&ContentLanguageRequestHooks.editorialPublications==0,"target authorization failure does not publish a partial selection");
        source=setup();ContentLanguageInventoryFixtureTests.capability("cn","fr-FR","zh-Hans-CN");
        try{warm(source,"cn",()->true);throw new AssertionError("fabricated default accepted");}catch(ContentLanguageHostSource.CapabilityUnavailableException expected){checks++;}
        check(ContentLanguageRequestHooks.editorialPublications==0,"unsupported default language remains unavailable rather than guessed");
        source=setup();ContentLanguageRequestHooks.rejectOrigin=true;
        check(!warm(source,"cn",()->true)&&ContentLanguageRequestHooks.editorialPublications==0,"rejected account capability epoch prevents target publication");
        source=setup();check(warm(source,"",()->true),"prime only original account capabilities");
        ContentLanguageRequestHooks.ordinaryPublications=ContentLanguageRequestHooks.editorialPublications=0;
        Server.onRead=ContentLanguageRequestHooks::invalidateCapabilities;
        check(!warm(source,"cn",()->true)&&ContentLanguageRequestHooks.ordinaryPublications==0&&ContentLanguageRequestHooks.editorialPublications==0,"late request-capability epoch rejects both publications");
        source=setup();ContentLanguageInventoryFixtureTests.capability("jp","ja-JP","ja-JP","en-US");
        check(warm(source,"jp",()->true)&&ContentLanguageRequestHooks.publishedDefault.equals("ja-JP"),"another region keeps its independently returned official default");
        source=setup();AtomicBoolean finalPermission=new AtomicBoolean(true);
        ContentLanguageRequestHooks.onOriginPublish=()->finalPermission.set(false);
        check(!warm(source,"cn",finalPermission::get)&&ContentLanguageRequestHooks.ordinaryPublications==1
            &&ContentLanguageRequestHooks.editorialPublications==0,"final target publication rechecks permission after original publication");
        source=setup();ContentLanguageRequestHooks.rejectEditorial=true;
        check(!warm(source,"cn",()->true)&&ContentLanguageRequestHooks.editorialPublications==0,"target publisher rejection is returned to the optional caller");
        System.out.println("Editorial capability warm: "+checks+" actual HostSource assertions; synthetic documents only; no device acceptance");
    }
}
