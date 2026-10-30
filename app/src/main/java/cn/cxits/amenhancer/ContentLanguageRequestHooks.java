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
    private static volatile String language = "", editorialStorefront = "";
    private static volatile long policyRevision = -1;
    private static final Scope AUTO = new Scope("", "");
    private static long capabilityGeneration;
    private static String confirmedStorefront="";
    private static final long CAPABILITY_TTL=600000L;
    private static final Map<String,CapabilitySnapshot> capabilities=new HashMap<>();
    private static final Map<String,CapabilitySnapshot> editorialCapabilities=new HashMap<>();
    private static String editorialAccountNamespace="", editorialAccountStorefront="";
    private static final ReferenceQueue<Object> commandsCollected = new ReferenceQueue<>();
    private static final Map<IdentityReference,Scope> commandSelections = new HashMap<>();
    private static final Map<IdentityReference,GroupSelection> groupSelections = new HashMap<>();
    private static final class GroupSelection {
        final String kind,id;final Scope scope;
        GroupSelection(String kind,String id,Scope scope){this.kind=kind;this.id=id;this.scope=scope;}
    }
    private static final class IdentityReference extends WeakReference<Object> {
        final int identityHash;
        IdentityReference(Object value, ReferenceQueue<Object> queue) { super(value, queue); identityHash=System.identityHashCode(value); }
        public int hashCode(){return identityHash;}
        public boolean equals(Object other){return this==other || other instanceof IdentityReference && get()!=null && get()==((IdentityReference)other).get();}
    }
    private static synchronized Scope commandSelection(Object command, boolean eligible, String explicitStorefront) {
        return commandSelection(command,eligible,explicitStorefront,false);
    }
    private static void pruneSelections(){
        IdentityReference dead;
        while((dead=(IdentityReference)commandsCollected.poll())!=null){commandSelections.remove(dead);groupSelections.remove(dead);}
    }
    private static synchronized Scope commandSelection(Object command, boolean eligible, String explicitStorefront, boolean editorial) {
        return commandSelection(command,eligible,explicitStorefront,editorial,false);
    }
    private static synchronized Scope commandSelection(Object command, boolean eligible, String explicitStorefront, boolean editorial, boolean recommendation) {
        pruneSelections();IdentityReference probe=new IdentityReference(command,null);
        Scope value=commandSelections.get(probe);
        if(value==null){
            value=recommendation?selectRecommendationScope(eligible):selectScope(eligible,explicitStorefront,editorial);
            commandSelections.put(new IdentityReference(command,commandsCollected),value);
        }
        return value;
    }
    /** Personalized content keeps the account's URL and authorization. Only
     * its language/cache namespace changes; display-region routing is forbidden. */
    private static Scope selectRecommendationScope(boolean eligible) {
        if(!eligible||!editorialProfileReady||!ContentLanguageRuntime.isAuditedHost()||language.isEmpty()
                ||confirmedStorefront.isEmpty()||editorialAccountNamespace.isEmpty()
                ||!editorialAccountStorefront.equals(confirmedStorefront))return AUTO;
        long now=System.currentTimeMillis();String capabilityStorefront=confirmedStorefront;
        CapabilitySnapshot capability=capabilities.get(capabilityStorefront);
        String negotiated=freshCapability(capability,now)?ContentLanguageSourcePolicy.negotiate(language,capability.supported):"";
        if(negotiated.isEmpty()&&!editorialStorefront.isEmpty()){
            capabilityStorefront=editorialStorefront;capability=editorialCapabilities.get(capabilityStorefront);
            negotiated=freshCapability(capability,now)?ContentLanguageSourcePolicy.negotiate(language,capability.supported):"";
        }
        if(negotiated.isEmpty())for(String candidate:ContentLanguageSourcePolicy.readStorefrontCandidates(language,confirmedStorefront)){
            CapabilitySnapshot available=editorialCapabilities.get(candidate);
            String match=freshCapability(available,now)?ContentLanguageSourcePolicy.negotiate(language,available.supported):"";
            if(!match.isEmpty()){capabilityStorefront=candidate;negotiated=match;break;}
        }
        if(negotiated.isEmpty())return AUTO;
        String token="recommendation:"+editorialAccountNamespace+":"+capabilityGeneration+":"+policyRevision+":"
            +confirmedStorefront+":"+capabilityStorefront+":"+negotiated;
        Scope value=scopes.get(token);
        if(value==null){
            value=new Scope(negotiated,"",token,confirmedStorefront,null,confirmedStorefront,false,true,capabilityStorefront);
            scopes.put(token,value);
        }
        return value;
    }
    private static boolean freshCapability(CapabilitySnapshot capability,long now) {
        return capability!=null&&now>=capability.observedAt&&now-capability.observedAt<CAPABILITY_TTL;
    }
    static synchronized String recommendationSelectionKey() {
        if(!editorialProfileReady||!ContentLanguageRuntime.isAuditedHost())return "";
        if(language.isEmpty())return "original:"+capabilityGeneration+":"+policyRevision+":"+editorialAccountNamespace;
        Scope selected=selectRecommendationScope(true);return selected==AUTO?"":selected.token;
    }
    private static synchronized boolean recommendationWireReady(Scope scope) {
        if(scope.closed||!scope.recommendation||!editorialProfileReady||!ContentLanguageRuntime.isAuditedHost()||editorialAccountNamespace.isEmpty()
                ||!scope.token.startsWith("recommendation:"+editorialAccountNamespace+":"+capabilityGeneration+":")
                ||!scope.sourceStorefront.equals(confirmedStorefront)||!scope.storefront.equals(confirmedStorefront)
                ||!editorialAccountStorefront.equals(confirmedStorefront))return false;
        CapabilitySnapshot capability=scope.capabilityStorefront.equals(confirmedStorefront)
            ?capabilities.get(scope.capabilityStorefront):editorialCapabilities.get(scope.capabilityStorefront);
        return freshCapability(capability,System.currentTimeMillis())&&capability.supported.contains(scope.language);
    }
    /** Caller holds the class monitor. Selection values never depend on later preference changes. */
    private static Scope selectScope(boolean eligible,String explicitStorefront,boolean editorial){
        Scope value=AUTO;
        boolean regionSelected=editorial && !editorialStorefront.isEmpty();
        String decision = !eligible ? "TARGET_INELIGIBLE" : language.isEmpty() && !regionSelected ? "ORIGINAL_LANGUAGE" : "CAPABILITY_NOT_OBSERVED";
        if(eligible && (!language.isEmpty() || regionSelected)) {
            String source=explicitStorefront.isEmpty()?confirmedStorefront:explicitStorefront;
            String storefront=regionSelected?editorialStorefront:source;
            CapabilitySnapshot capability=(editorial?editorialCapabilities:capabilities).get(storefront);
            long now=System.currentTimeMillis();
            if (source.isEmpty()) decision="STOREFRONT_NOT_OBSERVED";
            else if(editorial && (editorialAccountNamespace.isEmpty() || !editorialAccountStorefront.equals(confirmedStorefront)))decision="ACCOUNT_NOT_OBSERVED";
            else {
                if (capability!=null) decision="CAPABILITY_EXPIRED";
                if(capability!=null && now>=capability.observedAt && now-capability.observedAt<CAPABILITY_TTL) {
                    String negotiated=ContentLanguageSourcePolicy.negotiate(language,capability.supported);
                    decision="UNSUPPORTED_LANGUAGE";
                    if(negotiated.isEmpty() && regionSelected){
                        negotiated=capability.defaultLanguage;
                        decision=language.isEmpty()?"DISPLAY_REGION_DEFAULT_LANGUAGE":"DISPLAY_REGION_LANGUAGE_FALLBACK";
                    } else if(!negotiated.isEmpty()) decision="NEGOTIATED";
                    if(!negotiated.isEmpty()) {
                        String token=editorial?"editorial:"+editorialAccountNamespace+":"+capabilityGeneration+":"+policyRevision+":"+source+":"+storefront+":"+negotiated
                            :"policy:"+capabilityGeneration+":"+policyRevision+":"+storefront+":"+negotiated;
                        Scope existing=scopes.get(token);
                        if(existing==null) {
                            existing=new Scope(negotiated,"",token,storefront,null,source,editorial);
                            scopes.put(token,existing);
                        }
                        value=existing;
                    }
                }
            }
        }
        ContentLanguageTrace.event("CONTENT_NAMESPACE_DECISION", "reason", decision, "source",editorial?"editorial":"catalog", "eligible", Boolean.toString(eligible), "requested_language", language, "negotiated_language", value.language, "source_storefront",value.sourceStorefront,"display_storefront",value.storefront,"scope_revision", Long.toString(policyRevision));
        return value;
    }
    private static final class CapabilitySnapshot {
        final Set<String> supported; final long observedAt; final String defaultLanguage;
        CapabilitySnapshot(Set<String> supported,long observedAt){this(supported,observedAt,"");}
        CapabilitySnapshot(Set<String> supported,long observedAt,String defaultLanguage){this.supported=Collections.unmodifiableSet(supported);this.observedAt=observedAt;this.defaultLanguage=defaultLanguage;}
    }
    static synchronized long capabilityEpoch(){return capabilityGeneration;}
    static synchronized void invalidateCapabilities(){
        capabilityGeneration++;confirmedStorefront="";capabilities.clear();editorialCapabilities.clear();editorialAccountNamespace="";editorialAccountStorefront="";
        ContentLanguageTrace.event("CONTENT_CAPABILITIES_INVALIDATED", "epoch", Long.toString(capabilityGeneration));
        for(Scope scope:scopes.values())if(!scope.storefront.isEmpty() || scope.readUrl != null)scope.close();
        ContentLanguageRecommendationHooks.selectionChanged();
    }
    static synchronized boolean publishCapabilities(long epoch,String storefront,Collection<String> supported,long observedAt){
        long now=System.currentTimeMillis();
        if(epoch!=capabilityGeneration || storefront==null || !storefront.matches("[a-z]{2}")
            || supported==null || supported.isEmpty() || supported.size()>64 || observedAt<=0 || now<observedAt || now-observedAt>=CAPABILITY_TTL)return false;
        LinkedHashSet<String> copied=new LinkedHashSet<>();
        for(String value:supported){String normalized=ContentLanguageSourcePolicy.tag(value);if(normalized.isEmpty())return false;copied.add(normalized);}
        capabilities.put(storefront,new CapabilitySnapshot(copied,observedAt));confirmedStorefront=storefront;
        ContentLanguageTrace.event("CONTENT_CAPABILITIES_PUBLISHED", "count", Integer.toString(copied.size()), "epoch", Long.toString(epoch));
        return true;
    }
    /** Called only after the source worker verifies the account, storefront response and its official language capabilities. */
    static synchronized boolean publishEditorialCapabilities(long epoch,String accountNamespace,String accountStorefront,String storefront,
            Collection<String> supported,String defaultLanguage,long observedAt){
        long now=System.currentTimeMillis();
        if(epoch!=capabilityGeneration || accountNamespace==null || !accountNamespace.matches("[a-f0-9]{64}")
            || accountStorefront==null || !accountStorefront.matches("[a-z]{2}") || storefront==null || !storefront.matches("[a-z]{2}")
            || supported==null || supported.isEmpty() || supported.size()>64 || observedAt<=0 || now<observedAt || now-observedAt>=CAPABILITY_TTL
            || !editorialAccountNamespace.isEmpty() && !editorialAccountNamespace.equals(accountNamespace)
            || !confirmedStorefront.isEmpty() && !confirmedStorefront.equals(accountStorefront))return false;
        LinkedHashSet<String> copied=new LinkedHashSet<>();
        for(String value:supported){String normalized=ContentLanguageSourcePolicy.tag(value);if(normalized.isEmpty())return false;copied.add(normalized);}
        String fallback=ContentLanguageSourcePolicy.tag(defaultLanguage);
        if(fallback.isEmpty() || !copied.contains(fallback))return false;
        editorialAccountNamespace=accountNamespace;editorialAccountStorefront=accountStorefront;confirmedStorefront=accountStorefront;
        editorialCapabilities.put(storefront,new CapabilitySnapshot(copied,observedAt,fallback));
        ContentLanguageTrace.event("CONTENT_EDITORIAL_CAPABILITIES","source_storefront",accountStorefront,"display_storefront",storefront,
            "count",Integer.toString(copied.size()),"epoch",Long.toString(epoch),"language",fallback);
        ContentLanguageRecommendationHooks.selectionChanged();
        return true;
    }
    private static synchronized boolean editorialWireReady(Scope scope){
        CapabilitySnapshot capability=editorialCapabilities.get(scope.storefront);long now=System.currentTimeMillis();
        return !scope.closed && !editorialAccountNamespace.isEmpty() && scope.token.startsWith("editorial:"+editorialAccountNamespace+":"+capabilityGeneration+":")
            && editorialAccountStorefront.equals(confirmedStorefront) && capability!=null && now>=capability.observedAt
            && now-capability.observedAt<CAPABILITY_TTL && capability.supported.contains(scope.language);
    }
    private static volatile boolean finalReady, namespaceReady, editorialReady, editorialProfileReady;
    private ContentLanguageRequestHooks() {}
    static boolean editorialSelectionEnabled(){return !language.isEmpty()||!editorialStorefront.isEmpty();}
    static synchronized void onConfig(Bundle state) {
        Bundle b = state == null ? null : state.getBundle("contentLanguages");
        if (b != null) {
            String next=ContentLanguagePreferences.safe(b.getString("catalogLanguage", ""));
            String nextStorefront=ContentLanguagePreferences.safeEditorialStorefront(b.getString("editorialStorefront", ""));
            long rev=b.getLong("revision",0);
            if(!next.equals(language) || !nextStorefront.equals(editorialStorefront) || rev!=policyRevision) {
                language=next; editorialStorefront=nextStorefront; policyRevision=rev;
                ContentLanguageRecommendationHooks.selectionChanged();
            }
        }
    }
    static final class Scope implements AutoCloseable {
        final String token, language, path, storefront, readUrl, sourceStorefront;
        final boolean editorial,recommendation;
        final String capabilityStorefront;
        final long traceRevision = policyRevision;
        final String traceJob;
        volatile boolean seen, closed;
        volatile String observedLanguage = "";
        Scope(String language, String path) { this(language,path,UUID.randomUUID().toString()); }
        Scope(String language,String path,String token){this(language,path,token,"");}
        Scope(String language,String path,String token,String storefront){this(language,path,token,storefront,null);}
        Scope(String language,String path,String token,String storefront,String readUrl){this(language,path,token,storefront,readUrl,storefront,false);}
        Scope(String language,String path,String token,String storefront,String readUrl,String sourceStorefront,boolean editorial){
            this(language,path,token,storefront,readUrl,sourceStorefront,editorial,false,"");
        }
        Scope(String language,String path,String token,String storefront,String readUrl,String sourceStorefront,boolean editorial,
                boolean recommendation,String capabilityStorefront){
            this.language=language;this.path=path;this.token=token;this.storefront=storefront;this.readUrl=readUrl;this.sourceStorefront=sourceStorefront;this.editorial=editorial;
            this.recommendation=recommendation;this.capabilityStorefront=capabilityStorefront;
            this.traceJob=token.startsWith("policy:")||token.startsWith("editorial:")||token.startsWith("recommendation:")?"none":ContentLanguageTrace.currentJobRef();
        }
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
        public void close() { closed = true; scopes.remove(token, this);
            ContentLanguageTrace.event("CONTENT_REQUEST_SCOPE_CLOSED", "request", ContentLanguageTrace.ref("request", token), "observed", Boolean.toString(seen), "scope_revision", Long.toString(traceRevision), "job_ref", traceJob);
        }
    }
    private static boolean moduleHttpScope(Scope scope) {
        return scope != null && ContentLanguageHttpClientPool.moduleScope(scope.token,
            scopes.get(scope.token) == scope, scope == AUTO, scope.editorial, scope.closed);
    }

    static Scope begin(String negotiatedTag, String expectedPath) {
        if (!finalReady) throw new IllegalStateException("Final request boundary unavailable");
        String tag = ContentLanguageRequestPolicy.supportedTag(negotiatedTag);
        if (expectedPath == null || !ContentLanguageRequestPolicy.metadataPath(expectedPath, Collections.emptyMap()))
            throw new IllegalArgumentException("Unsupported scoped content path");
        Scope scope = new Scope(tag, expectedPath); scopes.put(scope.token, scope);
        ContentLanguageTrace.event("CONTENT_REQUEST_SCOPE_OPEN", "request", ContentLanguageTrace.ref("request", scope.token), "path", ContentLanguageTrace.path(expectedPath), "requested_language", tag, "source", "metadata", "job_ref", scope.traceJob, "scope_revision", Long.toString(scope.traceRevision));
        return scope;
    }
    /** Only a module-created, allowlisted, exact read URL may carry this one-use request scope. */
    static Scope beginReadOnly(String exactUrl) {
        if (!finalReady) throw new IllegalStateException("Final request boundary unavailable");
        String url = ContentLanguageSourcePolicy.rawReadUrl(exactUrl);
        Scope scope = new Scope("", URI.create(url).getRawPath(), UUID.randomUUID().toString(), "", url);
        scopes.put(scope.token, scope);
        ContentLanguageTrace.event("CONTENT_REQUEST_SCOPE_OPEN", "request", ContentLanguageTrace.ref("request", scope.token), "path", ContentLanguageTrace.path(url), "source", "authorized_read", "job_ref", scope.traceJob, "scope_revision", Long.toString(scope.traceRevision));
        return scope;
    }
    static Bundle diagnostics() {
        Bundle b = new Bundle(); b.putBoolean("finalReady", finalReady); b.putBoolean("namespaceReady", namespaceReady);b.putBoolean("editorialReady",editorialReady&&editorialProfileReady);
        b.putLong("rawObserved", rawObserved.get()); b.putLong("prepared", prepared.get()); b.putLong("observed", observed.get()); b.putLong("namespaces", namespaces.get()); b.putLong("rejected", rejected.get());
        b.putBundle("http", ContentLanguageHttpConcurrency.diagnostics());
        b.putBundle("httpPool", ContentLanguageHttpClientPool.diagnostics()); return b;
    }
    static void install(ClassLoader loader) {
        for (String[] profile : new String[][]{{"u8.k","zi","Ag.c","Di.e"},{"w8.k","Gi","Hg.c","Ki.e"}}) {
            try { installFinal(loader, profile); }
            catch (ClassNotFoundException absent) { /* Only these independently audited profiles are considered. */ }
            catch (Throwable error) { fatal(error); ContentLanguageTrace.failure("INSTALL_FINAL_BOUNDARY", error, "profile", profile[0]); HostRuntime.log("CONTENT_FINAL_BOUNDARY_UNAVAILABLE", error.getClass().getSimpleName()); }
        }
        try { installNamespace(loader); }
        catch (Throwable error) { fatal(error); ContentLanguageTrace.failure("INSTALL_CACHE_NAMESPACE", error); HostRuntime.log("CONTENT_CACHE_NAMESPACE_UNAVAILABLE", error.getClass().getSimpleName()); }
        if(editorialProfileReady)ContentLanguageRecommendationHooks.installVerified653(loader);
        try { installEditorialGroups(loader); }
        catch(ClassNotFoundException absent){ /* The independently audited 6.5.3 group boundary is optional on older hosts. */ }
        catch(Throwable error){fatal(error);ContentLanguageTrace.failure("INSTALL_EDITORIAL_REQUEST",error);}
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
        if ("w8.k".equals(profile[0])) {
            ContentLanguageHttpConcurrency.install(loader);
            ContentLanguageHttpClientPool.install(loader);
        }
        XposedBridge.hookMethod(newCall, new XC_MethodHook() {
            protected void beforeHookedMethod(MethodHookParam q) {
                Observation context = observing.get();
                try {
                    Object candidate=q.args[0];
                    if(String.valueOf(requestUrl.get(candidate)).contains(MARKER) || hasMarker(String.valueOf(requestUrl.get(candidate)))) {
                        traceRejected("CLIENT","MARKER_ESCAPED",context==null?null:context.scope);
                        q.setThrowable(new IllegalStateException("Internal marker escaped assembler"));return;
                    }
                    if(context==null){
                        if(!language.isEmpty() && "GET".equals(requestMethod.get(candidate)) && requestBody.get(candidate)==null) {
                            String unscoped=String.valueOf(requestUrl.get(candidate));
                            if(!"unknown".equals(ContentLanguageTrace.path(unscoped)))traceRequest("CONTENT_CLIENT_UNSCOPED",null,unscoped,"GET",false,null,"NO_SCOPE");
                        }
                        return;
                    }
                    if(context.scope!=null && context.scope.editorial && !editorialWireReady(context.scope))
                        throw new IllegalStateException("Scoped editorial capability unavailable");
                    if(context.scope!=null && context.scope.recommendation && !recommendationWireReady(context.scope))
                        throw new IllegalStateException("Scoped recommendation capability unavailable");
                    if(context.scope!=null && context.scope.closed) {
                        traceRejected("CLIENT","SCOPE_CLOSED",context.scope);
                        q.setThrowable(new IllegalStateException("Cancelled content request")); return;
                    }
                    Object req = q.args[0];
                    String value = String.valueOf(requestUrl.get(req));
                    if (!"GET".equals(requestMethod.get(req)) || requestBody.get(req)!=null)
                        throw new IllegalStateException("Scoped request method changed");
                    if (context.scope != null && context.scope.readUrl != null) {
                        if (!sameRead(context.scope.readUrl, value)) throw new IllegalStateException("Scoped read target changed");
                        rawObserved.incrementAndGet(); context.scope.seen=true;
                        if (moduleHttpScope(context.scope)) {
                            q.setObjectExtra("am.http.measure", Boolean.TRUE);
                            ContentLanguageHttpClientPool.route(q, newCall);
                            if (!moduleHttpScope(context.scope)) {
                                q.setThrowable(new IllegalStateException("Cancelled content request")); return;
                            }
                        }
                        traceRequest("CONTENT_CLIENT_REQUEST_OBSERVED",context.scope,value,"GET",false,null,"EXACT_READ"); return;
                    }
                    URI uri = new URI(value);
                    if (!context.path.equals(uri.getRawPath()) || !hasOneLanguage(uri, context.language))
                        throw new IllegalStateException("Scoped request language changed");
                    if (ContentLanguageRequestPolicy.rewrite(value,"GET",Collections.emptyMap(),context.language)==null)
                        throw new IllegalStateException("Scoped request target changed");
                    observed.incrementAndGet();
                    if (context.scope!=null && !context.scope.closed) {
                        context.scope.observedLanguage=context.language; context.scope.seen=true;
                        if (moduleHttpScope(context.scope)) {
                            q.setObjectExtra("am.http.measure", Boolean.TRUE);
                            ContentLanguageHttpClientPool.route(q, newCall);
                            if (!moduleHttpScope(context.scope)) {
                                q.setThrowable(new IllegalStateException("Cancelled content request")); return;
                            }
                        }
                    }
                    traceRequest("CONTENT_CLIENT_REQUEST_OBSERVED",context.scope,value,"GET",false,null,"LANGUAGE_MATCH");
                    if (observed.get()<=6) HostRuntime.log("CONTENT_CLIENT_REQUEST_OBSERVED",
                        "language="+context.language+" method=GET path="+ContentLanguageTrace.path(value)+" server_content_unverified=true");
                } catch (Throwable error) {
                    fatal(error);rejected.incrementAndGet();
                    ContentLanguageTrace.failure("CLIENT_BOUNDARY",error,"request",context==null?"none":ContentLanguageTrace.ref("request",context.scope==null?null:context.scope.token),
                        "scope_revision",Long.toString(context==null||context.scope==null?-1:context.scope.traceRevision),"job_ref",context==null||context.scope==null?"none":context.scope.traceJob);
                    if(context!=null)q.setThrowable(new IllegalStateException("Scoped client request rejected"));
                }
            }
            protected void afterHookedMethod(MethodHookParam q) {
                if (!q.hasThrowable() && Boolean.TRUE.equals(q.getObjectExtra("am.http.measure")))
                    ContentLanguageHttpConcurrency.mark(q.getResult());
            }
        });
        XposedBridge.hookMethod(assembler, new XC_MethodHook() {
            protected void beforeHookedMethod(MethodHookParam q) {
                q.setObjectExtra("am.previousObservation",observing.get());
                q.setObjectExtra("am.traceStarted",Long.valueOf(System.nanoTime()));
                observing.remove();
                boolean moduleRequest=false;
                try {
                    Map<?,?> original = (Map<?,?>)q.args[4];
                    Object token = original == null ? null : original.get(MARKER);
                    moduleRequest=token!=null;
                    Scope scope = token instanceof String ? scopes.get((String)token) : null;
                    q.setObjectExtra("am.traceScope",scope);
                    Map<Object,Object> clean = new LinkedHashMap<>();
                    if (original != null) clean.putAll(original);
                    clean.remove(MARKER);
                    if (token != null) q.args[4] = clean;
                    String full = Boolean.TRUE.equals(q.args[2]) ? (String)q.args[0] : (String)base.get(q.thisObject)+(String)q.args[0];
                    moduleRequest |= full != null && full.contains(MARKER);
                    if(moduleRequest)traceRequest("CONTENT_ASSEMBLER_INPUT",scope,full,(String)q.args[1],q.args[5]!=null,clean,"SCOPED_INPUT");
                    if(hasMarker(full)) {
                        moduleRequest=true;
                        URI marked = new URI(full);
                        Map<String,String> markedParams = ContentLanguageSourcePolicy.query(marked.getRawQuery());
                        String rawToken = markedParams.remove(MARKER);
                        Scope read = rawToken == null ? null : scopes.get(rawToken);
                        if (read == null || read.closed || read.readUrl == null || token != null || !clean.isEmpty()
                            || !"GET".equals(q.args[1]) || q.args[5] != null || !sameReadAfterRemovingMarker(read.readUrl, marked, markedParams)) {
                            traceRejected("ASSEMBLER","READ_SCOPE_MISMATCH",read);
                            q.setThrowable(new IllegalStateException("Scoped read request rejected")); return;
                        }
                        // Only the module nonce is removed. Headers and host authorization are untouched.
                        q.args[0]=read.readUrl; q.args[2]=true; q.args[4]=new LinkedHashMap<>();
                        observing.set(new Observation(read,"",read.path)); prepared.incrementAndGet();
                        q.setObjectExtra("am.traceScope",read);
                        traceRequest("CONTENT_ASSEMBLER_PREPARED",read,read.readUrl,"GET",false,null,"EXACT_READ"); return;
                    }
                    if (token != null && (scope == null || scope.closed)) {
                        traceRejected("ASSEMBLER","SCOPE_MISSING_OR_CLOSED",scope);
                        q.setThrowable(new IllegalStateException("Cancelled content request")); return;
                    }
                    String chosen = scope == null ? "" : scope.language;
                    if (chosen.isEmpty()) return;
                    String originalPath=new URI(full).getRawPath();
                    if(scope.recommendation&&(!recommendationWireReady(scope)||!ContentLanguageRequestPolicy.recommendationPath(originalPath))){
                        traceRejected("ASSEMBLER","RECOMMENDATION_CAPABILITY_OR_TARGET_CHANGED",scope);
                        q.setThrowable(new IllegalStateException("Scoped recommendation request unavailable"));return;
                    }
                    if(scope.editorial){
                        if(!editorialWireReady(scope) || !ContentLanguageRequestPolicy.editorialPath(originalPath)){
                            traceRejected("ASSEMBLER","EDITORIAL_CAPABILITY_OR_TARGET_CHANGED",scope);
                            q.setThrowable(new IllegalStateException("Scoped editorial request unavailable"));return;
                        }
                        String selected=ContentLanguageRequestPolicy.editorialStorefront(full,scope.sourceStorefront,scope.storefront);
                        if(selected==null){traceRejected("ASSEMBLER","STOREFRONT_CHANGED",scope);q.setThrowable(new IllegalStateException("Scoped editorial storefront changed"));return;}
                        full=selected;
                    }
                    ContentLanguageRequestPolicy.Rewrite rewritten = q.args[5]==null
                        ? ContentLanguageRequestPolicy.rewrite(full,(String)q.args[1],clean,chosen) : null;
                    if (rewritten==null || (scope!=null && !scope.path.isEmpty() && !scope.path.equals(originalPath))) {
                        traceRejected("ASSEMBLER","TARGET_NOT_ALLOWLISTED",scope);
                        if (scope!=null) q.setThrowable(new IllegalStateException("Scoped request target rejected"));
                        return;
                    }
                    if(!scope.recommendation && !scope.storefront.isEmpty() && !scope.storefront.equals(storefrontFrom(full))) {
                        traceRejected("ASSEMBLER","STOREFRONT_CHANGED",scope);
                        q.setThrowable(new IllegalStateException("Scoped request storefront changed"));return;
                    }
                    q.args[0]=rewritten.url; q.args[2]=true; q.args[4]=new LinkedHashMap<>(rewritten.query);
                    observing.set(new Observation(scope,chosen,new URI(rewritten.url).getRawPath()));
                    prepared.incrementAndGet();
                    traceRequest("CONTENT_ASSEMBLER_PREPARED",scope,rewritten.url,"GET",false,rewritten.query,"LANGUAGE_REWRITTEN");
                } catch (Throwable error) {
                    fatal(error); rejected.incrementAndGet();
                    if(moduleRequest){Scope failed=(Scope)q.getObjectExtra("am.traceScope");ContentLanguageTrace.failure("ASSEMBLER_BOUNDARY",error,
                        "request",failed==null?"none":ContentLanguageTrace.ref("request",failed.token),"scope_revision",Long.toString(failed==null?-1:failed.traceRevision),"job_ref",failed==null?"none":failed.traceJob);}
                    if(moduleRequest)q.setThrowable(new IllegalStateException("Scoped content request rejected"));
                }
            }
            protected void afterHookedMethod(MethodHookParam q) {
                Scope traced=(Scope)q.getObjectExtra("am.traceScope");
                Object started=q.getObjectExtra("am.traceStarted");
                if(traced!=null)ContentLanguageTrace.event("CONTENT_ASSEMBLER_RETURNED", "request",ContentLanguageTrace.ref("request",traced.token),"reason",q.hasThrowable()?"HOST_THROWABLE":"RETURNED", "observed",Boolean.toString(traced.seen),"scope_revision",Long.toString(traced.traceRevision),"job_ref",traced.traceJob,"duration_ms",Long.toString(started instanceof Long?java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-((Long)started).longValue()):0));
                Observation previous=(Observation)q.getObjectExtra("am.previousObservation");
                if (previous==null) observing.remove(); else observing.set(previous);
            }
        });
        finalReady=true; if("w8.k".equals(profile[0]))editorialProfileReady=true;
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
        if(path==null)return "";
        String[] parts=path.split("/",-1);
        if(parts.length<4 || !parts[1].equals("v1") || !(parts[2].equals("catalog") || parts[2].equals("editorial"))
            || !parts[3].matches("[a-zA-Z]{2}"))return "";
        return parts[3].toLowerCase(Locale.ROOT);
    }
    private static String explicitStorefront(String path,String href,String url) throws Exception {
        if(path!=null && !path.isEmpty())return storefrontFrom(path);
        String value=storefrontFrom(href);return value.isEmpty()?storefrontFrom(url):value;
    }
    private static boolean editorialTarget(String path,String href,String url) throws Exception {
        String value=path!=null&&!path.isEmpty()?path:href!=null&&!href.isEmpty()?href:url;
        return value!=null && ContentLanguageRequestPolicy.editorialPath(new URI(value).getRawPath());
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
                        ContentLanguageTrace.event("CONTENT_NAMESPACE_SKIPPED", "reason", "BOUNDARY_NOT_READY", "final_ready",Boolean.toString(finalReady),"audited",Boolean.toString(ContentLanguageRuntime.isAuditedHost()));
                        if(selection!=null && selection!=AUTO)q.setThrowable(new IllegalStateException("Scoped content boundary unavailable"));
                        return;
                    }
                    if(nonce!=null && (scope==null || scope.closed)){ContentLanguageTrace.event("CONTENT_NAMESPACE_SKIPPED","reason","SCOPE_MISSING_OR_CLOSED");return;}
                    if(nonce!=null)selection=scope;
                    Object object=target.invoke(q.thisObject);
                    String commandPath=(String)path.invoke(q.thisObject),commandUrl=(String)url.invoke(q.thisObject),
                        commandHref=object==null?null:(String)href.invoke(object);
                    boolean eligible=ContentLanguageRequestPolicy.namespaceTarget(object==null?null:object.getClass().getName(),
                        object==null?null:(String)id.invoke(object),object==null?null:(String)type.invoke(object),
                        commandHref,commandPath,commandUrl,original);
                    boolean recommendation=ContentLanguageRequestPolicy.recommendationTarget(object==null?null:object.getClass().getName(),
                        object==null?null:(String)id.invoke(object),object==null?null:(String)type.invoke(object),
                        commandHref,commandPath,commandUrl,original);
                    eligible|=recommendation;
                    selection=nonce==null?commandSelection(q.thisObject,eligible,eligible?explicitStorefront(commandPath,commandHref,commandUrl):"",
                        eligible&&!recommendation&&editorialTarget(commandPath,commandHref,commandUrl),recommendation):scope;
                    if(scope==null)scope=selection;
                    if(scope==AUTO || scope.language.isEmpty()){ContentLanguageTrace.event("CONTENT_NAMESPACE_SKIPPED","reason","FROZEN_AUTO","eligible",Boolean.toString(eligible));return;}
                    if(scope.closed || !eligible || scope.recommendation!=recommendation){traceRejected("NAMESPACE","COMMAND_CHANGED",scope);q.setThrowable(new IllegalStateException("Scoped content command changed"));return;}
                    String explicit=explicitStorefront(commandPath,commandHref,commandUrl);
                    if(!scope.sourceStorefront.isEmpty() && !explicit.isEmpty() && !scope.sourceStorefront.equals(explicit)) {
                        traceRejected("NAMESPACE","STOREFRONT_CHANGED",scope);
                        q.setThrowable(new IllegalStateException("Scoped content command storefront changed"));return;
                    }
                    Map<String,String> localized=ContentLanguageRequestPolicy.namespace(original,scope.language);
                    if(localized==null){traceRejected("NAMESPACE","PARAMETERS_CHANGED",scope);q.setThrowable(new IllegalStateException("Scoped content parameters changed"));return;}
                    localized.put(MARKER,scope.token);q.setResult(localized);namespaces.incrementAndGet();
                    ContentLanguageTrace.event("CONTENT_NAMESPACE_APPLIED","request",ContentLanguageTrace.ref("request",scope.token),"requested_language",scope.language,"scope_revision",Long.toString(scope.traceRevision),"job_ref",scope.traceJob,"query_count",Integer.toString(localized.size()));
                }catch(Throwable error){
                    fatal(error);rejected.incrementAndGet();
                    ContentLanguageTrace.failure("CACHE_NAMESPACE",error,"scope_revision",Long.toString(selection==null?-1:selection.traceRevision),"job_ref",selection==null?"none":selection.traceJob);
                    if(selection==null)selection=commandSelection(q.thisObject,false,"");
                    if(selection!=AUTO)q.setThrowable(new IllegalStateException("Scoped content command rejected"));
                }
            }
        });
        namespaceReady=true;
        HostRuntime.log("CONTENT_CACHE_NAMESPACE_INSTALLED","getter used by repository cache key; raw command fields preserved; hits=0");
    }
    private static boolean editorialGroup(String kind,String id){
        // 6.5.3's L8.j uses the fixed "music" grouping for the modern New feed.
        if("EDITORIAL_GROUPING".equals(kind))return "browse".equals(id)||"music".equals(id)||"radio".equals(id);
        if("FROM_PATH".equals(kind))return !editorialPathStorefront(id).isEmpty();
        return ("EDITORIAL_GROUPING_BY_ID".equals(kind)||"ROOM_ID".equals(kind)) && id!=null
            && id.length()<=256 && id.matches("[A-Za-z0-9_-]+(?:\\.[A-Za-z0-9_-]+)*");
    }
    /** PathRoomViewModel and its paging source use FROM_PATH rather than ROOM_ID.
     * Validate the literal target before freezing a scope; catalog, personal,
     * playback and foreign-host paths never enter this editorial boundary. */
    private static String editorialPathStorefront(String target){
        if(target==null || target.isEmpty() || target.length()>8192)return "";
        try{
            if(hasMarker(target) || !ContentLanguageRequestPolicy.namespaceTarget(null,null,null,null,target,null,Collections.emptyMap())
                    || !editorialTarget(target,null,null))return "";
            return storefrontFrom(target);
        }catch(Exception rejected){return "";}
    }
    /** Radio3/Browse group commands supply a separate map and bypass the ordinary repository cache-key getter. */
    private static void installEditorialGroups(ClassLoader loader)throws Exception{
        Class<?> owner=Class.forName("com.apple.android.music.mediaapi.repository.MediaApiRepositoryImpl",false,loader);
        Class<?> command=Class.forName("com.apple.android.music.mediaapi.repository.cmd.MediaApiQueryCmd",false,loader);
        Class<?> group=Class.forName("com.apple.android.music.mediaapi.repository.MediaApiRepository$GroupType",false,loader);
        Class<?> continuation=Class.forName("kotlin.coroutines.Continuation",false,loader);
        Method request=owner.getDeclaredMethod("getGroupResponse",command,Map.class,continuation);
        Method kind=command.getDeclaredMethod("getGroupType"),id=command.getDeclaredMethod("getGroupingId");
        if(request.getReturnType()!=Object.class || Modifier.isStatic(request.getModifiers()) || !group.isEnum()
            || kind.getReturnType()!=group || id.getReturnType()!=String.class)throw new IllegalStateException("Editorial request ABI mismatch");
        XposedBridge.hookMethod(request,new XC_MethodHook(){
            protected void beforeHookedMethod(MethodHookParam q){
                if(q.args[0]==null || !(q.args[1] instanceof Map))return; // Coroutine resumption may supply null initial arguments.
                GroupSelection captured=null;
                try{
                    Object value=kind.invoke(q.args[0]);String type=value instanceof Enum?((Enum<?>)value).name():"",identity=(String)id.invoke(q.args[0]);
                    boolean eligible=value!=null && value.getClass()==group && editorialGroup(type,identity);
                    boolean ready=finalReady&&editorialProfileReady&&ContentLanguageRuntime.isAuditedHost();
                    synchronized(ContentLanguageRequestHooks.class){
                        pruneSelections();IdentityReference probe=new IdentityReference(q.args[0],null);
                        captured=groupSelections.get(probe);
                        if(captured==null){
                            // A child room can carry an explicit display-storefront href.
                            // Its frozen source must match that exact path, not the account's
                            // storefront used by ID-only root grouping commands.
                            String source=eligible&&"FROM_PATH".equals(type)?editorialPathStorefront(identity):"";
                            captured=new GroupSelection(type,identity,selectScope(eligible&&ready,source,true));
                            groupSelections.put(new IdentityReference(q.args[0],commandsCollected),captured);
                        }
                    }
                    Scope scope=captured.scope;
                    // Only these fixed public grouping names may be emitted; room/group resource IDs remain private.
                    String selection="EDITORIAL_GROUPING".equals(type)&&eligible?identity:"other";
                    if(scope==AUTO){ContentLanguageTrace.event("CONTENT_EDITORIAL_REQUEST_SKIPPED","reason",!eligible?"TARGET_INELIGIBLE":ready?"FROZEN_AUTO":"BOUNDARY_NOT_READY",
                        "source",type,"selection",selection,"eligible",Boolean.toString(eligible));return;}
                    if(!ready || !eligible || !Objects.equals(type,captured.kind) || !Objects.equals(identity,captured.id) || scope.closed){
                        traceRejected("EDITORIAL_GROUP","COMMAND_CHANGED",scope);q.setThrowable(new IllegalStateException("Scoped editorial group changed"));return;
                    }
                    Map<?,?> original=(Map<?,?>)q.args[1];Object nonce=original.get(MARKER);
                    if(nonce!=null&&!scope.token.equals(nonce)){traceRejected("EDITORIAL_GROUP","FOREIGN_SCOPE",scope);q.setThrowable(new IllegalStateException("Scoped editorial parameters changed"));return;}
                    Map<String,String> localized=ContentLanguageRequestPolicy.namespace(original,scope.language);
                    if(localized==null){traceRejected("EDITORIAL_GROUP","PARAMETERS_CHANGED",scope);q.setThrowable(new IllegalStateException("Scoped editorial parameters changed"));return;}
                    localized.put(MARKER,scope.token);q.args[1]=localized;
                    ContentLanguageTrace.event("CONTENT_EDITORIAL_REQUEST_PREPARED","source",type,"selection",selection,"source_storefront",scope.sourceStorefront,"display_storefront",scope.storefront,
                        "language",scope.language,"scope_revision",Long.toString(scope.traceRevision),"request",ContentLanguageTrace.ref("request",scope.token),"query_count",Integer.toString(localized.size()));
                }catch(Throwable error){
                    fatal(error);ContentLanguageTrace.failure("EDITORIAL_REQUEST",error);
                    if(captured==null){synchronized(ContentLanguageRequestHooks.class){groupSelections.put(new IdentityReference(q.args[0],commandsCollected),new GroupSelection("",null,AUTO));}}
                    else if(captured.scope!=AUTO)q.setThrowable(new IllegalStateException("Scoped editorial request rejected"));
                }
            }
        });
        editorialReady=true;
        ContentLanguageEditorialRecovery.install(loader,ContentLanguageRequestHooks::editorialSelectionEnabled);
        HostRuntime.log("CONTENT_EDITORIAL_REQUEST_INSTALLED","getGroupResponse separate-map read boundary; profile=6.5.3; hits=0");
    }
    private static void traceRejected(String stage,String reason,Scope scope) {
        ContentLanguageTrace.event("CONTENT_REQUEST_REJECTED","stage",stage,"reason",reason,"request",scope==null?"none":ContentLanguageTrace.ref("request",scope.token),
            "scope_revision",Long.toString(scope==null?-1:scope.traceRevision),"job_ref",scope==null?"none":scope.traceJob);
    }
    /** Observe only allowed language parameters; never stringify request objects or bodies. */
    private static void traceRequest(String event,Scope scope,String url,String method,boolean body,Map<?,?> parameters,String reason) {
        try {
            if(url==null || url.length()>8192)return;
            URI uri=new URI(url);
            String prior="",lyrics="",script="";int lCount=0,queryCount=0;boolean marker=false;
            String query=uri.getRawQuery();
            if(query!=null)for(String part:query.split("&",129)) {
                queryCount++;int at=part.indexOf('=');
                String rawKey=at<0?part:part.substring(0,at);
                if(rawKey.length()>96)continue;
                String name=URLDecoder.decode(rawKey,"UTF-8");
                if(MARKER.equals(name)){marker=true;continue;}
                if(!name.equals("l")&&!name.equals("l[lyrics]")&&!name.equals("l[script]"))continue;
                String raw=at<0?"":part.substring(at+1);
                String value=raw.length()>192?"invalid":URLDecoder.decode(raw,"UTF-8");
                if(name.equals("l")){lCount++;prior=prior.isEmpty()?value:prior+","+value;}
                else if(name.equals("l[lyrics]"))lyrics=value;
                else script=value;
            }
            String current=prior;
            if(parameters!=null) {
                queryCount+=parameters.size();marker|=parameters.containsKey(MARKER);
                if(parameters.containsKey("l")){lCount++;Object value=parameters.get("l");current=value instanceof String?(String)value:"invalid";}
            }
            String resource="none",path=uri.getRawPath();String[] parts=path==null?new String[0]:path.split("/");
            if(parts.length>=6&&parts[1].equals("v1")&&parts[2].equals("catalog")
                &&Arrays.asList("songs","albums","artists","playlists").contains(parts[4]))
                resource=ContentLanguageTrace.ref("resource",parts[4]+":"+parts[5]);
            ContentLanguageTrace.event(event,"request",scope==null?"none":ContentLanguageTrace.ref("request",scope.token),
                "resource",resource,"path",ContentLanguageTrace.path(url),"method",method,"body",Boolean.toString(body),
                "scope_revision",Long.toString(scope==null?policyRevision:scope.traceRevision),"job_ref",scope==null?"none":scope.traceJob,
                "requested_language",scope==null?language:scope.language,"prior_language",prior,"final_language",current,
                "source_storefront",scope==null?"":scope.sourceStorefront,"display_storefront",scope==null?"":scope.storefront,"actual_storefront",storefrontFrom(url),
                "lyrics_language",lyrics,"script_language",script,"l_count",Integer.toString(lCount),"query_count",Integer.toString(queryCount),
                "marker",Boolean.toString(marker),"reason",reason,"observed",Boolean.toString(event.startsWith("CONTENT_CLIENT_")),"server_verified","false");
        } catch(Exception ignored) { /* Observing diagnostics must not reject a host request. */ }
    }
    private static void fatal(Throwable error) {
        if(error instanceof VirtualMachineError || error instanceof ThreadDeath)throw (Error)error;
    }
}
