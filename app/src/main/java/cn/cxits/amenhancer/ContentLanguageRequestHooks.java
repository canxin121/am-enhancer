package cn.cxits.amenhancer;

import android.os.Bundle;
import java.lang.reflect.*;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.net.URI;
import java.net.URLDecoder;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** Version-verified final assembler plus cache-key accessor, never the shared Locale -> Map helper. */
final class ContentLanguageRequestHooks {
    private static final String MARKER = "__am_content_language_scope";
    private static final ConcurrentHashMap<String,Scope> scopes = new ConcurrentHashMap<>();
    private static final ThreadLocal<Observation> observing = new ThreadLocal<>();
    private static final AtomicLong rawObserved = new AtomicLong();
    private static final AtomicLong prepared = new AtomicLong(), observed = new AtomicLong(), namespaces = new AtomicLong(), rejected = new AtomicLong();
    private static volatile String language = "";
    private static volatile long policyRevision = -1;
    private static final Scope AUTO = new Scope("", "");
    private static long capabilityGeneration;
    private static String confirmedStorefront="";
    private static final long CAPABILITY_TTL=600000L;
    private static final Map<String,CapabilitySnapshot> capabilities=new HashMap<>();
    private static final ReferenceQueue<Object> commandsCollected = new ReferenceQueue<>();
    private static final Map<IdentityReference,Scope> commandSelections = new HashMap<>();
    private static final class IdentityReference extends WeakReference<Object> {
        final int identityHash;
        IdentityReference(Object value, ReferenceQueue<Object> queue) { super(value, queue); identityHash=System.identityHashCode(value); }
        public int hashCode(){return identityHash;}
        public boolean equals(Object other){return this==other || other instanceof IdentityReference && get()!=null && get()==((IdentityReference)other).get();}
    }
    private static synchronized Scope commandSelection(Object command, boolean eligible, String explicitStorefront) {
        IdentityReference dead;
        while((dead=(IdentityReference)commandsCollected.poll())!=null)commandSelections.remove(dead);
        IdentityReference probe=new IdentityReference(command,null);
        Scope value=commandSelections.get(probe);
        if(value==null){
            value=AUTO;
            if(eligible && !language.isEmpty()) {
                String storefront=explicitStorefront.isEmpty()?confirmedStorefront:explicitStorefront;
                CapabilitySnapshot capability=capabilities.get(storefront);
                long now=System.currentTimeMillis();
                if(capability!=null && now>=capability.observedAt && now-capability.observedAt<CAPABILITY_TTL) {
                    String negotiated=ContentLanguageSourcePolicy.negotiate(language,capability.supported);
                    if(!negotiated.isEmpty()) {
                        String token="policy:"+capabilityGeneration+":"+policyRevision+":"+storefront+":"+negotiated;
                        Scope existing=scopes.get(token);
                        if(existing==null) {
                            existing=new Scope(negotiated,"",token,storefront);
                            scopes.put(token,existing);
                        }
                        value=existing;
                    }
                }
            }
            commandSelections.put(new IdentityReference(command,commandsCollected),value);
        }
        return value;
    }
    private static final class CapabilitySnapshot {
        final Set<String> supported; final long observedAt;
        CapabilitySnapshot(Set<String> supported,long observedAt){this.supported=Collections.unmodifiableSet(supported);this.observedAt=observedAt;}
    }
    static synchronized long capabilityEpoch(){return capabilityGeneration;}
    static synchronized void invalidateCapabilities(){
        capabilityGeneration++;confirmedStorefront="";capabilities.clear();
        for(Scope scope:scopes.values())if(!scope.storefront.isEmpty() || scope.readUrl != null)scope.close();
    }
    static synchronized boolean publishCapabilities(long epoch,String storefront,Collection<String> supported,long observedAt){
        long now=System.currentTimeMillis();
        if(epoch!=capabilityGeneration || storefront==null || !storefront.matches("[a-z]{2}")
            || supported==null || supported.isEmpty() || supported.size()>64 || observedAt<=0 || now<observedAt || now-observedAt>=CAPABILITY_TTL)return false;
        LinkedHashSet<String> copied=new LinkedHashSet<>();
        for(String value:supported){String normalized=ContentLanguageSourcePolicy.tag(value);if(normalized.isEmpty())return false;copied.add(normalized);}
        capabilities.put(storefront,new CapabilitySnapshot(copied,observedAt));confirmedStorefront=storefront;return true;
    }
    private static volatile boolean finalReady, namespaceReady;
    private ContentLanguageRequestHooks() {}
    static synchronized void onConfig(Bundle state) {
        Bundle b = state == null ? null : state.getBundle("contentLanguages");
        if (b != null) {
            String next=ContentLanguagePreferences.safe(b.getString("catalogLanguage", ""));
            long rev=b.getLong("revision",0);
            if(!next.equals(language) || rev!=policyRevision) {
                language=next; policyRevision=rev;
            }
        }
    }
    static final class Scope implements AutoCloseable {
        final String token, language, path, storefront, readUrl;
        volatile boolean seen, closed;
        volatile String observedLanguage = "";
        Scope(String language, String path) { this(language,path,UUID.randomUUID().toString()); }
        Scope(String language,String path,String token){this(language,path,token,"");}
        Scope(String language,String path,String token,String storefront){this(language,path,token,storefront,null);}
        Scope(String language,String path,String token,String storefront,String readUrl){this.language=language;this.path=path;this.token=token;this.storefront=storefront;this.readUrl=readUrl;}
        Map<String,String> parameters(Map<String,String> original) {
            if (closed) throw new IllegalStateException("Scope closed");
            Map<String,String> copy = original == null ? new LinkedHashMap<>() : new LinkedHashMap<>(original);
            copy.put("l", language); copy.put(MARKER, token); return copy;
        }
        String requestUrl() {
            if (readUrl == null || closed) throw new IllegalStateException("Not an open read request scope");
            return readUrl + (readUrl.contains("?") ? "&" : "?") + MARKER + "=" + token;
        }
        boolean finalObserved() { return seen && !closed && (readUrl != null || language.equals(observedLanguage)); }
        public void close() { closed = true; scopes.remove(token, this); }
    }
    static Scope begin(String negotiatedTag, String expectedPath) {
        if (!finalReady) throw new IllegalStateException("Final request boundary unavailable");
        String tag = ContentLanguageRequestPolicy.supportedTag(negotiatedTag);
        if (expectedPath == null || !ContentLanguageRequestPolicy.metadataPath(expectedPath, Collections.emptyMap()))
            throw new IllegalArgumentException("Unsupported scoped content path");
        Scope scope = new Scope(tag, expectedPath); scopes.put(scope.token, scope); return scope;
    }
    /** Only a module-created, allowlisted, exact read URL may carry this one-use request scope. */
    static Scope beginReadOnly(String exactUrl) {
        if (!finalReady) throw new IllegalStateException("Final request boundary unavailable");
        String url = ContentLanguageSourcePolicy.rawReadUrl(exactUrl);
        Scope scope = new Scope("", URI.create(url).getRawPath(), UUID.randomUUID().toString(), "", url);
        scopes.put(scope.token, scope); return scope;
    }
    static Bundle diagnostics() {
        Bundle b = new Bundle(); b.putBoolean("finalReady", finalReady); b.putBoolean("namespaceReady", namespaceReady);
        b.putLong("rawObserved", rawObserved.get()); b.putLong("prepared", prepared.get()); b.putLong("observed", observed.get()); b.putLong("namespaces", namespaces.get()); b.putLong("rejected", rejected.get()); return b;
    }
    static void install(ClassLoader loader) {
        for (String[] profile : new String[][]{{"u8.k","zi","Ag.c","Di.e"},{"w8.k","Gi","Hg.c","Ki.e"}}) {
            try { installFinal(loader, profile); }
            catch (ClassNotFoundException absent) { /* Only these independently audited profiles are considered. */ }
            catch (Throwable error) { fatal(error); HostRuntime.log("CONTENT_FINAL_BOUNDARY_UNAVAILABLE", error.getClass().getSimpleName()); }
        }
        try { installNamespace(loader); }
        catch (Throwable error) { fatal(error); HostRuntime.log("CONTENT_CACHE_NAMESPACE_UNAVAILABLE", error.getClass().getSimpleName()); }
    }
    private static final class Observation {
        final Scope scope; final String language, path;
        Observation(Scope scope, String language, String path) { this.scope=scope; this.language=language; this.path=path; }
    }
    private static void installFinal(ClassLoader loader, String[] profile) throws Exception {
        Class<?> owner = Class.forName(profile[0], false, loader);
        Class<?> client = Class.forName(profile[1]+".y", false, loader);
        Class<?> request = Class.forName(profile[1]+".A", false, loader);
        Class<?> urlType = Class.forName(profile[1]+".u", false, loader);
        Class<?> body = Class.forName(profile[1]+".C", false, loader);
        Class<?> continuation = Class.forName(profile[2], false, loader);
        Method assembler = owner.getDeclaredMethod("a", String.class, String.class, boolean.class, LinkedHashMap.class, Map.class, body, continuation);
        Field base = owner.getDeclaredField("a"), transport = owner.getDeclaredField("b");
        if (assembler.getReturnType()!=Object.class || base.getType()!=String.class || transport.getType()!=client
            || Modifier.isStatic(base.getModifiers()) || Modifier.isStatic(assembler.getModifiers()))
            throw new IllegalStateException("Final assembler ABI mismatch");
        Method newCall = client.getDeclaredMethod("a", request);
        if (!newCall.getReturnType().getName().equals(profile[3])) throw new IllegalStateException("Call ABI mismatch");
        Field requestUrl = request.getDeclaredField("a"), requestMethod = request.getDeclaredField("b"), requestBody=request.getDeclaredField("d");
        if (requestUrl.getType()!=urlType || requestMethod.getType()!=String.class || requestBody.getType()!=body)
            throw new IllegalStateException("Request ABI mismatch");
        base.setAccessible(true); requestUrl.setAccessible(true); requestMethod.setAccessible(true); requestBody.setAccessible(true);
        XposedBridge.hookMethod(newCall, new XC_MethodHook() {
            protected void beforeHookedMethod(MethodHookParam q) {
                Observation context = observing.get();
                try {
                    Object candidate=q.args[0];
                    if(String.valueOf(requestUrl.get(candidate)).contains(MARKER) || hasMarker(String.valueOf(requestUrl.get(candidate)))) {
                        q.setThrowable(new IllegalStateException("Internal marker escaped assembler"));return;
                    }
                    if(context==null)return;
                    if(context.scope!=null && context.scope.closed) {
                        q.setThrowable(new IllegalStateException("Cancelled content request")); return;
                    }
                    Object req = q.args[0];
                    String value = String.valueOf(requestUrl.get(req));
                    if (!"GET".equals(requestMethod.get(req)) || requestBody.get(req)!=null)
                        throw new IllegalStateException("Scoped request method changed");
                    if (context.scope != null && context.scope.readUrl != null) {
                        if (!sameRead(context.scope.readUrl, value)) throw new IllegalStateException("Scoped read target changed");
                        rawObserved.incrementAndGet(); context.scope.seen=true; return;
                    }
                    URI uri = new URI(value);
                    if (!context.path.equals(uri.getRawPath()) || !hasOneLanguage(uri, context.language))
                        throw new IllegalStateException("Scoped request language changed");
                    if (ContentLanguageRequestPolicy.rewrite(value,"GET",Collections.emptyMap(),context.language)==null)
                        throw new IllegalStateException("Scoped request target changed");
                    observed.incrementAndGet();
                    if (context.scope!=null && !context.scope.closed) {
                        context.scope.observedLanguage=context.language; context.scope.seen=true;
                    }
                    if (observed.get()<=6) HostRuntime.log("CONTENT_CLIENT_REQUEST_OBSERVED",
                        "language="+context.language+" method=GET path=/v1/catalog/{storefront}/{resource} server_content_unverified=true");
                } catch (Throwable error) {
                    fatal(error);rejected.incrementAndGet();
                    if(context!=null)q.setThrowable(new IllegalStateException("Scoped client request rejected"));
                }
            }
        });
        XposedBridge.hookMethod(assembler, new XC_MethodHook() {
            protected void beforeHookedMethod(MethodHookParam q) {
                q.setObjectExtra("am.previousObservation",observing.get());
                observing.remove();
                boolean moduleRequest=false;
                try {
                    Map<?,?> original = (Map<?,?>)q.args[4];
                    Object token = original == null ? null : original.get(MARKER);
                    moduleRequest=token!=null;
                    Scope scope = token instanceof String ? scopes.get((String)token) : null;
                    Map<Object,Object> clean = new LinkedHashMap<>();
                    if (original != null) clean.putAll(original);
                    clean.remove(MARKER);
                    if (token != null) q.args[4] = clean;
                    String full = Boolean.TRUE.equals(q.args[2]) ? (String)q.args[0] : (String)base.get(q.thisObject)+(String)q.args[0];
                    moduleRequest |= full != null && full.contains(MARKER);
                    if(hasMarker(full)) {
                        moduleRequest=true;
                        URI marked = new URI(full);
                        Map<String,String> markedParams = ContentLanguageSourcePolicy.query(marked.getRawQuery());
                        String rawToken = markedParams.remove(MARKER);
                        Scope read = rawToken == null ? null : scopes.get(rawToken);
                        if (read == null || read.closed || read.readUrl == null || token != null || !clean.isEmpty()
                            || !"GET".equals(q.args[1]) || q.args[5] != null || !sameReadAfterRemovingMarker(read.readUrl, marked, markedParams)) {
                            q.setThrowable(new IllegalStateException("Scoped read request rejected")); return;
                        }
                        // Only the module nonce is removed. Headers and host authorization are untouched.
                        q.args[0]=read.readUrl; q.args[2]=true; q.args[4]=new LinkedHashMap<>();
                        observing.set(new Observation(read,"",read.path)); prepared.incrementAndGet(); return;
                    }
                    if (token != null && (scope == null || scope.closed)) {
                        q.setThrowable(new IllegalStateException("Cancelled content request")); return;
                    }
                    String chosen = scope == null ? "" : scope.language;
                    if (chosen.isEmpty()) return;
                    ContentLanguageRequestPolicy.Rewrite rewritten = q.args[5]==null
                        ? ContentLanguageRequestPolicy.rewrite(full,(String)q.args[1],clean,chosen) : null;
                    if (rewritten==null || (scope!=null && !scope.path.isEmpty() && !scope.path.equals(new URI(full).getRawPath()))) {
                        if (scope!=null) q.setThrowable(new IllegalStateException("Scoped request target rejected"));
                        return;
                    }
                    if(!scope.storefront.isEmpty() && !scope.storefront.equals(storefrontFrom(full))) {
                        q.setThrowable(new IllegalStateException("Scoped request storefront changed"));return;
                    }
                    q.args[0]=rewritten.url; q.args[2]=true; q.args[4]=new LinkedHashMap<>(rewritten.query);
                    observing.set(new Observation(scope,chosen,new URI(rewritten.url).getRawPath()));
                    prepared.incrementAndGet();
                } catch (Throwable error) {
                    fatal(error); rejected.incrementAndGet();
                    if(moduleRequest)q.setThrowable(new IllegalStateException("Scoped content request rejected"));
                }
            }
            protected void afterHookedMethod(MethodHookParam q) {
                Observation previous=(Observation)q.getObjectExtra("am.previousObservation");
                if (previous==null) observing.remove(); else observing.set(previous);
            }
        });
        finalReady=true;
        HostRuntime.log("CONTENT_FINAL_BOUNDARY_INSTALLED","profile="+profile[0]+" build="+BuildStamp.ID+" hits=0 server_content_unverified=true");
    }
    private static boolean sameRead(String expected, String observed) {
        try {
            String safe = ContentLanguageSourcePolicy.rawReadUrl(observed);
            URI a = new URI(expected), b = new URI(safe);
            return a.getScheme().equals(b.getScheme()) && a.getRawAuthority().equals(b.getRawAuthority())
                && a.getRawPath().equals(b.getRawPath())
                && ContentLanguageSourcePolicy.query(a.getRawQuery()).equals(ContentLanguageSourcePolicy.query(b.getRawQuery()));
        } catch (Exception invalid) { return false; }
    }
    private static boolean sameReadAfterRemovingMarker(String expected, URI observed, Map<String,String> query) {
        try {
            URI a = new URI(expected);
            return observed.getRawUserInfo() == null && observed.getRawFragment() == null
                && a.getScheme().equals(observed.getScheme()) && a.getRawAuthority().equals(observed.getRawAuthority())
                && a.getRawPath().equals(observed.getRawPath())
                && ContentLanguageSourcePolicy.query(a.getRawQuery()).equals(query);
        } catch (Exception invalid) { return false; }
    }
    private static boolean hasMarker(String url) throws Exception {
        String raw=new URI(url).getRawQuery();
        if(raw==null)return false;
        for(String part:raw.split("&")){
            int at=part.indexOf('=');
            if(MARKER.equals(URLDecoder.decode(at<0?part:part.substring(0,at),"UTF-8")))return true;
        }
        return false;
    }
    private static String storefrontFrom(String value) throws Exception {
        if(value==null || value.isEmpty())return "";
        String path=new URI(value).getRawPath();
        if(path==null || !path.matches("/v1/catalog/[a-zA-Z]{2}(?:/.*)?"))return "";
        return path.substring(12,14).toLowerCase(Locale.ROOT);
    }
    private static String explicitStorefront(String path,String href,String url) throws Exception {
        if(path!=null && !path.isEmpty())return storefrontFrom(path);
        String value=storefrontFrom(href);return value.isEmpty()?storefrontFrom(url):value;
    }
    private static boolean hasOneLanguage(URI uri,String expected) throws Exception {
        String raw=uri.getRawQuery(); if(raw==null)return false; int found=0;
        for(String part:raw.split("&")) {
            int at=part.indexOf('='); String key=URLDecoder.decode(at<0?part:part.substring(0,at),"UTF-8");
            if (key.equals(MARKER)) return false;
            if (!key.equals("l")) continue;
            found++; if(at<0 || !expected.equals(URLDecoder.decode(part.substring(at+1),"UTF-8")))return false;
        }
        return found==1;
    }
    private static void installNamespace(ClassLoader loader)throws Exception {
        Class<?> command=Class.forName("com.apple.android.music.mediaapi.repository.cmd.MediaApiQueryCmd",false,loader);
        Class<?> entity=Class.forName("com.apple.android.music.mediaapi.models.MediaEntity",false,loader);
        Method params=command.getDeclaredMethod("getUrlQueryParams"), target=command.getDeclaredMethod("getMediaEntity"),
            path=command.getDeclaredMethod("getPath"), url=command.getDeclaredMethod("getUrl");
        Method id=entity.getMethod("getId"), type=entity.getMethod("getType"), href=entity.getMethod("getHref");
        if (!Map.class.isAssignableFrom(params.getReturnType()) || target.getReturnType()!=entity
            || path.getReturnType()!=String.class || url.getReturnType()!=String.class
            || id.getReturnType()!=String.class || type.getReturnType()!=String.class || href.getReturnType()!=String.class)
            throw new IllegalStateException("Cache-key accessor ABI mismatch");
        XposedBridge.hookMethod(params,new XC_MethodHook() {
            protected void afterHookedMethod(MethodHookParam q) {
                if(q.hasThrowable() || !(q.getResult() instanceof Map))return;
                Scope selection=null;
                try {
                    Map<?,?> original=(Map<?,?>)q.getResult();
                    Object nonce=original.get(MARKER);
                    Scope scope=nonce instanceof String?scopes.get((String)nonce):null;
                    boolean ready=finalReady && ContentLanguageRuntime.isAuditedHost();
                    // The FIRST read freezes the complete eligibility/capability decision,
                    // including initialization, missing identity, unsupported storefront and errors.
                    if(!ready){
                        selection=nonce==null?commandSelection(q.thisObject,false,""):scope;
                        if(selection!=null && selection!=AUTO)q.setThrowable(new IllegalStateException("Scoped content boundary unavailable"));
                        return;
                    }
                    if(nonce!=null && (scope==null || scope.closed))return;
                    if(nonce!=null)selection=scope;
                    Object object=target.invoke(q.thisObject);
                    String commandPath=(String)path.invoke(q.thisObject),commandUrl=(String)url.invoke(q.thisObject),
                        commandHref=object==null?null:(String)href.invoke(object);
                    boolean eligible=ContentLanguageRequestPolicy.namespaceTarget(object==null?null:object.getClass().getName(),
                        object==null?null:(String)id.invoke(object),object==null?null:(String)type.invoke(object),
                        commandHref,commandPath,commandUrl,original);
                    selection=nonce==null?commandSelection(q.thisObject,eligible,eligible?explicitStorefront(commandPath,commandHref,commandUrl):""):scope;
                    if(scope==null)scope=selection;
                    if(scope==AUTO || scope.language.isEmpty())return;
                    if(scope.closed || !eligible){q.setThrowable(new IllegalStateException("Scoped content command changed"));return;}
                    String explicit=explicitStorefront(commandPath,commandHref,commandUrl);
                    if(!scope.storefront.isEmpty() && !explicit.isEmpty() && !scope.storefront.equals(explicit)) {
                        q.setThrowable(new IllegalStateException("Scoped content command storefront changed"));return;
                    }
                    Map<String,String> localized=ContentLanguageRequestPolicy.namespace(original,scope.language);
                    if(localized==null){q.setThrowable(new IllegalStateException("Scoped content parameters changed"));return;}
                    localized.put(MARKER,scope.token);q.setResult(localized);namespaces.incrementAndGet();
                }catch(Throwable error){
                    fatal(error);rejected.incrementAndGet();
                    if(selection==null)selection=commandSelection(q.thisObject,false,"");
                    if(selection!=AUTO)q.setThrowable(new IllegalStateException("Scoped content command rejected"));
                }
            }
        });
        namespaceReady=true;
        HostRuntime.log("CONTENT_CACHE_NAMESPACE_INSTALLED","getter used by repository cache key; raw command fields preserved; hits=0");
    }
    private static void fatal(Throwable error) {
        if(error instanceof VirtualMachineError || error instanceof ThreadDeath)throw (Error)error;
    }
}
