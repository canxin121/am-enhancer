package cn.cxits.amenhancer;

import java.io.IOException;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.json.JSONArray;
import org.json.JSONObject;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * Read-only adapter for the independently inspected 6.5.2 / 6.5.3 host ABIs.
 * Uses the existing library operation manager and existing authorized MediaApi instance.
 * No database, cookie, authorization header, token, audio or original lyric file is read here.
 */
final class ContentLanguageHostSource implements ContentLanguageCache.Source {
    private static final String LIBRARY = "com.apple.android.medialibrary.library.a";
    private static final String ACCOUNT_STORE = "com.apple.android.music.storeapi.stores.AccountStore";
    private static final String ACCOUNT = "com.apple.android.music.storeapi.model.Account";
    private static final String RANGE = "com.apple.android.medialibrary.javanative.medialibrary.query.params.SVQueryRange";
    private static final String CONTINUATION = "kotlin.coroutines.Continuation";
    private static final AtomicBoolean installed = new AtomicBoolean();
    private static final AtomicLong accountGeneration = new AtomicLong();
    private static final AtomicInteger accountMutations = new AtomicInteger();
    private static final AtomicLong captures=new AtomicLong(),pages=new AtomicLong(),requests=new AtomicLong(),capabilityReads=new AtomicLong();
    private static volatile Object api;
    private static volatile Profile profile;
    private static volatile boolean accountHooksReady;
    private final ClassLoader loader;
    private final String salt;
    private final Map<String,Capability> capabilities = new HashMap<>();

    private static final class Profile {
        final String api, custom, storefront, raw, query, rx, context, suspension, storesOwner, storesGetter, storesType, consumer, dispose, resultHelper, inventoryMethod, downloadSetter;
        Profile(String api,String custom,String storefront,String raw,String query,String rx,String context,String suspension,
                String storesOwner,String storesGetter,String storesType) {
            this.api=api;this.custom=custom;this.storefront=storefront;this.raw=raw;this.query=query;this.rx=rx;
            this.context=context;this.suspension=suspension;this.storesOwner=storesOwner;this.storesGetter=storesGetter;this.storesType=storesType;
            boolean old=api.equals("s8.F"); consumer=old?"Wf.e":"dg.e";dispose=old?"f":"e";resultHelper=old?"ug.r":"Bg.s";
            inventoryMethod=old?"g":"v";downloadSetter=old?"c":"d";
        }
    }
    private static final Profile[] PROFILES = {
        new Profile("s8.F","x","N","s8.p1","G5","Sf.o","yg.g","zg.a","f1.c","d","aa.e"),
        new Profile("u8.E","v","Q","u8.o1","H5","Zf.o","Fg.i","Gg.a","A0.h","m","da.c")
    };

    ContentLanguageHostSource(ClassLoader loader,String installationSalt) {
        this.loader=Objects.requireNonNull(loader); this.salt=Objects.requireNonNull(installationSalt);
    }

    static void install(ClassLoader loader) {
        if(!installed.compareAndSet(false,true)) return;
        try {
            Class<?> account=Class.forName(ACCOUNT,false,loader), store=Class.forName(ACCOUNT_STORE,false,loader);
            List<Method> changes=Arrays.asList(store.getDeclaredMethod("markActive",account),store.getDeclaredMethod("addAccount",account),store.getDeclaredMethod("clearActive"),
                store.getDeclaredMethod("removeAccount",account),store.getDeclaredMethod("setSignedOutDsid",long.class),
                store.getDeclaredMethod("loadJsonPreferenceFile"));
            XC_MethodHook changed=new XC_MethodHook() {
                protected void beforeHookedMethod(MethodHookParam p) {
                    accountMutations.incrementAndGet();
                    accountGeneration.incrementAndGet();
                    ContentLanguageRequestHooks.invalidateCapabilities();
                    ContentLanguageRuntime.invalidateAccount();
                }
                protected void afterHookedMethod(MethodHookParam p) {
                    accountGeneration.incrementAndGet(); accountMutations.decrementAndGet();
                    ContentLanguageRequestHooks.invalidateCapabilities();
                    ContentLanguageRuntime.invalidateAccount();
                }
            };
            for(Method method:changes) XposedBridge.hookMethod(method,changed);
            // Observe a library reset before its queued operation; never request a reset ourselves.
            Class<?> nativeLibrary=Class.forName("com.apple.android.medialibrary.javanative.medialibrary.library.SVMediaLibrary$SVMediaLibraryNative",false,loader);
            XposedBridge.hookMethod(nativeLibrary.getDeclaredMethod("reset"),new XC_MethodHook() {
                protected void beforeHookedMethod(MethodHookParam p) {
                    accountMutations.incrementAndGet(); accountGeneration.incrementAndGet(); ContentLanguageRequestHooks.invalidateCapabilities(); ContentLanguageRuntime.invalidateLibrary();
                }
                protected void afterHookedMethod(MethodHookParam p) {
                    accountGeneration.incrementAndGet(); accountMutations.decrementAndGet(); ContentLanguageRequestHooks.invalidateCapabilities(); ContentLanguageRuntime.invalidateAccount();
                }
            });
            accountHooksReady=true;
        } catch(Throwable error) { fatal(error); HostRuntime.log("CONTENT_ACCOUNT_OBSERVER_UNAVAILABLE",error.getClass().getSimpleName()); }
        for(Profile candidate:PROFILES) {
            try {
                Class<?> owner=Class.forName(candidate.api,false,loader), continuation=Class.forName(CONTINUATION,false,loader);
                Method custom=owner.getDeclaredMethod(candidate.custom,String.class,Map.class,continuation);
                Method sf=owner.getDeclaredMethod(candidate.storefront,continuation);
                Class<?> raw=Class.forName(candidate.raw,false,loader);
                raw.getDeclaredConstructor(String.class,continuation,owner);
                // The generated Function1 bridge is erased in DEX even though JADX
                // prints invoke(Continuation). Its constructor retains the typed ABI.
                Method rawInvoke=raw.getDeclaredMethod("invoke",Object.class);
                if(rawInvoke.getReturnType()!=Object.class) throw new IllegalStateException("Raw request ABI mismatch");
                if(custom.getReturnType()!=Object.class || sf.getReturnType()!=Object.class) throw new IllegalStateException("Media API ABI mismatch");
                Class<?> query=Class.forName(candidate.query+".g",false,loader);
                Method scan=Class.forName(LIBRARY,false,loader).getDeclaredMethod(candidate.inventoryMethod,query);
                if(!scan.getReturnType().getName().equals(candidate.rx)) throw new IllegalStateException("Inventory ABI mismatch");
                Class.forName(candidate.query+".h",false,loader).getDeclaredMethod(candidate.downloadSetter,Class.forName(candidate.query+".g$a",false,loader));
                XposedBridge.hookAllConstructors(owner,new XC_MethodHook() {
                    protected void afterHookedMethod(MethodHookParam p) {
                        if(!p.hasThrowable()) {
                            api=p.thisObject; profile=candidate;
                            long captured=captures.incrementAndGet();
                            if(captured<=3) HostRuntime.log("CONTENT_SOURCE_CAPTURED","profile="+candidate.api+" capture_count="+captured+" live_validation=false");
                        }
                    }
                });
                profile=candidate;
                HostRuntime.log("CONTENT_SOURCE_ADAPTER_INSTALLED","profile="+candidate.api+" inventory=local-native-index capture_hits=0 live_validation=false");
            } catch(ClassNotFoundException absent) { /* Version-specific profile is absent. */ }
            catch(Throwable error) { fatal(error); HostRuntime.log("CONTENT_SOURCE_ADAPTER_UNAVAILABLE",error.getClass().getSimpleName()); }
        }
    }

    static android.os.Bundle diagnostics() {
        android.os.Bundle result=new android.os.Bundle();
        result.putBoolean("accountObserverReady",accountHooksReady); result.putBoolean("apiCaptured",api!=null);
        result.putLong("captures",captures.get());result.putLong("pages",pages.get());result.putLong("requests",requests.get());
        result.putLong("capabilityResponses",capabilityReads.get());return result;
    }

    public String accountNamespace() throws Exception {
        Profile p=requireProfile();
        if(!accountHooksReady || accountMutations.get()!=0) throw new HostNotReadyException();
        final long generation=accountGeneration.get();
        // The existing store singleton is accessed through its typed field. This does not
        // construct a second account store, read credential files, or fetch authentication values.
        Class<?> owner=type(p.storesOwner), storesType=type(p.storesType);
        Object stores=null;
        for(Field field:owner.getDeclaredFields()) {
            if(Modifier.isStatic(field.getModifiers()) && field.getType()==storesType) {
                field.setAccessible(true); stores=field.get(null); break;
            }
        }
        if(stores==null) throw new HostNotReadyException();
        Object store=call(stores,"a");
        if(!Boolean.TRUE.equals(call(store,"isLoggedIn"))) throw new AuthorizationRequiredException();
        Object active=call(store,"activeAccount");
        if(active==null) throw new AuthorizationRequiredException();
        long dsid=((Number)call(active,"getDsid")).longValue();
        if(dsid<=0) throw new AuthorizationRequiredException();
        String storefront=text(call(active,"getStoreFront"));
        String incarnation=ContentLanguageRuntime.libraryIncarnation();
        if(incarnation==null || incarnation.isEmpty()) throw new HostNotReadyException();
        if(accountMutations.get()!=0 || generation!=accountGeneration.get()) throw new AccountChangedException();
        return ContentLanguageCache.digest(salt+"\n"+incarnation+"\n"+dsid+"\n"+storefront);
    }

    public ContentLanguageCache.Page scan(String scope,String cursor,int limit) throws Exception {
        if(!"library".equals(scope) && !"downloads".equals(scope)) throw new UnsupportedScopeException();
        if(limit<1 || limit>ContentLanguageCache.PAGE_SIZE) throw new IllegalArgumentException("Invalid inventory page size");
        final String expectedAccount=accountNamespace(); final long generation=accountGeneration.get();
        final long policy=ContentLanguageRuntime.sourceGeneration();
        Profile p=requireProfile();
        Object library=type(LIBRARY).getDeclaredMethod("W").invoke(null);
        if(library==null || !Boolean.TRUE.equals(call(library,"isReady"))) throw new HostNotReadyException();
        ContentLanguageSourcePolicy.Cursor checkpoint=new ContentLanguageSourcePolicy.Cursor(cursor);
        Object builder=type(p.query+".f$a").getDeclaredConstructor().newInstance();
        Class<?> mediaType=type(p.query+".g$c");
        Object songType=mediaType.getField("MediaTypeSong").get(null);
        call(builder,"c",new Class<?>[]{mediaType},songType);
        Object query=call(builder,"a");
        Class<?> downloadType=type(p.query+".g$a");
        call(query,p.downloadSetter,new Class<?>[]{downloadType},downloadType.getField("downloads".equals(scope)?"Downloaded":"None").get(null));
        Object rangeOwner=call(query,"h");
        Field rangeField=rangeOwner.getClass().getDeclaredField("b");
        if(rangeField.getType()!=type(RANGE)) throw new IllegalStateException("Range ABI mismatch");
        rangeField.setAccessible(true);
        Object oldRange=rangeField.get(rangeOwner);
        Object range=type(RANGE).getDeclaredConstructor(int.class,int.class).newInstance(checkpoint.offset,limit);
        rangeField.set(rangeOwner,range);
        releasePointer(oldRange);
        Object results=null;
        try {
            // The version-specific entry schedules the genuine read on the host executor.
            Object single=call(library,p.inventoryMethod,new Class<?>[]{type(p.query+".g")},query);
            results=awaitLibrary(single,p);
            checkCurrent(expectedAccount,generation,policy);
            if(results==null) throw new IOException("Empty inventory response");
            int count,cloud,downloads;
            ArrayList<ContentLanguageCache.Item> items=new ArrayList<>();
            // release() synchronizes on this wrapper; keep its native pointer alive while
            // copying the page. A released wrapper returns count=0, which is not an empty library.
            synchronized(results) {
                if(Boolean.TRUE.equals(call(results,"g"))) throw new InventoryChangedException();
                count=((Number)call(results,"getItemCount")).intValue();
                cloud=((Number)call(results,"l")).intValue(); downloads=((Number)call(results,"k")).intValue();
                if(count<0 || count>limit) throw new IOException("Inventory page exceeded requested range");
                if(!checkpoint.matches(cloud,downloads)) throw new InventoryChangedException();
                Set<String> identities=new HashSet<>();
                for(int i=0;i<count;i++) {
                    Object song=call(results,"getItemAtIndex",new Class<?>[]{int.class},i);
                    if(song==null) throw new IOException("Missing inventory model");
                    boolean supportedSong=song.getClass().getName().equals("com.apple.android.music.model.Song")
                        && ((Number)call(song,"getContentType")).intValue()==1;
                    long persistent=((Number)call(song,"getPersistentId")).longValue();
                    if(persistent==0 || !identities.add(Long.toString(persistent))) throw new IOException("Ambiguous local identity");
                    String catalog=supportedSong?text(call(song,"getSubscriptionStoreId")):"";
                    if(!ContentLanguageSourcePolicy.catalogId(catalog)) catalog="";
                    boolean downloaded="downloads".equals(scope) || Boolean.TRUE.equals(call(song,"isDownloaded"));
                    boolean preserve=!supportedSong || Boolean.TRUE.equals(call(song,"hasCustomLyrics"))
                        || Boolean.TRUE.equals(call(song,"isArtistUploadedContent"))
                        || !explicitSubscription(results,i,persistent,catalog);
                    items.add(new ContentLanguageCache.Item("library:"+persistent,catalog,"",downloaded,preserve,
                        text(call(song,"getTitle")),supportedSong?text(call(song,"getArtistName")):"",supportedSong?text(call(song,"getCollectionName")):""));
                }
                if(Boolean.TRUE.equals(call(results,"g")) || count!=((Number)call(results,"getItemCount")).intValue()
                    || cloud!=((Number)call(results,"l")).intValue() || downloads!=((Number)call(results,"k")).intValue())
                    throw new InventoryChangedException();
            }
            checkCurrent(expectedAccount,generation,policy);
            boolean complete=count<limit;
            if(pages.incrementAndGet()<=6) HostRuntime.log("CONTENT_INVENTORY_PAGE","scope="+scope+" count="+count+" exhausted="+complete+" source=host-native-index");
            return new ContentLanguageCache.Page(items,complete?"":ContentLanguageSourcePolicy.Cursor.next(checkpoint.offset+count,cloud,downloads),complete);
        } finally {
            if(results!=null) try { call(results,"release"); } catch(Exception ignored) {}
            // The range belongs to this query object, whose host finalizer owns deallocation.
            // It is not released here while an asynchronous host operation may still use it.
        }
    }

    public ContentLanguageCache.Result fetch(ContentLanguageCache.Item item,String language,boolean force) throws Exception {
        long capabilityEpoch=ContentLanguageRequestHooks.capabilityEpoch();
        if(item.preserveOriginal) return unavailable(item,language,ContentLanguageCache.Outcome.CUSTOM_PRESERVED);
        if(!ContentLanguageSourcePolicy.catalogId(item.catalogId)) return unavailable(item,language,ContentLanguageCache.Outcome.UNMATCHED);
        String expectedAccount=accountNamespace(); long generation=accountGeneration.get();
        long policy=ContentLanguageRuntime.sourceGeneration();
        try {
            Object client=requireApi(); Profile p=requireProfile();
            String storefront=text(await(client,p.storefront,new Class<?>[0],new Object[0]));
            if(!storefront.matches("[a-z]{2}")) throw new HostNotReadyException();
            if(!item.storefront.isEmpty() && !item.storefront.equals(storefront)) return unavailable(item,language,ContentLanguageCache.Outcome.UNMATCHED);
            checkCurrent(expectedAccount,generation,policy);
            Capability capability=capability(client,storefront,expectedAccount,force,policy);
            checkCurrent(expectedAccount,generation,policy);
            if(!ContentLanguageRequestHooks.publishCapabilities(capabilityEpoch,storefront,capability.supported,capability.created))throw new AccountChangedException();
            String negotiated=ContentLanguageSourcePolicy.negotiate(language,capability.supported);
            if(negotiated.isEmpty()) return unavailable(item,language,ContentLanguageCache.Outcome.OFFICIAL_UNAVAILABLE);
            checkCurrent(expectedAccount,generation,policy);
            String path="/v1/catalog/"+storefront+"/songs/"+item.catalogId;
            Names baseline=names(client,path,capability.defaultLanguage,item.catalogId);
            checkCurrent(expectedAccount,generation,policy);
            Names selected=negotiated.equals(capability.defaultLanguage)?baseline:names(client,path,negotiated,item.catalogId);
            checkCurrent(expectedAccount,generation,policy);
            boolean defaultMatch=ContentLanguageSourcePolicy.baselineMatches(item.originalTitle,item.originalArtist,item.originalAlbum,
                baseline.title,baseline.artist,baseline.album);
            boolean selectedMatch=ContentLanguageSourcePolicy.baselineMatches(item.originalTitle,item.originalArtist,item.originalAlbum,
                selected.title,selected.artist,selected.album);
            if(!defaultMatch && !selectedMatch) return unavailable(item,language,ContentLanguageCache.Outcome.CUSTOM_PRESERVED);
            return new ContentLanguageCache.Result(ContentLanguageCache.Outcome.SUPPORTED_RESPONSE,item.catalogId,storefront,language,"",
                selected.title,selected.artist,selected.album,"apple-catalog;negotiated="+negotiated+";original="+(defaultMatch?"default":"selected")+";field-language=unknown");
        } catch(AuthorizationRequiredException e) { return unavailable(item,language,ContentLanguageCache.Outcome.AUTH_REQUIRED); }
        catch(ContentMissingException e) { return unavailable(item,language,ContentLanguageCache.Outcome.OFFICIAL_UNAVAILABLE); }
        catch(IdentityMismatchException e) { return unavailable(item,language,ContentLanguageCache.Outcome.UNMATCHED); }
        catch(TimeoutException e) { return unavailable(item,language,ContentLanguageCache.Outcome.WAITING_NETWORK); }
        catch(IOException e) { return unavailable(item,language,ContentLanguageCache.Outcome.WAITING_NETWORK); }
    }

    /** Called under the result wrapper lock; only the freshly returned entity shared_ptr is released. */
    private boolean explicitSubscription(Object results,int index,long expectedPersistent,String expectedCatalog) throws Exception {
        if(!ContentLanguageSourcePolicy.catalogId(expectedCatalog)) return false;
        Object resultPointer=call(results,"m");
        if(resultPointer==null) throw new InventoryChangedException();
        Object nativeResults=call(resultPointer,"get");
        if(nativeResults==null) throw new InventoryChangedException();
        Object reference=call(nativeResults,"getItemAtIdx",new Class<?>[]{int.class},index);
        try {
            if(reference==null) throw new InventoryChangedException();
            Object entity=call(reference,"get");
            if(entity==null || ((Number)call(entity,"persistentID")).longValue()!=expectedPersistent) throw new InventoryChangedException();
            // DEX converter: property32(200) selects the original playback endpoint;
            // property64(1) supplies subscriptionStoreId. Do not trust the converted
            // endpoint because UNKNOWN may be normalized to SUBSCRIPTION by fallback.
            int endpoint=((Number)call(entity,"get32BitNumericProperty",new Class<?>[]{int.class},200)).intValue();
            long catalog=((Number)call(entity,"get64BitNumericProperty",new Class<?>[]{int.class},1)).longValue();
            return ContentLanguageSourcePolicy.explicitSubscription(endpoint,catalog,expectedCatalog);
        } finally { releasePointer(reference); }
    }

    private Capability capability(Object client,String storefront,String account,boolean force,long policy) throws Exception {
        String key=account+":"+storefront;
        Capability existing=capabilities.get(key);
        if(existing!=null && System.currentTimeMillis()-existing.created<600000L && (!force || existing.policy==policy)) return existing;
        Profile p=requireProfile(); Class<?> continuation=type(CONTINUATION);
        // This exact generated host lambda returns raw JSON without losing storefront
        // capability attributes in the host's generic MediaEntity serializer.
        Object raw=type(p.raw).getDeclaredConstructor(String.class,continuation,type(p.api))
            .newInstance("https://amp-api.music.apple.com/v1/storefronts/"+storefront,null,client);
        Object result=await(raw,"invoke",new Class<?>[0],new Object[0],true);
        if(!(result instanceof String)) throw new HostNotReadyException();
        String json=(String)result;
        if(json.length()>262144) throw new IOException("Oversized storefront response");
        if(json.startsWith("ERROR handling raw request code: ")) {
            int status=Integer.parseInt(json.substring("ERROR handling raw request code: ".length()).trim());
            checkStatus(status);
        }
        JSONObject root=new JSONObject(json); checkJsonErrors(root);
        JSONArray data=root.optJSONArray("data");
        if(data==null || data.length()!=1) throw new CapabilityUnavailableException();
        JSONObject entity=data.getJSONObject(0);
        if(!storefront.equals(entity.optString("id")) || !"storefronts".equals(entity.optString("type"))) throw new CapabilityUnavailableException();
        JSONObject attrs=entity.getJSONObject("attributes");
        JSONArray tags=attrs.optJSONArray("supportedLanguageTags");
        if(tags==null || tags.length()<1 || tags.length()>64) throw new CapabilityUnavailableException();
        LinkedHashSet<String> supported=new LinkedHashSet<>();
        for(int i=0;i<tags.length();i++) {
            String tag=ContentLanguageSourcePolicy.tag(tags.getString(i));
            if(tag.isEmpty()) throw new CapabilityUnavailableException();
            supported.add(tag);
        }
        String defaultLanguage=ContentLanguageSourcePolicy.tag(attrs.optString("defaultLanguageTag"));
        if(!supported.contains(defaultLanguage)) throw new CapabilityUnavailableException();
        Capability fresh=new Capability(defaultLanguage,supported,policy); capabilities.clear(); capabilities.put(key,fresh);
        if(capabilityReads.incrementAndGet()<=6) HostRuntime.log("CONTENT_STOREFRONT_CAPABILITY","default="+defaultLanguage+" supported="+supported.toString());
        return fresh;
    }

    private Names names(Object client,String path,String language,String expectedId) throws Exception {
        try(ContentLanguageRequestHooks.Scope scope=ContentLanguageRequestHooks.begin(language,path)) {
            requests.incrementAndGet();
            Map<String,String> parameters=scope.parameters(Collections.emptyMap());
            // MediaApiImpl's custom-path call accepts a CATALOG-RELATIVE suffix. The
            // verified 6.5.2 t8.D.b / 6.5.3 v8.D.d add /v1/catalog/{storefront}/ themselves.
            // Passing the final path here would duplicate that prefix and never hit the scope.
            Object response=await(client,requireProfile().custom,new Class<?>[]{String.class,Map.class},new Object[]{"songs/"+expectedId,parameters});
            if(!scope.finalObserved()) throw new HostBoundaryUnavailableException();
            if(response==null) throw new IOException("Empty catalog response");
            Object status=call(response,"getHttpStatusCode"); if(status instanceof Number) checkStatus(((Number)status).intValue());
            Object errors=call(response,"getErrors");
            if(errors!=null && Array.getLength(errors)>0) {
                for(int i=0;i<Array.getLength(errors);i++) {
                    Object value=call(Array.get(errors,i),"getStatus");
                    if(value instanceof Number) checkStatus(((Number)value).intValue());
                }
                throw new IOException("Catalog response contains errors");
            }
            Object data=call(response,"getData");
            if(data==null || Array.getLength(data)!=1) throw new ContentMissingException();
            Object entity=Array.get(data,0);
            if(!expectedId.equals(text(call(entity,"getId"))) || !"songs".equals(text(call(entity,"getType")))) throw new IdentityMismatchException();
            Object attributes=call(entity,"getAttributes");
            if(attributes==null) throw new ContentMissingException();
            Names value=new Names(text(call(attributes,"getName")),text(call(attributes,"getArtistName")),text(call(attributes,"getAlbumName")));
            if(value.title.isEmpty()) throw new ContentMissingException();
            return value;
        }
    }

    private Object await(Object receiver,String method,Class<?>[] prefix,Object[] arguments) throws Exception {
        return await(receiver,method,prefix,arguments,false);
    }

    private Object await(Object receiver,String method,Class<?>[] prefix,Object[] arguments,boolean erasedContinuationParameter) throws Exception {
        Profile p=requireProfile(); Class<?> continuation=type(CONTINUATION);
        Object empty=type(p.context).getDeclaredField("a").get(null);
        Object suspended=type(p.suspension).getField("COROUTINE_SUSPENDED").get(null);
        Method getContext=continuation.getMethod("getContext");
        if(!getContext.getReturnType().isInstance(empty)) throw new IllegalStateException("Coroutine context ABI mismatch");
        CountDownLatch completion=new CountDownLatch(1); AtomicReference<Object> answer=new AtomicReference<>();
        final long policy=ContentLanguageRuntime.sourceGeneration();
        Object callback=Proxy.newProxyInstance(loader,new Class<?>[]{continuation},(proxy,m,args)-> {
            if(m.getName().equals("getContext")) return empty;
            if(m.getName().equals("resumeWith")) { answer.set(args[0]); completion.countDown(); return null; }
            if(m.getName().equals("toString")) return "AMEnhancerContentContinuation";
            if(m.getName().equals("hashCode")) return System.identityHashCode(proxy);
            if(m.getName().equals("equals")) return proxy==args[0];
            throw new UnsupportedOperationException("Unexpected continuation member");
        });
        Class<?>[] signature=Arrays.copyOf(prefix,prefix.length+1);
        signature[prefix.length]=erasedContinuationParameter?Object.class:continuation;
        Object[] callArguments=Arrays.copyOf(arguments,arguments.length+1); callArguments[arguments.length]=callback;
        Object value;
        try { value=receiver.getClass().getMethod(method,signature).invoke(receiver,callArguments); }
        catch(InvocationTargetException failure) { throw cleanFailure(failure.getCause()); }
        if(value==suspended) {
            awaitCompletion(completion,policy);
            value=answer.get();
        }
        // The host's own ResultKt.throwOnFailure handles its obfuscated Result.Failure.
        try { type(p.resultHelper).getMethod("b",Object.class).invoke(null,value); }
        catch(InvocationTargetException failure) { throw cleanFailure(failure.getCause()); }
        return value;
    }

    private Object awaitLibrary(Object single,Profile p) throws Exception {
        Class<?> consumer=type(p.consumer);
        consumer.getMethod("accept",Object.class);
        CountDownLatch completed=new CountDownLatch(1);
        AtomicReference<Object> answer=new AtomicReference<>(); AtomicReference<Throwable> error=new AtomicReference<>();
        AtomicBoolean expired=new AtomicBoolean(); final Object gate=new Object();
        Object success=Proxy.newProxyInstance(loader,new Class<?>[]{consumer},(proxy,m,args)-> {
            if(m.getName().equals("accept")) {
                synchronized(gate) {
                    if(expired.get()) { if(args[0]!=null) try { call(args[0],"release"); } catch(Exception ignored) {} }
                    else { answer.set(args[0]); completed.countDown(); }
                }
                return null;
            }
            return objectMember(proxy,m,args);
        });
        Object failed=Proxy.newProxyInstance(loader,new Class<?>[]{consumer},(proxy,m,args)-> {
            if(m.getName().equals("accept")) {
                synchronized(gate) { if(!expired.get()) { error.set((Throwable)args[0]); completed.countDown(); } }
                return null;
            }
            return objectMember(proxy,m,args);
        });
        Object subscription=call(single,"k",new Class<?>[]{consumer,consumer},success,failed);
        boolean delivered=false;
        try {
            awaitCompletion(completed,ContentLanguageRuntime.sourceGeneration());
            if(error.get()!=null) throw cleanFailure(error.get());
            delivered=true; return answer.get();
        } finally {
            synchronized(gate) {
                expired.set(true);
                if(!delivered && answer.get()!=null) try { call(answer.get(),"release"); } catch(Exception ignored) {}
            }
            if(subscription!=null) try { call(subscription,p.dispose); } catch(Exception ignored) {}
        }
    }
    private static final class Capability {
        final String defaultLanguage; final Set<String> supported; final long policy,created=System.currentTimeMillis();
        Capability(String language,Set<String> supported,long policy) { this.defaultLanguage=language; this.supported=Collections.unmodifiableSet(supported);this.policy=policy; }
    }
    private static final class Names {
        final String title,artist,album;
        Names(String title,String artist,String album) { this.title=title;this.artist=artist;this.album=album; }
    }
    private void checkCurrent(String expected,long generation,long policy) throws Exception {
        if(!ContentLanguageRuntime.sourceGenerationCurrent(policy)) throw new CancellationException();
        if(generation!=accountGeneration.get() || !expected.equals(accountNamespace())) throw new AccountChangedException();
    }
    private static void awaitCompletion(CountDownLatch signal,long policy) throws Exception {
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(45);
        while(!signal.await(250,TimeUnit.MILLISECONDS)) {
            if(!ContentLanguageRuntime.sourceGenerationCurrent(policy)) throw new CancellationException();
            if(System.nanoTime()>=deadline) throw new TimeoutException();
        }
        if(!ContentLanguageRuntime.sourceGenerationCurrent(policy)) throw new CancellationException();
    }
    private static Object objectMember(Object proxy,Method method,Object[] args) {
        if(method.getName().equals("toString")) return "AMEnhancerInventoryObserver";
        if(method.getName().equals("hashCode")) return System.identityHashCode(proxy);
        if(method.getName().equals("equals")) return proxy==args[0];
        throw new UnsupportedOperationException("Unexpected observer member");
    }
    private static ContentLanguageCache.Result unavailable(ContentLanguageCache.Item item,String language,ContentLanguageCache.Outcome outcome) {
        return ContentLanguageCache.Result.unavailable(item,language,outcome);
    }
    private Class<?> type(String name) throws ClassNotFoundException { return Class.forName(name,false,loader); }
    private static Profile requireProfile() throws HostNotReadyException { Profile p=profile; if(p==null) throw new HostNotReadyException(); return p; }
    private static Object requireApi() throws HostNotReadyException { Object value=api; if(value==null) throw new HostNotReadyException(); return value; }
    private static Object call(Object target,String method) throws Exception { return call(target,method,new Class<?>[0]); }
    private static Object call(Object target,String method,Class<?>[] signature,Object...arguments) throws Exception {
        try { return target.getClass().getMethod(method,signature).invoke(target,arguments); }
        catch(InvocationTargetException failure) { throw cleanFailure(failure.getCause()); }
    }
    private static void releasePointer(Object value) { if(value!=null) try { call(value,"deallocate"); } catch(Exception ignored) {} }
    private static String text(Object value) { return value instanceof String?(String)value:""; }
    private static Exception cleanFailure(Throwable failure) {
        fatal(failure);
        if(failure instanceof InvocationTargetException) return cleanFailure(((InvocationTargetException)failure).getCause());
        if(failure!=null && failure.getClass().getName().equals("com.apple.android.music.model.ServerException")) {
            try {
                Object code=failure.getClass().getMethod("getErrorCode").invoke(failure);
                if(code instanceof Number) {
                    int status=((Number)code).intValue();
                    if(status==401 || status==403) return new AuthorizationRequiredException();
                    if(status==404) return new ContentMissingException();
                }
            } catch(Exception ignored) {}
            return new IOException("Host catalog request failed");
        }
        return failure instanceof Exception?(Exception)failure:new IOException("Host request failed");
    }
    private static void checkStatus(int status) throws Exception {
        if(status==401 || status==403) throw new AuthorizationRequiredException();
        if(status==404) throw new ContentMissingException();
        if(status>=400) throw new IOException("Host HTTP response unavailable");
    }
    private static void checkJsonErrors(JSONObject response) throws Exception {
        JSONArray errors=response.optJSONArray("errors");
        if(errors!=null && errors.length()>0) {
            for(int i=0;i<errors.length();i++) checkStatus(errors.getJSONObject(i).optInt("status",500));
            throw new IOException("Storefront response contains errors");
        }
    }
    private static void fatal(Throwable failure) { if(failure instanceof VirtualMachineError || failure instanceof ThreadDeath) throw (Error)failure; }
    static final class HostNotReadyException extends Exception {}
    static final class HostBoundaryUnavailableException extends Exception {}
    static final class CapabilityUnavailableException extends Exception {}
    static final class AuthorizationRequiredException extends Exception {}
    static final class ContentMissingException extends Exception {}
    static final class IdentityMismatchException extends Exception {}
    static final class AccountChangedException extends Exception {}
    static final class InventoryChangedException extends Exception {}
    static final class UnsupportedScopeException extends Exception {}
}
