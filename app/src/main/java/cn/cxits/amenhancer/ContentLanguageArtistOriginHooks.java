package cn.cxits.amenhancer;

import java.lang.ref.WeakReference;
import java.io.Serializable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** Retains an existing catalog Artist origin across audited library overlays.
 * This supplies an acquisition identity, never a library alias or display grant. */
final class ContentLanguageArtistOriginHooks {
    private static final String MODEL="com.apple.android.music.mediaapi.models.";
    private static final String PROFILE="com.apple.android.music.profiles.";
    private static final String BEFORE="cn.cxits.amenhancer.artist.catalog.origin.before";
    private static final String SETTER_BEFORE=BEFORE+".setter";
    private static final String MERGE_SCOPE=BEFORE+".scope";
    private static final String MERGER="A8.C";
    private static final int LIMIT=128,MAX_LABEL=4096;
    private static final Object lock=new Object();
    private static final List<Origin> origins=new ArrayList<>();
    private static final AtomicInteger failures=new AtomicInteger();
    private static final AtomicInteger observations=new AtomicInteger();
    private static final ThreadLocal<MergeScope> merging=new ThreadLocal<>();
    private static volatile Contract contract;
    private static boolean attempted;

    private ContentLanguageArtistOriginHooks() { }

    /** Caller owns the independent exact 6.5.3 / 1599 host profile gate. */
    static void installVerified653(ClassLoader loader) {
        synchronized(lock){if(attempted)return;attempted=true;}
        try {
            final Contract loaded=new Contract(loader);
            XposedBridge.hookMethod(loaded.merge,new XC_MethodHook(){
                protected void beforeHookedMethod(MethodHookParam q) {
                    q.setObjectExtra(BEFORE,null);
                    Object owner=null;
                    try {
                        if(!current(loaded,ContentLanguageRuntime.sourceGeneration())
                                ||q.thisObject==null||q.thisObject.getClass()!=loaded.viewModel
                                ||q.args==null||q.args.length!=1)return;
                        owner=loaded.data.invoke(q.thisObject);
                        long epoch=ContentLanguageRuntime.sourceGeneration();
                        Snapshot before=read(loaded,owner);
                        if(before==null||!current(loaded,epoch)){
                            forget(owner);traceRejected(loaded,owner,current(loaded,epoch)?"ORIGINAL_STATE_UNAVAILABLE":"CONTEXT_CHANGED");return;
                        }
                        boolean retained;
                        synchronized(lock){
                            prune(epoch);
                            Origin previous=find(owner);
                            retained=previous!=null&&previous.matches(before,epoch);
                            forgetLocked(owner);
                        }
                        // A native conversion starts with library attributes,
                        // even when its nullable isFromLibrary flag is absent.
                        if(!retained&&(before.decorated||before.persistent!=0||!before.cloud.isEmpty())){
                            traceCandidate(before,before.decorated?"EXISTING_LIBRARY_DECORATOR":before.persistent!=0?"EXISTING_PID":"EXISTING_CLOUD_ALIAS");return;
                        }
                        Object input=q.args[0];
                        if(input!=null&&!loaded.entity.isInstance(input))return;
                        Object expected=input==null?null:loaded.libraryAttributes.invoke(input);
                        if(expected!=null&&!loaded.library.isInstance(expected))return;
                        q.setObjectExtra(BEFORE,new Pending(q.thisObject,input,expected,before,epoch));
                        traceCandidate(before,retained?"VALID_RETAINED_ORIGIN":"UNDECORATED_CATALOG_ORIGIN");
                    } catch(Throwable failure){forget(owner);report("before",failure);}
                }
                protected void afterHookedMethod(MethodHookParam q) {
                    Object value=q.getObjectExtra(BEFORE);q.setObjectExtra(BEFORE,null);
                    if(!(value instanceof Pending))return;
                    Pending pending=(Pending)value;Object owner=pending.before.owner.get();
                    try {
                        forget(owner);
                        if(owner==null||q.hasThrowable()||!current(loaded,pending.epoch)
                                ||q.thisObject!=pending.viewModel.get()||q.args==null||q.args.length!=1
                                ||q.args[0]!=pending.input.get()||loaded.data.invoke(q.thisObject)!=owner)return;
                        Object expected=pending.expected.get();
                        // Null removes an overlay and needs no retained origin.
                        if(expected==null||loaded.libraryAttributes.invoke(q.args[0])!=expected)return;
                        Snapshot after=read(loaded,owner);
                        if(after==null||after.decorator.get()!=expected||!pending.before.sameOriginal(after)
                                ||!current(loaded,pending.epoch))return;
                        synchronized(lock){
                            if(!current(loaded,pending.epoch))return;
                            prune(pending.epoch);forgetLocked(owner);
                            while(origins.size()>=LIMIT)origins.remove(0);
                            origins.add(new Origin(after,pending.epoch));
                        }
                        ContentLanguageTrace.event("CONTENT_ARTIST_ORIGIN","stage","retained",
                            "source","favorite_overlay","resource",ContentLanguageTrace.ref("resource","artists:"+after.catalog),"visual_verified","false");
                    } catch(Throwable failure){forget(owner);report("after",failure);}
                }
            });
            XposedBridge.hookMethod(loaded.repositoryMerge,new XC_MethodHook(){
                protected void beforeHookedMethod(MethodHookParam q){
                    MergeScope frame=new MergeScope(merging.get(),ContentLanguageRuntime.sourceGeneration());
                    q.setObjectExtra(MERGE_SCOPE,frame);merging.set(frame);
                    try{
                        if(!current(loaded,frame.epoch)||frame.depth>32||q.args==null||q.args.length!=5)return;
                        Object owner=q.args[0],input=q.args[1],continuation=q.args[4];
                        if(continuation!=null&&continuation.getClass()==loaded.resume){
                            int label=loaded.resumeLabel.getInt(continuation);
                            if((label&Integer.MIN_VALUE)!=0){
                                int step=label&Integer.MAX_VALUE;
                                if(step<1||step>5||q.args[0]!=null||q.args[1]!=null||q.args[2]!=null||q.args[3]!=null)return;
                                owner=loaded.resumeOwner.get(continuation);input=loaded.resumeInput.get(continuation);
                            }
                        }
                        if(owner==null||owner.getClass()!=loaded.artist||input==null||!loaded.entity.isInstance(input))return;
                        frame.owner=new WeakReference<>(owner);frame.input=new WeakReference<>(input);
                        Snapshot entry=read(loaded,owner);
                        if(entry==null)return;
                        Object expected=loaded.libraryAttributes.invoke(input);
                        if(expected==null||!loaded.library.isInstance(expected)||loaded.libraryAttributes.invoke(input)!=expected
                                ||!current(loaded,frame.epoch))return;
                        frame.entry=entry;frame.expected=new WeakReference<>(expected);frame.valid=true;
                    }catch(Throwable failure){frame.valid=false;report("merge_scope_before",failure);}
                }
                protected void afterHookedMethod(MethodHookParam q){
                    Object value=q.getObjectExtra(MERGE_SCOPE);q.setObjectExtra(MERGE_SCOPE,null);
                    if(!(value instanceof MergeScope)){merging.remove();return;}
                    MergeScope frame=(MergeScope)value;Object owner=frame.owner.get();
                    try{
                        if(q.hasThrowable()||merging.get()!=frame){forget(owner);return;}
                        if(frame.used){
                            Snapshot after=read(loaded,owner);
                            if(after==null||!scopeCurrent(loaded,frame,owner,frame.expected.get())
                                    ||!frame.entry.sameOriginal(after)||after.decorator.get()!=frame.expected.get())forget(owner);
                        }
                    }catch(Throwable failure){forget(owner);report("merge_scope_after",failure);}
                    finally{
                        frame.valid=false;
                        // A suspended invocation is finished on this thread.
                        // Its next resume must create a new scope from A8.m.
                        if(merging.get()==frame){if(frame.previous==null)merging.remove();else merging.set(frame.previous);}
                        else merging.remove();
                    }
                }
            });
            // 6.5.3 A8.C.d assigns the native decorator to its unchanged first
            // (catalog) owner at DEX PC 0x02bf. The setter is synchronous even
            // when the surrounding merger resumed after a suspension.
            XposedBridge.hookMethod(loaded.librarySetter,new XC_MethodHook(){
                protected void beforeHookedMethod(MethodHookParam q) {
                    q.setObjectExtra(SETTER_BEFORE,null);Object owner=q.thisObject;
                    try {
                        long epoch=ContentLanguageRuntime.sourceGeneration();
                        if(!current(loaded,epoch)||owner==null||owner.getClass()!=loaded.artist
                                ||q.args==null||q.args.length!=1||q.args[0]==null||!loaded.library.isInstance(q.args[0]))return;
                        MergeScope frame=merging.get();
                        if(frame==null||frame.used||!scopeCurrent(loaded,frame,owner,q.args[0]))return;
                        Snapshot before=read(loaded,owner);
                        if(before==null||!frame.entry.sameState(before)||!scopeCurrent(loaded,frame,owner,q.args[0])){
                            frame.valid=false;
                            forget(owner);traceRejected(loaded,owner,"ORIGINAL_STATE_UNAVAILABLE");return;
                        }
                        boolean retained;
                        synchronized(lock){
                            prune(epoch);Origin previous=find(owner);
                            retained=previous!=null&&previous.matches(before,epoch);forgetLocked(owner);
                        }
                        if(!retained&&(before.decorated||before.persistent!=0||!before.cloud.isEmpty())){
                            traceCandidate(before,before.decorated?"EXISTING_LIBRARY_DECORATOR":before.persistent!=0?"EXISTING_PID":"EXISTING_CLOUD_ALIAS");return;
                        }
                        frame.used=true;
                        q.setObjectExtra(SETTER_BEFORE,new SetterPending(q.args[0],before,epoch,frame));
                        traceCandidate(before,retained?"VALID_RETAINED_ORIGIN":"UNDECORATED_CATALOG_ORIGIN");
                    }catch(Throwable failure){forget(owner);report("repository_before",failure);}
                }
                protected void afterHookedMethod(MethodHookParam q) {
                    Object value=q.getObjectExtra(SETTER_BEFORE);q.setObjectExtra(SETTER_BEFORE,null);
                    if(!(value instanceof SetterPending))return;
                    SetterPending pending=(SetterPending)value;Object owner=pending.before.owner.get();
                    try {
                        forget(owner);Object expected=pending.expected.get();
                        if(owner==null||expected==null||q.thisObject!=owner||q.hasThrowable()
                                ||q.args==null||q.args.length!=1||q.args[0]!=expected
                                ||!scopeCurrent(loaded,pending.frame,owner,expected))return;
                        Snapshot after=read(loaded,owner);
                        if(after==null||after.decorator.get()!=expected||!pending.before.sameOriginal(after)
                                ||!scopeCurrent(loaded,pending.frame,owner,expected))return;
                        synchronized(lock){
                            if(!current(loaded,pending.epoch))return;
                            prune(pending.epoch);forgetLocked(owner);
                            while(origins.size()>=LIMIT)origins.remove(0);
                            origins.add(new Origin(after,pending.epoch));
                        }
                        ContentLanguageTrace.event("CONTENT_ARTIST_ORIGIN","stage","retained","source","repository_overlay",
                            "resource",ContentLanguageTrace.ref("resource","artists:"+after.catalog),"visual_verified","false");
                    }catch(Throwable failure){forget(owner);report("repository_after",failure);}
                }
            });
            synchronized(lock){contract=loaded;}
            ContentLanguageTrace.event("CONTENT_ARTIST_ORIGIN","stage","installed","profile","6.5.3","visual_verified","false");
        } catch(Throwable failure){synchronized(lock){contract=null;origins.clear();}report("install",failure);}
    }

    /** Memory and original getters only. Every consumer still proves the exact
     * official catalog group and, separately, the biography's original text. */
    static boolean isCatalogOrigin(Object owner,String catalog,String[] raw) {
        Contract loaded=contract;long epoch=ContentLanguageRuntime.sourceGeneration();
        if(owner==null||loaded==null||owner.getClass()!=loaded.artist||!current(loaded,epoch))return false;
        final Origin saved;
        synchronized(lock){prune(epoch);saved=find(owner);}
        if(saved==null)return false;
        try {
            Snapshot now=read(loaded,owner);
            if(now==null||!saved.matches(now,epoch)||!current(loaded,epoch)){
                forget(saved);return false;
            }
            if(!Objects.equals(catalog,now.catalog)||raw==null||raw.length!=3||!Arrays.equals(raw,now.raw))return false;
            synchronized(lock){return current(loaded,epoch)&&find(owner)==saved;}
        } catch(Throwable failure){forget(saved);report("read",failure);return false;}
    }

    private static boolean current(Contract value,long epoch) {
        return contract==value&&ContentLanguageRuntime.isAuditedHost()&&epoch==ContentLanguageRuntime.sourceGeneration();
    }
    private static boolean scopeCurrent(Contract loaded,MergeScope frame,Object owner,Object expected)throws Exception{
        if(frame==null||!frame.valid||merging.get()!=frame||!current(loaded,frame.epoch)||owner==null
                ||frame.owner.get()!=owner||expected==null||frame.expected.get()!=expected)return false;
        Object input=frame.input.get();
        return input!=null&&loaded.libraryAttributes.invoke(input)==expected;
    }
    private static final class MergeScope {
        final MergeScope previous;final long epoch;final int depth;
        WeakReference<Object> owner=new WeakReference<>(null),input=new WeakReference<>(null),expected=new WeakReference<>(null);
        Snapshot entry;boolean valid,used;
        MergeScope(MergeScope previous,long epoch){this.previous=previous;this.epoch=epoch;depth=previous==null?1:previous.depth+1;}
    }
    private static void traceCandidate(Snapshot value,String reason){
        if(observations.incrementAndGet()>64)return;
        Object decorator=value.decorator.get();
        boolean capture=reason.equals("VALID_RETAINED_ORIGIN")||reason.equals("UNDECORATED_CATALOG_ORIGIN");
        ContentLanguageTrace.event("CONTENT_ARTIST_ORIGIN","stage",capture?"capture":"rejected","reason",reason,
            "state",value.fromLibrary==null?"from_library_unknown":"from_library_false",
            "field","library_attributes","profile",decorator==null?"none":decorator.getClass().getSimpleName(),
            "resource",ContentLanguageTrace.ref("resource","artists:"+value.catalog),"visual_verified","false");
    }
    private static void traceRejected(Contract loaded,Object owner,String reason){
        if(observations.incrementAndGet()>64)return;
        try {
            ContentLanguageDisplayHooks.withOriginalValues(()->{
                boolean exact=owner!=null&&owner.getClass()==loaded.artist;
                String catalog=exact?(String)loaded.id.invoke(owner):null;
                Boolean marker=exact?(Boolean)loaded.fromLibrary.invoke(owner):null;
                Object decorator=exact?loaded.libraryAttributes.invoke(owner):null;
                String why=Boolean.TRUE.equals(marker)?"LIBRARY_ORIGIN":!exact?"NOT_EXACT_ARTIST":reason;
                ContentLanguageTrace.event("CONTENT_ARTIST_ORIGIN","stage","rejected","reason",why,
                    "state",marker==null?"from_library_unknown":marker?"from_library_true":"from_library_false",
                    "field","library_attributes","profile",decorator==null?"none":decorator.getClass().getSimpleName(),
                    "resource",catalog!=null&&catalog.matches("[1-9][0-9]{0,19}")?ContentLanguageTrace.ref("resource","artists:"+catalog):"none",
                    "visual_verified","false");return null;
            });
        }catch(Exception unavailable){ /* A diagnostic cannot change capture eligibility. */ }
    }
    private static Snapshot read(Contract loaded,Object owner)throws Exception {
        if(owner==null||owner.getClass()!=loaded.artist)return null;
        return ContentLanguageDisplayHooks.withOriginalValues(()->{
            Snapshot first=readOriginal(loaded,owner),second=first==null?null:readOriginal(loaded,owner);
            return second!=null&&first.sameState(second)?second:null;
        });
    }
    private static Snapshot readOriginal(Contract loaded,Object owner)throws Exception {
            String catalog=(String)loaded.id.invoke(owner),type=(String)loaded.type.invoke(owner);
            Boolean fromLibrary=(Boolean)loaded.fromLibrary.invoke(owner);
            Object attributes=loaded.attributes.invoke(owner),decorator=loaded.libraryAttributes.invoke(owner);
            if(!"artists".equals(type)||catalog==null||!catalog.matches("[1-9][0-9]{0,19}")||Boolean.TRUE.equals(fromLibrary)
                    ||attributes==null||!loaded.attributeType.isInstance(attributes)||decorator!=null&&!loaded.library.isInstance(decorator))return null;
            String title=(String)loaded.title.invoke(owner);
            if(title==null||title.isEmpty()||title.length()>MAX_LABEL||title.indexOf('\0')>=0)return null;
            Long pid=(Long)loaded.persistent.invoke(owner);String cloud=(String)loaded.cloud.invoke(owner);
            if(cloud!=null&&cloud.length()>1024)return null;
            return new Snapshot(owner,attributes,decorator,catalog,new String[]{title,"",""},fromLibrary,pid==null?0:pid,cloud==null?"":cloud);
    }
    private static final class Contract {
        final Class<?> viewModel,artist,entity,attributeType,library,resume;
        final Method merge,repositoryMerge,librarySetter,data,id,type,title,attributes,libraryAttributes,persistent,cloud,fromLibrary;
        final Field resumeOwner,resumeInput,resumeLabel;
        Contract(ClassLoader loader)throws Exception {
            entity=Class.forName(MODEL+"MediaEntity",false,loader);
            artist=Class.forName(MODEL+"Artist",false,loader);
            attributeType=Class.forName(MODEL+"internals.Attributes",false,loader);
            library=Class.forName(MODEL+"internals.LibraryAttributes",false,loader);
            Class<?> generic=Class.forName(PROFILE+"GenericProfileViewModel",false,loader);
            viewModel=Class.forName(PROFILE+"ArtistViewModel",false,loader);
            if(artist.getSuperclass()!=entity||viewModel.getSuperclass()!=generic)throw new IllegalStateException("Artist origin ancestry mismatch");
            merge=viewModel.getDeclaredMethod("mergeFavoriteAttributes",entity);
            if(merge.getReturnType()!=void.class||Modifier.isStatic(merge.getModifiers()))throw new IllegalStateException("Artist favorite overlay ABI mismatch");
            merge.setAccessible(true);
            Class<?> merger=Class.forName(MERGER,false,loader),continuation=Class.forName("Hg.c",false,loader);
            repositoryMerge=merger.getDeclaredMethod("d",entity,entity,Set.class,Set.class,continuation);
            int named=0;for(Method method:merger.getDeclaredMethods())if(method.getName().equals("d"))named++;
            int flags=repositoryMerge.getModifiers();
            if(named!=1||repositoryMerge.getReturnType()!=Serializable.class||!Modifier.isPublic(flags)
                    ||!Modifier.isStatic(flags)||!Modifier.isFinal(flags))throw new IllegalStateException("Artist repository merger ABI mismatch");
            repositoryMerge.setAccessible(true);
            resume=Class.forName("A8.m",false,loader);
            if(resume.getSuperclass()!=continuation||!Modifier.isFinal(resume.getModifiers()))throw new IllegalStateException("Artist merger resume ancestry mismatch");
            resumeOwner=resumeField(resume,"a",entity);resumeInput=resumeField(resume,"b",entity);resumeLabel=resumeField(resume,"k",int.class);
            Method invoke=resume.getDeclaredMethod("invokeSuspend",Object.class);flags=invoke.getModifiers();
            if(invoke.getReturnType()!=Object.class||!Modifier.isPublic(flags)||!Modifier.isFinal(flags)||Modifier.isStatic(flags))
                throw new IllegalStateException("Artist merger resume ABI mismatch");
            librarySetter=entity.getDeclaredMethod("setLibraryAttributes",library);flags=librarySetter.getModifiers();
            if(librarySetter.getReturnType()!=void.class||!Modifier.isPublic(flags)||!Modifier.isFinal(flags)
                    ||Modifier.isStatic(flags))throw new IllegalStateException("Artist library setter ABI mismatch");
            librarySetter.setAccessible(true);
            data=getter(generic,"getData",entity);id=getter(entity,"getId",String.class);type=getter(entity,"getType",String.class);
            title=getter(entity,"getTitle",String.class);attributes=getter(entity,"getAttributes",attributeType);
            libraryAttributes=getter(entity,"getLibraryAttributes",library);persistent=getter(entity,"getPersistentId",Long.class);
            cloud=getter(entity,"getUniversalCloudLibraryId",String.class);fromLibrary=getter(entity,"isFromLibrary",Boolean.class);
        }
    }
    private static Field resumeField(Class<?> owner,String name,Class<?> type)throws Exception{
        Field field=owner.getDeclaredField(name);int flags=field.getModifiers();
        if(field.getType()!=type||!Modifier.isPublic(flags)||Modifier.isStatic(flags))throw new IllegalStateException("Artist merger resume field mismatch");
        field.setAccessible(true);return field;
    }
    private static Method getter(Class<?> owner,String name,Class<?> result)throws Exception {
        Method method=owner.getDeclaredMethod(name);
        if(method.getReturnType()!=result||Modifier.isStatic(method.getModifiers()))throw new IllegalStateException("Artist origin getter ABI mismatch");
        method.setAccessible(true);return method;
    }
    /** Host objects are weak even while a captured callback awaits its return. */
    private static class Snapshot {
        final WeakReference<Object> owner,attributes,decorator;
        final String catalog,cloud;
        final String[] raw;
        final Boolean fromLibrary;
        final long persistent;
        final boolean decorated;
        Snapshot(Object owner,Object attributes,Object decorator,String catalog,String[] raw,Boolean fromLibrary,long persistent,String cloud){
            this.owner=new WeakReference<>(owner);this.attributes=new WeakReference<>(attributes);this.decorator=new WeakReference<>(decorator);
            this.catalog=catalog;this.raw=raw.clone();this.fromLibrary=fromLibrary;this.persistent=persistent;this.cloud=cloud;this.decorated=decorator!=null;
        }
        Snapshot(Snapshot source){this(source.owner.get(),source.attributes.get(),source.decorator.get(),source.catalog,source.raw,source.fromLibrary,source.persistent,source.cloud);}
        boolean sameOriginal(Snapshot other){
            Object subject=owner.get(),labels=attributes.get();
            return subject!=null&&labels!=null&&subject==other.owner.get()&&labels==other.attributes.get()
                &&catalog.equals(other.catalog)&&Arrays.equals(raw,other.raw)&&Objects.equals(fromLibrary,other.fromLibrary);
        }
        boolean sameState(Snapshot other){return sameOriginal(other)&&decorated==other.decorated
            &&(!decorated||decorator.get()!=null)&&decorator.get()==other.decorator.get()&&persistent==other.persistent&&cloud.equals(other.cloud);}
    }
    private static final class Origin extends Snapshot {
        final long epoch;
        Origin(Snapshot source,long epoch){super(source);this.epoch=epoch;}
        boolean matches(Snapshot other,long currentEpoch){
            Object overlay=decorator.get();
            return epoch==currentEpoch&&overlay!=null&&overlay==other.decorator.get()&&persistent==other.persistent&&cloud.equals(other.cloud)&&sameOriginal(other);
        }
    }
    private static final class Pending {
        final WeakReference<Object> viewModel,input,expected;
        final Snapshot before;
        final long epoch;
        Pending(Object viewModel,Object input,Object expected,Snapshot before,long epoch){
            this.viewModel=new WeakReference<>(viewModel);this.input=new WeakReference<>(input);this.expected=new WeakReference<>(expected);
            this.before=before;this.epoch=epoch;
        }
    }
    private static final class SetterPending {
        final WeakReference<Object> expected;
        final Snapshot before;
        final long epoch;
        final MergeScope frame;
        SetterPending(Object expected,Snapshot before,long epoch,MergeScope frame){this.expected=new WeakReference<>(expected);this.before=before;this.epoch=epoch;this.frame=frame;}
    }
    private static Origin find(Object owner){for(Origin value:origins)if(value.owner.get()==owner)return value;return null;}
    private static void prune(long epoch){
        for(Iterator<Origin> values=origins.iterator();values.hasNext();){Origin value=values.next();
            if(value.epoch!=epoch||value.owner.get()==null||value.attributes.get()==null||value.decorator.get()==null)values.remove();}
    }
    private static void forgetLocked(Object owner){for(Iterator<Origin> values=origins.iterator();values.hasNext();)if(values.next().owner.get()==owner)values.remove();}
    private static void forget(Object owner){if(owner!=null)synchronized(lock){forgetLocked(owner);}}
    private static void forget(Origin value){synchronized(lock){origins.remove(value);}}
    private static void report(String stage,Throwable failure){
        if(failure instanceof ThreadDeath)throw (ThreadDeath)failure;
        if(failure instanceof VirtualMachineError)throw (VirtualMachineError)failure;
        if(failures.incrementAndGet()<=8)ContentLanguageTrace.failure("ARTIST_CATALOG_ORIGIN",failure,"stage",stage);
    }
}
