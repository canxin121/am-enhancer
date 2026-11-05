package cn.cxits.amenhancer;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Bundle;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** Audited 7.0.0/1614 request-side localization. Never changes Apple account
 * storefront, cookies, media library state, DRM/playback or personalized URLs.
 * Do not mount legacy 6.5.3 MediaApi/metadata hooks on 7.0.
 *
 * Critical 7.0 DEX facts:
 *  - MediaApiQueryCmd.Builder.build and withUrlQueryParams(Map) construct the
 *    catalog request source namespace.
 *  - w9.Q.q0(Map) copies the outgoing query and then overwrites l with the
 *    device's default Locale. Preserve the explicitly selected language on
 *    this final assembler without changing unrelated Map entries.
 */
final class ContentLanguage700RequestHooks {
    private static final String BUILDER="com.apple.android.music.mediaapi.repository.cmd.MediaApiQueryCmd$Builder";
    private static final String FINALIZER="w9.Q";
    private static final AtomicLong prepared=new AtomicLong(),localized=new AtomicLong(),regions=new AtomicLong(),
        skipped=new AtomicLong(),builderSeen=new AtomicLong(),finalizerSeen=new AtomicLong();
    private static volatile boolean installed;
    private static volatile ContentLanguage700CatalogPolicy.Selection selected=
        new ContentLanguage700CatalogPolicy.Selection("","",0);
    private ContentLanguage700RequestHooks(){}

    static synchronized void onConfig(Bundle state){
        if(state==null)return;
        Bundle b=state.getBundle("contentLanguages");
        if(b==null)return;
        String manual=b.containsKey("contentLanguage")
            ?b.getString("contentLanguage",""):b.getString("catalogLanguage","");
        String language=ContentLanguagePreferences.safe(manual);
        String editorial=ContentLanguagePreferences.safeEditorialStorefront(
            b.getString("editorialStorefront",""));
        long revision=b.getLong("revision",0);
        if(revision<selected.revision)return;
        ContentLanguage700CatalogPolicy.Selection previous=selected;
        selected=new ContentLanguage700CatalogPolicy.Selection(language,editorial,revision);
        if(installed&&(!previous.language.equals(language)
                ||!previous.editorialStorefront.equals(editorial)
                ||previous.revision!=revision))
            HostRuntime.log("CONTENT_700_POLICY_UPDATED","explicit_language="+!language.isEmpty()
                +" editorial_selected="+!editorial.isEmpty()
                +" revision_changed="+(revision!=previous.revision));
    }

    static synchronized void install(Context context,ClassLoader loader)throws Exception{
        if(installed||context==null||loader==null||!HostApp.PACKAGE.equals(context.getPackageName()))return;
        PackageInfo p=context.getPackageManager().getPackageInfo(HostApp.PACKAGE,0);
        if(!AppleMusic700Abi.isExact700(p.versionName,p.getLongVersionCode()))return;
        Class<?> builder=Class.forName(BUILDER,false,loader);
        Method build=builder.getDeclaredMethod("build"),params=builder.getDeclaredMethod("withUrlQueryParams",Map.class),
            withPath=builder.getDeclaredMethod("withPath",String.class);
        Field sources=field(builder,"sources",Set.class),offline=field(builder,"offlineMode",boolean.class),
            entity=fieldAny(builder,"mediaEntity"),path=field(builder,"path",String.class),
            url=field(builder,"url",String.class),query=field(builder,"urlQueryParams",Map.class);
        if(!build.getReturnType().getName().equals("com.apple.android.music.mediaapi.repository.cmd.MediaApiQueryCmd")
                ||params.getReturnType()!=builder||withPath.getReturnType()!=builder)
            throw new NoSuchMethodException("7.0 catalog command ABI mismatch");
        Class<?> backend=Class.forName(FINALIZER,false,loader);
        Method finalizer=backend.getDeclaredMethod("q0",Map.class);
        if(!Modifier.isStatic(finalizer.getModifiers())||finalizer.getReturnType()!=LinkedHashMap.class)
            throw new NoSuchMethodException("7.0 network locale finalizer ABI mismatch");
        // All reflection ABI checks complete before installing either hook.
        XposedBridge.hookMethod(build,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam q){
                if(q.hasThrowable())return;
                ContentLanguage700CatalogPolicy.Selection setting=selected;
                long calls=builderSeen.incrementAndGet();
                if(calls<=6)HostRuntime.log("CONTENT_700_BUILDER_SEEN",
                    "has_explicit_language="+!setting.language.isEmpty()
                    +" has_editorial_selection="+!setting.editorialStorefront.isEmpty());
                if(setting.language.isEmpty()&&setting.editorialStorefront.isEmpty())return;
                try{
                    Object b=q.thisObject,e=entity.get(b);
                    ContentLanguage700CatalogPolicy.Decision plan=ContentLanguage700CatalogPolicy.choose(
                        setting,(Set<?>)sources.get(b),(Boolean)offline.get(b),
                        e==null?"":e.getClass().getName(),(String)path.get(b),
                        (String)url.get(b),(Map<?,?>)query.get(b));
                    if(plan==null||!plan.changed()){
                        long count=skipped.incrementAndGet();
                        if(count<=6)HostRuntime.log("CONTENT_700_QUERY_UNSCOPED",
                            "catalog_only="+ContentLanguage700CatalogPolicy.catalogOnly(
                                (Set<?>)sources.get(b),(Boolean)offline.get(b))
                            +" has_entity="+(e!=null)
                            +" entity_class="+safeEntityType(e)
                            +" has_path="+!((String)path.get(b)).isEmpty()
                            +" has_url="+(url.get(b)!=null)
                            +" selected_language="+!setting.language.isEmpty()
                            +" editorial_selected="+!setting.editorialStorefront.isEmpty());
                        return;
                    }
                    // No shared original mutable Map is touched; every
                    // candidate's own immutable query receives a fresh copy.
                    params.invoke(b,plan.query);
                    if(plan.appliedEditorialRegion)withPath.invoke(b,plan.path);
                    long count=prepared.incrementAndGet();
                    if(plan.appliedEditorialRegion)regions.incrementAndGet();
                    if(count<=4)HostRuntime.log("CONTENT_700_CATALOG_SCOPED",
                        "language="+plan.appliedLanguage+" public_editorial="+plan.appliedEditorialRegion
                        +" original_account_unchanged=true");
                }catch(Exception unsupported){
                    HostRuntime.log("CONTENT_700_CATALOG_REJECTED",unsupported.getClass().getSimpleName());
                }
            }
        });
        XposedBridge.hookMethod(finalizer,new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam q){
                ContentLanguage700CatalogPolicy.Selection setting=selected;
                long calls=finalizerSeen.incrementAndGet();
                if(calls<=6)HostRuntime.log("CONTENT_700_FINALIZER_SEEN",
                    "has_explicit_language="+!setting.language.isEmpty()
                    +" input_has_l="+(q.args!=null&&q.args.length==1&&q.args[0] instanceof Map
                       &&((Map<?,?>)q.args[0]).containsKey("l"))
                    +" input_matches_selected="+(q.args!=null&&q.args.length==1
                       &&q.args[0] instanceof Map
                       &&setting.language.equals(((Map<?,?>)q.args[0]).get("l")))
                    +" callsite="+safeFinalizerCallsite());
                if(q.hasThrowable()||q.args.length!=1||!(q.args[0] instanceof Map)
                        ||!(q.getResult() instanceof Map))return;
                Map<?,?> request=(Map<?,?>)q.args[0],output=(Map<?,?>)q.getResult();
                LinkedHashMap<String,String> mapped=ContentLanguage700CatalogPolicy.preserveExplicit(
                    request,output,setting);
                boolean searchRead=false;
                if(mapped==null&&!setting.language.isEmpty()){
                    String callsite=safeFinalizerCallsite();
                    mapped=ContentLanguage700CatalogPolicy.preservePublicSearch(
                        request,output,setting,callsite);
                    searchRead=mapped!=null;
                }
                if(mapped==null)return;
                q.setResult(mapped);
                long count=localized.incrementAndGet();
                if(count<=8)HostRuntime.log("CONTENT_700_LOCALE_FINALIZED",
                    "explicit_user_language=true copied_result=true"
                    +" audited_public_search="+searchRead
                    +" account_storefront_unchanged=true");
            }
        });
        installed=true;
        HostRuntime.log("CONTENT_700_CATALOG_HOOK_INSTALLED",
            "exact=7.0.0/1614 catalog_only=true backend_locale_boundary=true"
            +" account_or_playback_storefront_modified=false");
    }
    private static String safeEntityType(Object entity){
        if(entity==null)return "none";
        String type=entity.getClass().getName();
        String prefix="com.apple.android.music.mediaapi.models.";
        if(!type.startsWith(prefix))return "other";
        String simple=type.substring(prefix.length());
        return simple.matches("[A-Za-z0-9_$]{1,65}")?simple:"other";
    }
    private static String safeFinalizerCallsite(){
        for(StackTraceElement frame:Thread.currentThread().getStackTrace()){
            String owner=frame.getClassName();
            if(!owner.startsWith("w9.")&&!owner.startsWith("com.apple.android.music.mediaapi."))continue;
            String method=frame.getMethodName();
            if(owner.equals("w9.Q")&&method.equals("q0"))continue;
            if(owner.matches("[a-zA-Z0-9_.$]{1,80}")&&method.matches("[a-zA-Z0-9_$]{1,40}"))
                return owner+"."+method;
        }
        return "other";
    }
    private static Field field(Class<?> c,String name,Class<?> kind)throws Exception{
        Field f=c.getDeclaredField(name);
        if(Modifier.isStatic(f.getModifiers())||!kind.isAssignableFrom(f.getType()))
            throw new NoSuchFieldException(name);
        f.setAccessible(true);return f;
    }
    private static Field fieldAny(Class<?> c,String name)throws Exception{
        Field f=c.getDeclaredField(name);
        if(Modifier.isStatic(f.getModifiers()))throw new NoSuchFieldException(name);
        f.setAccessible(true);return f;
    }
}
