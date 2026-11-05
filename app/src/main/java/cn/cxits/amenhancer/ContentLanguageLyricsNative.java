package cn.cxits.amenhancer;

import java.lang.reflect.*;
import java.lang.ref.WeakReference;
import java.util.*;

/** Audited native parser/member boundary; only calls selection APIs after advertised availability. */
final class ContentLanguageLyricsNative {
    static final String PARSER = "com.apple.android.music.ttml.javanative.TTMLParser$TTMLParserNative";
    static final String SONG = "com.apple.android.music.ttml.javanative.model.SongInfo$SongInfoNative";
    static final String POINTER = "com.apple.android.music.ttml.javanative.model.SongInfo$SongInfoPtr";
    private final ClassLoader loader;
    private volatile Boolean originalScriptResetAudited;
    ContentLanguageLyricsNative(ClassLoader loader) throws Exception {
        this.loader = loader;
        Class<?> parser = Class.forName(PARSER, false, loader), pointer = Class.forName(POINTER, false, loader), song = Class.forName(SONG, false, loader);
        parser.getDeclaredConstructor();
        if (parser.getDeclaredMethod("songInfoFromTTML", String.class).getReturnType() != pointer
                || pointer.getDeclaredMethod("get").getReturnType() != song) throw new NoSuchMethodException("Lyric parser ABI");
        for (String name : Arrays.asList("Translation", "Script", "Pronunciation")) {
            song.getDeclaredMethod("get" + name + "Languages");
            if (song.getDeclaredMethod("has" + name, String.class).getReturnType() != boolean.class
                    || song.getDeclaredMethod("set" + name, String.class).getReturnType() != boolean.class)
                throw new NoSuchMethodException("Lyric selection ABI");
        }
        song.getDeclaredMethod("getLanguage");
        if (song.getDeclaredMethod("getTranslation").getReturnType() != String.class)
            throw new NoSuchMethodException("Lyric translation readback ABI");
        // Neither audited host exposes getPronunciation(). address() belongs to
        // the public JavaCPP Pointer base, not SongInfoNative's declared ABI.
        if (song.getMethod("address").getReturnType() != long.class
                || pointer.getMethod("address").getReturnType() != long.class
                || pointer.getMethod("deallocate").getReturnType() != void.class
                || pointer.getMethod("deallocate", boolean.class).getReturnType() != void.class
                || pointer.getMethod("close").getReturnType() != void.class)
            throw new NoSuchMethodException("Lyric pointer lifecycle ABI");
        if (song.getDeclaredMethod("getScript").getReturnType() != String.class) throw new NoSuchMethodException("Lyric script readback ABI");
        song.getDeclaredMethod("getAdamId"); song.getDeclaredMethod("getQueueId");
        song.getDeclaredMethod("setAdamId", long.class); song.getDeclaredMethod("setQueueId", long.class);
        song.getDeclaredMethod("setLyricsId", String.class); song.getDeclaredMethod("getSections");
        Class<?> line=Class.forName("com.apple.android.music.ttml.javanative.model.LyricsLine$LyricsLineNative",false,loader);
        Class<?> word=Class.forName("com.apple.android.music.ttml.javanative.model.LyricsWord$LyricsWordNative",false,loader);
        for(String member:Arrays.asList("getHtmlLineText","getHtmlTranslationLineText","getHtmlPronunciationLineText"))
            if(line.getMethod(member).getReturnType()!=String.class)throw new NoSuchMethodException("Lyric line text ABI");
        if(word.getMethod("getHtmlLineText").getReturnType()!=String.class)throw new NoSuchMethodException("Lyric word text ABI");
        synchronized(pronunciationLock){pointerRootTypes.add(pointer);}
    }

    /* SongInfoNative has a boolean pronunciation setter but no getter. Evidence
     * therefore follows one registered parser result, never a language default
     * or the lifetime of a Java wrapper returned by SongInfoPtr.get(). */
    private static final Object pronunciationLock=new Object();
    private static final ArrayList<PointerLife> pointerLives=new ArrayList<>();
    private static final Set<Class<?>> pointerRootTypes=new HashSet<>();
    // Pointer equality/hashCode can depend on a mutable native address. Use
    // weak Java identity and keep each retired root until that root is gone.
    private static final ArrayList<WeakReference<Object>> retiredPointers=new ArrayList<>();
    private static long nextPointerGeneration;
    private static final Set<Method> observedPronunciationSetters=new HashSet<>();
    static void pronunciationObserverInstalled(Method method){synchronized(pronunciationLock){observedPronunciationSetters.add(method);}}
    private static final class PointerLife {
        final WeakReference<Object> pointer;
        final Class<?> songType;
        final long address,pointerAddress,generation;
        long revision;
        int mutations;
        boolean revoked,overlap;
        PronunciationProof selected;
        PointerLife(Object pointer,Object song,long address,long pointerAddress){
            this.pointer=new WeakReference<>(pointer);songType=song.getClass();
            this.address=address;this.pointerAddress=pointerAddress;generation=++nextPointerGeneration;
        }
    }
    static final class PronunciationProof {
        private final PointerLife life;
        final String language;
        private final String fingerprint;
        private PronunciationProof(PointerLife life,String language,String fingerprint){
            this.life=life;this.language=language;this.fingerprint=fingerprint;
        }
        private boolean sameContent(PronunciationProof other){
            return other!=null&&life==other.life&&language.equals(other.language)
                &&fingerprint.equals(other.fingerprint);
        }
    }
    static final class PronunciationAttempt {
        final PointerLife life;
        final long revision;
        private boolean finished;
        PronunciationAttempt(PointerLife life,long revision){this.life=life;this.revision=revision;}
    }
    private static long nativeAddress(Object value){
        try{return value==null?0:((Number)call(value,"address")).longValue();}
        catch(Exception unavailable){return 0;}
    }
    private static boolean live(PointerLife life){
        Object pointer=life.pointer.get();
        return !life.revoked&&pointer!=null&&nativeAddress(pointer)==life.pointerAddress
            &&life.pointerAddress!=0;
    }
    private static void revoke(PointerLife life){life.revoked=true;life.selected=null;life.revision++;}
    private static void prunePointerLives(){
        for(Iterator<PointerLife> it=pointerLives.iterator();it.hasNext();){
            PointerLife life=it.next();
            if(!live(life)){revoke(life);it.remove();}
        }
    }
    private static boolean retiredPointer(Object pointer){
        boolean retired=false;
        for(Iterator<WeakReference<Object>> it=retiredPointers.iterator();it.hasNext();){
            Object root=it.next().get();
            if(root==null)it.remove();
            else if(root==pointer)retired=true;
        }
        return retired;
    }
    /** Idempotent for the same parser result, new generation for a new result
     * even if native allocation reuses an old song address. No identity is set. */
    static void registerPointer(Object pointer){
        if(pointer==null)return;
        synchronized(pronunciationLock){
            // A release observer runs before JavaCPP has cleared the address.
            // A late parser callback must not resurrect that same Java root.
            if(retiredPointer(pointer))return;
            try{
                // A closed root must never reach its native shared-pointer getter.
                long pointerAddress=nativeAddress(pointer);
                if(pointerAddress==0)return;
                Object song=call(pointer,"get");
                long address=nativeAddress(song);
                if(song==null||address==0)return;
                prunePointerLives();
                for(PointerLife life:pointerLives)
                    if(life.pointer.get()==pointer&&life.songType==song.getClass()
                            &&life.address==address&&life.pointerAddress==pointerAddress)return;
                for(Iterator<PointerLife> it=pointerLives.iterator();it.hasNext();){
                    PointerLife life=it.next();
                    if(life.pointer.get()==pointer||life.songType==song.getClass()&&life.address==address){
                        revoke(life);it.remove();
                    }
                }
                pointerLives.add(new PointerLife(pointer,song,address,pointerAddress));
                while(pointerLives.size()>64){revoke(pointerLives.get(0));pointerLives.remove(0);}
            }catch(Exception unavailable){/* An unregistered result cannot prove a source. */}
        }
    }
    static void forgetPointer(Object pointer){
        synchronized(pronunciationLock){
            boolean lyricRoot=false;
            for(Class<?> type:pointerRootTypes)if(type.isInstance(pointer)){lyricRoot=true;break;}
            if(!lyricRoot)return;
            if(!retiredPointer(pointer))retiredPointers.add(new WeakReference<>(pointer));
            for(Iterator<PointerLife> it=pointerLives.iterator();it.hasNext();){
                PointerLife life=it.next();
                if(life.pointer.get()==pointer){revoke(life);it.remove();}
            }
        }
    }
    static boolean registeredPointer(Object pointer){
        synchronized(pronunciationLock){
            prunePointerLives();
            for(PointerLife life:pointerLives)if(life.pointer.get()==pointer)return true;
            return false;
        }
    }
    static String identityState(Object pointer,String catalog,long queue)throws Exception{
        synchronized(pronunciationLock){
            if(!registeredPointer(pointer))return "POINTER_UNAVAILABLE";
            Object song=call(pointer,"get");
            long nativeCatalog=((Number)call(song,"getAdamId")).longValue(),
                nativeQueue=((Number)call(song,"getQueueId")).longValue();
            if(!registeredPointer(pointer))return "POINTER_UNAVAILABLE";
            if(nativeCatalog<=0||nativeQueue==0&&queue!=0)return "IDENTITY_PENDING";
            return catalog.equals(Long.toString(nativeCatalog))&&queue==nativeQueue?"MATCH":"IDENTITY_CHANGED";
        }
    }
    static boolean matchesIdentity(Object pointer,String catalog,long queue)throws Exception{
        return "MATCH".equals(identityState(pointer,catalog,queue));
    }
    static String actualSourceForPointer(Object pointer,boolean translation,String source,String language,
            boolean accepted,Tracks original,PronunciationProof expected)throws Exception{
        synchronized(pronunciationLock){
            if(!registeredPointer(pointer))return "";
            String actual=actualSource(call(pointer,"get"),translation,source,language,accepted,original,expected);
            return registeredPointer(pointer)?actual:"";
        }
    }
    private static PointerLife lifeFor(Object song){
        if(song==null)return null;
        long address=nativeAddress(song);
        if(address==0)return null;
        synchronized(pronunciationLock){
            prunePointerLives();
            for(PointerLife life:pointerLives)
                if(life.address==address&&life.songType==song.getClass())return life;
        }
        return null;
    }
    static PronunciationAttempt beforePronunciation(Object song){
        PointerLife life=lifeFor(song);
        synchronized(pronunciationLock){
            if(life==null||!live(life))return new PronunciationAttempt(null,0);
            life.selected=null;
            if(++life.mutations>1)life.overlap=true;
            return new PronunciationAttempt(life,++life.revision);
        }
    }
    static void invalidatePronunciation(Object song){
        PointerLife life=lifeFor(song);
        synchronized(pronunciationLock){
            if(life!=null){life.selected=null;life.revision++;if(life.mutations>0)life.overlap=true;}
        }
    }
    private static boolean finishMutation(PronunciationAttempt attempt){
        if(attempt==null||attempt.life==null||attempt.finished)return false;
        attempt.finished=true;
        PointerLife life=attempt.life;
        if(life.mutations>0)life.mutations--;
        if(!live(life)||!pointerLives.contains(life))return false;
        if(life.revision!=attempt.revision||life.overlap||life.mutations!=0){
            life.selected=null;life.revision++;
            if(life.mutations==0)life.overlap=false;
            return false;
        }
        return true;
    }
    static void afterScript(PronunciationAttempt attempt){
        synchronized(pronunciationLock){
            if(finishMutation(attempt)){attempt.life.selected=null;attempt.life.revision++;}
        }
    }
    /** Capture the pre-call life/revision, never resolve a reused address in the
     * after callback and accidentally authorize another parser result. */
    static void afterPronunciation(Object song,String language,boolean accepted,PronunciationAttempt attempt){
        if(attempt==null||attempt.life==null)return;
        PointerLife life=attempt.life;
        synchronized(pronunciationLock){
            // Overlapping operations cannot label content until a later
            // isolated native selection succeeds, regardless of finish order.
            if(!finishMutation(attempt)||!accepted||language==null||language.isEmpty())return;
            try{
                Object root=life.pointer.get();
                if(root==null||lifeFor(song)!=life
                        ||!Boolean.TRUE.equals(call(song,"hasPronunciation",new Class<?>[]{String.class},language)))return;
                String fingerprint=trackFingerprint(song,false);
                // Reading the root after the borrowed traversal also pins it
                // against JavaCPP's GC-driven destructor for the whole scan.
                if(nativeAddress(root)==life.pointerAddress&&!life.revoked&&!fingerprint.isEmpty())
                    life.selected=new PronunciationProof(life,language,fingerprint);
            }catch(Exception unavailable){/* Setter success without real content is insufficient. */}
        }
    }
    static PronunciationProof pronunciationProof(Object song){
        synchronized(pronunciationLock){
            PointerLife life=lifeFor(song);
            PronunciationProof proof=life==null?null:life.selected;
            Object root=life==null?null:life.pointer.get();
            if(proof==null||root==null||life.mutations!=0||life.overlap)return null;
            try{
                // All root destruction observers take this same lock before
                // entering JavaCPP, so a fingerprint cannot scan freed storage.
                String fingerprint=trackFingerprint(song,false);
                if(nativeAddress(root)==life.pointerAddress&&!life.revoked&&pointerLives.contains(life)
                        &&life.selected==proof&&!fingerprint.isEmpty()&&proof.fingerprint.equals(fingerprint))return proof;
            }catch(Exception unavailable){/* Withdraw incomplete native evidence. */}
            if(life.selected==proof){life.selected=null;life.revision++;}
            return null;
        }
    }
    static final class Parsed implements AutoCloseable {
        final Object pointer, song;
        private boolean detached;
        Parsed(Object pointer, Object song) { this.pointer = pointer; this.song = song; }
        Object detach() { detached = true; return pointer; }
        @Override public void close() { if (!detached) release(pointer); }
    }
    static final class Choice {
        final String sourceLanguage, translation, script, pronunciation;
        final String translationStatus, scriptStatus, pronunciationStatus;
        final boolean translationAvailable, scriptAvailable, pronunciationAvailable;
        Choice(String sourceLanguage, String translation, String script, String pronunciation, String translationStatus,
               String scriptStatus, String pronunciationStatus, boolean translated, boolean scripted, boolean pronounced) {
            this.sourceLanguage = sourceLanguage; this.translation = translation; this.script = script; this.pronunciation = pronunciation;
            this.translationStatus = translationStatus; this.scriptStatus = scriptStatus; this.pronunciationStatus = pronunciationStatus;
            translationAvailable = translated; scriptAvailable = scripted; pronunciationAvailable = pronounced;
        }
        boolean complete() {
            return !translationStatus.equals("OFFICIAL_UNAVAILABLE") && !translationStatus.equals("SELECTION_REJECTED")
                && !scriptStatus.equals("OFFICIAL_UNAVAILABLE") && !scriptStatus.equals("SELECTION_REJECTED")
                && !pronunciationStatus.equals("OFFICIAL_UNAVAILABLE") && !pronunciationStatus.equals("SELECTION_REJECTED");
        }
    }
    static boolean supportsCatalog(String value) {
        if(value==null||!value.matches("[1-9][0-9]{0,19}"))return false;
        try{return Long.parseLong(value)>0;}catch(NumberFormatException unrepresentable){return false;}
    }
    /** A rejected document is a resource result, not a reason to abort a library rebuild. */
    static final class CatalogIdentityException extends IllegalStateException {
        final String reason;
        CatalogIdentityException(String reason) { super("Lyric native identity rejected"); this.reason = reason; }
    }
    Parsed parse(String ttml, String expectedCatalog, long queueId, String lyricsId) throws Exception {
        if(!supportsCatalog(expectedCatalog))throw new IllegalArgumentException("Lyric native catalog ID not representable");
        if (ttml == null || ttml.isEmpty() || ttml.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > ContentLanguageLyricsCache.MAX_DOCUMENT_BYTES
                || ttml.indexOf('\0') >= 0 || ttml.contains("<!DOCTYPE") || ttml.contains("<!ENTITY"))
            throw new IllegalArgumentException("Unsafe or missing lyric document");
        Object parser = Class.forName(PARSER, false, loader).getDeclaredConstructor().newInstance();
        Object pointer = null;
        try {
            pointer = call(parser, "songInfoFromTTML", new Class<?>[]{String.class}, ttml);
            if (pointer == null) throw new IllegalStateException("Lyric parser returned no pointer");
            Object song = call(pointer, "get");
            if (song == null || Boolean.TRUE.equals(optional(song, "isNull"))) throw new IllegalStateException("Lyric parser returned no song");
            registerPointer(pointer);
            // The audited native constructors do not initialize AdamId/QueueId.
            // These are application-owned fields, not an identity embedded in TTML.
            // Callers must first validate the exact response envelope or persistent
            // record identity. Match Apple's parse -> assign contract, then read back
            // only initialized fields to verify the native binding accepted them.
            long expected = Long.parseLong(expectedCatalog);
            call(song,"setAdamId",new Class<?>[]{long.class},expected);
            call(song,"setQueueId",new Class<?>[]{long.class},queueId);
            call(song,"setLyricsId",new Class<?>[]{String.class},lyricsId == null ? "" : lyricsId);
            if (((Number)call(song,"getAdamId")).longValue() != expected
                    || ((Number)call(song,"getQueueId")).longValue() != queueId) {
                ContentLanguageTrace.event("CONTENT_LYRIC_IDENTITY", "resource", ContentLanguageTrace.ref("resource", "songs:" + expectedCatalog),
                    "source", "VERIFIED_RESOURCE", "reason", "NATIVE_ASSIGNMENT_REJECTED", "identity_match", "false");
                throw new CatalogIdentityException("NATIVE_ASSIGNMENT_REJECTED");
            }
            ContentLanguageTrace.event("CONTENT_LYRIC_IDENTITY", "resource", ContentLanguageTrace.ref("resource", "songs:" + expectedCatalog),
                "source", "VERIFIED_RESOURCE", "reason", "ASSIGNED_AND_READ_BACK", "identity_match", "true");
            Parsed parsed = new Parsed(pointer, song); pointer = null; return parsed;
        } finally { release(pointer); release(parser); }
    }
    Choice select(Object song, ContentLanguageLyricsPolicy.Selection selection) throws Exception {
        String sourceLanguage = Objects.toString(call(song, "getLanguage"), "");
        if (selection.automatic) selection = selection.forSource(sourceLanguage);
        List<String> translations = languages(song, "Translation"), scripts = languages(song, "Script"), pronunciations = languages(song, "Pronunciation");
        String translation = ContentLanguageLyricsPolicy.matchLanguage(selection.translation, translations);
        String originalScript = originalScript(selection.script, sourceLanguage);
        String script = originalScript.isEmpty() ? ContentLanguageLyricsPolicy.matchScript(selection, sourceLanguage, scripts) : originalScript;
        // Automatic mode keeps a known source's natural script unless it requested
        // an official Chinese glyph alternative. Reuse the same audited reset and
        // readback boundary; an unknown/multilingual source leaves host structure alone.
        boolean naturalOriginal = selection.automatic && selection.script.isEmpty()
            && !ContentLanguageLyricsPolicy.sourceLanguage(sourceLanguage).isEmpty();
        String pronunciation = ContentLanguageLyricsPolicy.matchPronunciation(selection, pronunciations);
        boolean translated = choose(song, "Translation", translation);
        boolean scripted = originalScript.isEmpty() && !naturalOriginal ? choose(song, "Script", script) : restoreOriginalScript(song);
        boolean pronounced = choose(song, "Pronunciation", pronunciation);
        String scriptStatus = naturalOriginal && !scripted ? "SELECTION_REJECTED" : state(!selection.script.isEmpty(), script, scripted);
        Choice choice = new Choice(sourceLanguage, translation, script, pronunciation,
            state(!selection.translation.isEmpty(), translation, translated), scriptStatus,
            state(!selection.pronunciation.isEmpty() || !selection.pronunciationScript.isEmpty(), pronunciation, pronounced), translated, scripted, pronounced);
        traceChoice("translation", translations, selection.translation, "", translation, sourceLanguage, choice.translationStatus, translated, selection.translationDisplay, choice.complete(), "");
        traceChoice("script", scripts, selection.script, selection.script, script, sourceLanguage, choice.scriptStatus, scripted, "not_applicable", choice.complete(),
            naturalOriginal ? "AUTO_ORIGINAL_SCRIPT" : originalScript.isEmpty() ? "" : "ORIGINAL_SCRIPT");
        traceChoice("pronunciation", pronunciations, selection.pronunciation, selection.pronunciationScript, pronunciation, sourceLanguage, choice.pronunciationStatus, pronounced, selection.pronunciationDisplay, choice.complete(), "");
        return choice;
    }
    /** Respect a configured Chinese glyph script on the *current* native root.
     * The original TTML body and clocks are never rewritten. An explicitly
     * zh-Hans original is restored if Apple later selects a zh-Hant overlay;
     * an original zh-Hant needs a genuinely offered zh-Hans alternative.
     * Do not guess an alternative from locale, or modify non-Chinese songs.
     */
    static String enforcePreferredOriginalScript(Object song,ContentLanguageLyricsPolicy.Selection sourcePreference){
        if(song==null||sourcePreference==null||sourcePreference.script.isEmpty())return "NOT_REQUESTED";
        try{
            String source=ContentLanguageLyricsPolicy.sourceLanguage(
                Objects.toString(call(song,"getLanguage"),""));
            if(source.isEmpty())return "UNKNOWN_SOURCE";
            String base=Locale.forLanguageTag(source).getLanguage();
            if(!base.equals("zh")&&!base.equals("cmn")&&!base.equals("yue"))
                return "NOT_CHINESE";
            String required=sourcePreference.script;
            String current=Objects.toString(call(song,"getScript"),"");
            String originalScript=Locale.forLanguageTag(source).getScript();
            if(required.equalsIgnoreCase(originalScript)){
                if(current.isEmpty())return "ORIGINAL";
                if(required.equalsIgnoreCase(Locale.forLanguageTag(current).getScript()))
                    return "ALREADY_TARGET";
                // The native original is provably already in the requested
                // glyph script. Clear only a later overlay, not the lyric body.
                Object accepted=call(song,"setScript",new Class<?>[]{String.class},"");
                return Boolean.TRUE.equals(accepted)
                    &&Objects.toString(call(song,"getScript"),"").isEmpty()
                    ?"ORIGINAL_RESTORED":"RESET_REJECTED";
            }
            String offered=ContentLanguageLyricsPolicy.matchScript(sourcePreference,source,
                languages(song,"Script"));
            if(offered.isEmpty())return "NO_MATCHING_VARIANT";
            if(offered.equalsIgnoreCase(current))return "ALREADY_TARGET";
            if(!Boolean.TRUE.equals(call(song,"hasScript",new Class<?>[]{String.class},offered)))
                return "VARIANT_UNAVAILABLE";
            if(!Boolean.TRUE.equals(call(song,"setScript",new Class<?>[]{String.class},offered)))
                return "SETTER_REJECTED";
            return offered.equalsIgnoreCase(Objects.toString(call(song,"getScript"),""))
                ?"TARGET_APPLIED":"READBACK_REJECTED";
        }catch(Exception unavailable){return "UNAVAILABLE";}
    }

    /** The original script is separate from getScriptLanguages(), which lists alternatives.
     * Only an explicit script in the parser's source tag proves this branch. A bare
     * language/region is not a script promise and is never inferred from Locale.
     */
    private static String originalScript(String requested, String sourceLanguage) {
        if (requested.isEmpty()) return "";
        try {
            String source = ContentLanguageLyricsPolicy.language(sourceLanguage);
            return !source.isEmpty() && requested.equals(Locale.forLanguageTag(source).getScript()) ? source : "";
        } catch (IllegalArgumentException malformedSource) { return ""; }
    }
    /** Audited native empty-script operation removes only script overlays. It does
     * not clear original TTML, translation/pronunciation selections or source clocks.
     * A true setter result alone is insufficient; read back the original sentinel.
     */
    private boolean restoreOriginalScript(Object song) throws Exception {
        Object current = call(song, "getScript");
        if (!(current instanceof String)) return false;
        if (!((String) current).isEmpty()) {
            if (!originalScriptResetSupported()
                    || !Boolean.TRUE.equals(call(song, "setScript", new Class<?>[]{String.class}, ""))) return false;
        }
        return "".equals(call(song, "getScript"));
    }
    /** This mutating native contract was audited on the installed 6.5.3/1599 arm64
     * host. Cache the package lookup once; missing bootstrap context can retry later.
     * Other versions may still use a fresh original pointer without this operation.
     */
    private boolean originalScriptResetSupported() {
        Boolean known = originalScriptResetAudited;
        if (known != null) return known;
        android.content.Context context = HostRuntime.context;
        if (context == null) return false;
        try {
            android.content.pm.PackageInfo info = context.getPackageManager().getPackageInfo("com.apple.android.music", 0);
            boolean allowed = "6.5.3".equals(info.versionName) && info.versionCode == 1599;
            originalScriptResetAudited = allowed;
            if (!allowed) ContentLanguageTrace.event("CONTENT_LYRIC_ORIGINAL_SCRIPT", "state", "UNSUPPORTED_HOST",
                "reason", "NATIVE_RESET_NOT_AUDITED", "visual_verified", "false");
            return allowed;
        } catch (Exception unavailable) {
            ContentLanguageTrace.failure("LYRICS_SCRIPT_RESET_VERSION", unavailable);
            return false;
        }
    }
    /** Uses already copied/released native vectors; diagnostic sampling never changes selection. */
    private static void traceChoice(String field, List<String> offered, String requested, String requestedScript,
            String selected, String sourceLanguage, String status, boolean available, String display, boolean complete, String origin) {
        try {
            List<String> safe = new ArrayList<>(); int valid = 0, rejected = 0;
            for (String key : offered) {
                if (key == null || key.length() > 48 || !key.matches("[A-Za-z]{2,8}(?:-[A-Za-z0-9]{1,8}){0,5}")) { rejected++; continue; }
                valid++; if (safe.size() < 8) safe.add(key);
            }
            String reason = rejected > 0 ? valid > 8 ? "KEYS_FILTERED_AND_TRUNCATED" : "KEYS_FILTERED"
                : valid > 8 ? "KEYS_TRUNCATED" : "NATIVE_KEYS";
            if (!origin.isEmpty()) reason = origin;
            ContentLanguageTrace.event("CONTENT_LYRIC_SELECTION", "field", field, "source", "native_selection",
                "lyrics_language", String.join(",", safe), "requested_language", requested, "script_language", requestedScript,
                "negotiated_language", selected, "actual_language", sourceLanguage,
                "state", status.equals("FOLLOW_HOST") ? "NOT_REQUESTED" : status, field + "_available", Boolean.toString(available),
                "selection", display, "complete", Boolean.toString(complete), "count", Integer.toString(offered.size()),
                "loaded", Integer.toString(safe.size()), "rejected", Integer.toString(rejected), "reason", reason, "visual_verified", "false");
        } catch (RuntimeException ignored) { /* Logging cannot reject an otherwise valid native choice. */ }
    }
    private static String state(boolean requested, String selected, boolean applied) {
        if (!requested) return "FOLLOW_HOST";
        if (selected.isEmpty()) return "OFFICIAL_UNAVAILABLE";
        return applied ? "AVAILABLE" : "SELECTION_REJECTED";
    }
    private static boolean choose(Object song, String field, String target) throws Exception {
        try{
            return !target.isEmpty() && Boolean.TRUE.equals(call(song,"has"+field,new Class<?>[]{String.class},target))
                && Boolean.TRUE.equals(call(song,"set"+field,new Class<?>[]{String.class},target));
        }catch(Exception rejected){
            // Auxiliary axes are independent. A rejected or unavailable
            // pronunciation setter must not discard an accepted translation.
            return false;
        }
    }
    /** Evidence copied only from a disposable parse of the unmodified Apple
     * document. Language keys alone never establish an official candidate. */
    static final class Tracks {
        static final Tracks NONE=new Tracks(Collections.emptyList(),Collections.emptyList());
        final List<String> translations,pronunciations;
        private final Map<String,String> translationContent,pronunciationContent;
        Tracks(List<String> translations,List<String> pronunciations){
            this(translations,pronunciations,Collections.emptyMap(),Collections.emptyMap());
        }
        Tracks(List<String> translations,List<String> pronunciations,
               Map<String,String> translationContent,Map<String,String> pronunciationContent){
            this.translations=Collections.unmodifiableList(new ArrayList<>(translations));
            this.pronunciations=Collections.unmodifiableList(new ArrayList<>(pronunciations));
            this.translationContent=Collections.unmodifiableMap(new HashMap<>(translationContent));
            this.pronunciationContent=Collections.unmodifiableMap(new HashMap<>(pronunciationContent));
        }
        List<String> languages(boolean translation){return translation?translations:pronunciations;}
        boolean available(boolean translation){return !languages(translation).isEmpty();}
        boolean contains(boolean translation,String language){return languages(translation).contains(language);}
        private boolean matches(boolean translation,String language,String fingerprint){
            return !fingerprint.isEmpty()&&fingerprint.equals((translation?translationContent:pronunciationContent).get(language));
        }
        /** AUTO cannot silently substitute a different language/script.
         * A zh-Hant translation is not a zh-Hans lyric even when it is the
         * only verified original Apple translation. */
        String preferred(boolean translation,String requested){
            return requested==null||requested.isEmpty()?""
                :ContentLanguageLyricsPolicy.matchLanguage(requested,languages(translation));
        }
        /** An explicit selection of the real Apple provider may choose the
         * offered official track even if it differs from the automatic target. */
        String preferredExplicit(boolean translation,String requested){
            String exact=preferred(translation,requested);
            List<String> offered=languages(translation);
            return exact.isEmpty()&&!offered.isEmpty()?offered.get(0):exact;
        }
        String requestedForPolicy(boolean translation,String sourceChoice,
                ContentLanguageLyricsPolicy.Selection perSource){
            if(perSource==null)return "";
            String requested=translation?perSource.translation:
                ContentLanguageLyricsPolicy.matchPronunciation(perSource,languages(false));
            if(ContentLanguageExternalLyrics.AUTO.equals(sourceChoice))
                return preferred(translation,requested);
            if(ContentLanguageExternalLyrics.APPLE.equals(sourceChoice))
                return preferredExplicit(translation,requested);
            return "";
        }
    }
    /** Inspect only a registered disposable parse of the untouched document;
     * never switch a live pointer just to discover official languages. */
    static Tracks inspectOriginalTracks(Object disposableOriginal){
        Map<String,String> translations=new HashMap<>(),pronunciations=new HashMap<>();
        List<String> t=inspectAxis(disposableOriginal,true,translations),
            p=inspectAxis(disposableOriginal,false,pronunciations);
        return new Tracks(t,p,translations,pronunciations);
    }
    private static List<String> inspectAxis(Object song,boolean translation,Map<String,String> content){
        List<String> verified=new ArrayList<>();
        try{
            int checked=0;
            for(String language:languages(song,translation?"Translation":"Pronunciation")){
                if(++checked>24)break;
                if(language.isEmpty()||!selectTrack(song,translation,language))continue;
                String fingerprint=trackFingerprint(song,translation);
                if(!fingerprint.isEmpty()){verified.add(language);content.put(language,fingerprint);}
            }
        }catch(Exception unavailable){/* Incomplete evidence never creates a candidate. */}
        return verified;
    }
    static String selectedLanguage(Object song,boolean translation){
        if(!translation){
            PronunciationProof proof=pronunciationProof(song);
            return proof==null?"":proof.language;
        }
        try{return Objects.toString(call(song,"getTranslation"),"");}
        catch(Exception unavailable){return "";}
    }
    /** Translation has a getter; pronunciation requires a successful observed
     * native setter on this life and real content. No synthetic getter exists. */
    static PronunciationProof selectPronunciation(Object song,String language){
        return selectPronunciation(song,language,null);
    }
    /** Return this selection's immutable receipt under one guard. A later bind
     * may reselect it, but cannot replace the expected provider content. */
    static PronunciationProof selectPronunciation(Object song,String language,PronunciationProof expected){
        return selectPronunciationResult(song,language,expected).proof;
    }
    /** A selection result carries only bounded reason codes, never native error
     * text or lyrics. It is not a current-source receipt until the owner binds. */
    static final class TrackSelection {
        final boolean accepted;
        final PronunciationProof proof;
        final String failure;
        private TrackSelection(boolean accepted,PronunciationProof proof,String failure){
            this.accepted=accepted;this.proof=proof;this.failure=failure;
        }
        static TrackSelection rejected(String failure){return new TrackSelection(false,null,failure);}
        static TrackSelection accepted(PronunciationProof proof){return new TrackSelection(true,proof,"");}
    }
    static TrackSelection selectPronunciationResult(Object song,String language,PronunciationProof expected){
        if(song==null||language==null||language.isEmpty())return TrackSelection.rejected("NATIVE_TRACK_MISSING");
        synchronized(pronunciationLock){
            PointerLife life=lifeFor(song);
            Object root=life==null?null:life.pointer.get();
            if(life==null||root==null)return TrackSelection.rejected("POINTER_UNAVAILABLE");
            if(life.mutations!=0||life.overlap){
                pronunciationDiagnostic(song,language,"MUTATION_PENDING",null);
                return TrackSelection.rejected("NATIVE_SELECTION_REJECTED");
            }
            try{
                if(!Boolean.TRUE.equals(call(song,"hasPronunciation",new Class<?>[]{String.class},language)))
                    return TrackSelection.rejected("NATIVE_TRACK_MISSING");
                if(!Boolean.TRUE.equals(call(song,"setPronunciation",new Class<?>[]{String.class},language))){
                    pronunciationDiagnostic(song,language,"SETTER_FALSE",null);
                    return TrackSelection.rejected("NATIVE_SELECTION_REJECTED");
                }
                PronunciationProof proof=pronunciationProof(song);
                if(nativeAddress(root)!=life.pointerAddress||life.revoked)
                    return TrackSelection.rejected("POINTER_UNAVAILABLE");
                if(proof==null||proof.life!=life||!language.equals(proof.language))
                    return TrackSelection.rejected("NATIVE_CONTENT_UNVERIFIED");
                if(expected!=null&&!expected.sameContent(proof))
                    return TrackSelection.rejected("NATIVE_CONTENT_CHANGED");
                return TrackSelection.accepted(proof);
            }catch(Exception unavailable){
                pronunciationDiagnostic(song,language,"SETTER_EXCEPTION",unavailable);
                return TrackSelection.rejected("NATIVE_SELECTION_REJECTED");
            }
        }
    }
    private static final java.util.concurrent.atomic.AtomicInteger pronunciationDiagnostics=new java.util.concurrent.atomic.AtomicInteger();
    /** Bounded native contract telemetry, never lyric text or catalog/account IDs. */
    private static void pronunciationDiagnostic(Object song,String language,String state,Exception failure){
        if(pronunciationDiagnostics.incrementAndGet()>32)return;
        try{
            List<String> offered=new ArrayList<>();
            for(String key:languages(song,"Pronunciation"))
                if(key.length()<=48&&key.matches("[A-Za-z]{2,8}(?:-[A-Za-z0-9]{1,8}){0,5}")&&offered.size()<8)
                    offered.add(key);
            String safe=language.matches("[A-Za-z]{2,8}(?:-[A-Za-z0-9]{1,8}){0,5}")?language:"invalid";
            HostRuntime.log("CONTENT_LYRIC_PRONUNCIATION","state="+state+" target="+safe
                +" offered="+String.join(",",offered)+" content="+hasNonemptyLines(song,false)
                +" reason="+(failure==null?"NONE":failure.getClass().getSimpleName()));
        }catch(Exception ignored){/* Diagnostics cannot affect a selection. */}
    }
    static boolean selectTrack(Object song,boolean translation,String language){
        return selectTrackResult(song,translation,language).accepted;
    }
    static TrackSelection selectTrackResult(Object song,boolean translation,String language){
        if(!translation)return selectPronunciationResult(song,language,null);
        if(song==null||language==null||language.isEmpty())return TrackSelection.rejected("NATIVE_TRACK_MISSING");
        try{
            if(!Boolean.TRUE.equals(call(song,"hasTranslation",new Class<?>[]{String.class},language)))
                return TrackSelection.rejected("NATIVE_TRACK_MISSING");
            if(!Boolean.TRUE.equals(call(song,"setTranslation",new Class<?>[]{String.class},language)))
                return TrackSelection.rejected("NATIVE_SELECTION_REJECTED");
            return selectedTrack(song,true,language)?TrackSelection.accepted(null)
                :TrackSelection.rejected("NATIVE_CONTENT_UNVERIFIED");
        }catch(Exception unavailable){return TrackSelection.rejected("NATIVE_SELECTION_REJECTED");}
    }
    static boolean selectedTrack(Object song,boolean translation,String language){
        if(song==null||language==null||language.isEmpty())return false;
        if(!translation){
            PronunciationProof proof=pronunciationProof(song);
            return proof!=null&&language.equals(proof.language);
        }
        if(!language.equals(selectedLanguage(song,true)))return false;
        try{
            return Boolean.TRUE.equals(call(song,translation?"hasTranslation":"hasPronunciation",
                new Class<?>[]{String.class},language))&&hasNonemptyLines(song,translation);
        }catch(Exception unavailable){return false;}
    }
    static String actualSource(Object song,boolean translation,String externalSource,String externalLanguage,
                               boolean accepted,Tracks original){
        return actualSource(song,translation,externalSource,externalLanguage,accepted,original,null);
    }
    static String actualSource(Object song,boolean translation,String externalSource,String externalLanguage,
                               boolean accepted,Tracks original,PronunciationProof expectedPronunciation){
        if(!translation){
            PronunciationProof current=pronunciationProof(song);
            if(current==null)return "";
            if(!externalSource.isEmpty()&&externalLanguage.equals(current.language))
                return accepted&&current.sameContent(expectedPronunciation)?externalSource:"";
            return original!=null&&original.matches(false,current.language,current.fingerprint)
                ?ContentLanguageExternalLyrics.APPLE:"";
        }
        String language=selectedLanguage(song,true);
        if(!selectedTrack(song,true,language))return "";
        if(!externalSource.isEmpty()&&externalLanguage.equals(language))return accepted?externalSource:"";
        try{
            return original!=null&&original.matches(true,language,trackFingerprint(song,true))
                ?ContentLanguageExternalLyrics.APPLE:"";
        }catch(Exception unavailable){return "";}
    }
    /** In-memory digest only: include all bounded line content and real
     * pronunciation word scopes, never output lyrics or these hashes to logs. */
    private static String trackFingerprint(Object song,boolean translation)throws Exception{
        Object sections=call(song,"getSections");
        if(sections==null)return "";
        StringBuilder text=new StringBuilder();
        int linesRead=0,wordsRead=0;
        boolean visible=false;
        try{
            int count=boundedSize(sections,128);text.append(count).append('|');
            for(int i=0;i<count;i++){
                Object sectionPtr=call(sections,"get",new Class<?>[]{long.class},(long)i);
                try{
                    Object section=call(sectionPtr,"get"),lines=call(section,"getLines");
                    try{
                        int n=boundedSize(lines,512);
                        if((linesRead+=n)>512)throw new IllegalStateException("Lyric track line bound");
                        text.append(n).append('|');
                        for(int j=0;j<n;j++){
                            Object linePtr=call(lines,"get",new Class<?>[]{long.class},(long)j);
                            try{
                                Object line=call(linePtr,"get");timings(line,text);
                                String html=Objects.toString(call(line,translation?"getHtmlTranslationLineText":"getHtmlPronunciationLineText"),"");
                                visible|=visibleText(html);appendText(text,html);
                                if(!translation){
                                    Object words=call(line,"getPronunciationWords");
                                    try{
                                        int size=words==null?0:boundedSize(words,4096);
                                        if((wordsRead+=size)>4096)throw new IllegalStateException("Lyric track word bound");
                                        text.append(size).append('|');
                                        for(int k=0;k<size;k++){
                                            Object wordPtr=call(words,"get",new Class<?>[]{long.class},(long)k);
                                            try{
                                                Object word=call(wordPtr,"get");timings(word,text);
                                                String value=Objects.toString(call(word,"getHtmlLineText"),"");
                                                visible|=visibleText(value);appendText(text,value);
                                            }finally{release(wordPtr);}
                                        }
                                    }finally{release(words);}
                                }
                            }finally{release(linePtr);}
                        }
                    }finally{release(lines);}
                }finally{release(sectionPtr);}
            }
        }finally{release(sections);}
        return visible?ContentLanguageCache.digest(text.toString()):"";
    }
    private static void appendText(StringBuilder out,String text){
        if(text.length()>65536||out.length()+text.length()>2*ContentLanguageLyricsCache.MAX_DOCUMENT_BYTES)
            throw new IllegalStateException("Lyric track content bound");
        out.append(text.length()).append(':').append(text).append('|');
    }

    static boolean hasNonemptyLines(Object song,boolean translation)throws Exception{
        if(!translation)return !trackFingerprint(song,false).isEmpty();
        Object sections=call(song,"getSections");
        if(sections==null)return false;
        try{
            int count=boundedSize(sections,128),checked=0;
            for(int i=0;i<count;i++){
                Object sectionPtr=call(sections,"get",new Class<?>[]{long.class},(long)i);
                try{
                    Object section=call(sectionPtr,"get"),lines=call(section,"getLines");
                    try{
                        int n=boundedSize(lines,1024);
                        for(int j=0;j<n&&checked++<512;j++){
                            Object linePtr=call(lines,"get",new Class<?>[]{long.class},(long)j);
                            try{
                                Object line=call(linePtr,"get");
                                if(visibleText(Objects.toString(call(line,translation?"getHtmlTranslationLineText":"getHtmlPronunciationLineText"),"")))return true;
                            }finally{release(linePtr);}
                        }
                        if(checked>=512)return false;
                    }finally{release(lines);}
                }finally{release(sectionPtr);}
            }
            return false;
        }finally{release(sections);}
    }
    static boolean visibleText(String html){
        if(html==null||html.isEmpty())return false;
        String value=html.replaceAll("<[^>]*>","").replaceAll(
            "(?i)&(?:nbsp|ensp|emsp|thinsp|hairsp|shy|zwnj|zwj|lrm|rlm|NoBreak|ZeroWidthSpace|Tab|NewLine);","");
        java.util.regex.Matcher entities=java.util.regex.Pattern.compile(
            "(?i)&#(x[0-9a-f]{1,6}|[0-9]{1,7});").matcher(value);
        StringBuffer decoded=new StringBuffer();
        while(entities.find()){
            String token=entities.group(1);
            int point=Integer.parseInt(token.charAt(0)=='x'||token.charAt(0)=='X'?token.substring(1):token,
                token.charAt(0)=='x'||token.charAt(0)=='X'?16:10);
            String text=Character.isValidCodePoint(point)?new String(Character.toChars(point)):entities.group();
            entities.appendReplacement(decoded,java.util.regex.Matcher.quoteReplacement(text));
        }
        entities.appendTail(decoded);
        return !decoded.toString().replaceAll("[\\s\\p{Z}\\p{Cf}]","").isEmpty();
    }
    private static List<String> languages(Object song, String field) throws Exception {
        Object vector = call(song, "get" + field + "Languages");
        if (vector == null) return Collections.emptyList();
        try {
            long count = ((Number)call(vector, "size")).longValue();
            if (count < 0 || count > 256) throw new IllegalStateException("Unbounded lyric language vector");
            ArrayList<String> values = new ArrayList<>();
            for (long i=0;i<count;i++) {
                String value = Objects.toString(call(vector,"get",new Class<?>[]{long.class},i), "");
                if (value.length() > 80) throw new IllegalStateException("Invalid lyric language vector");
                values.add(value);
            }
            return values;
        } finally { release(vector); }
    }
    /** Compare original native line/word clocks before any display selections; never edits timing. */
    String timeline(Object song) throws Exception {
        StringBuilder value = new StringBuilder();
        value.append(call(song,"getDuration")).append('/').append(call(song,"getTiming"));
        Object sections = call(song,"getSections");
        int[] total = {0,0};
        try {
            int count = boundedSize(sections, 10000); value.append('|').append(count);
            for(int i=0;i<count;i++) {
                Object sectionPtr = call(sections,"get",new Class<?>[]{long.class},(long)i);
                try {
                    Object section = call(sectionPtr,"get"); timings(section,value);
                    Object lines = call(section,"getLines");
                    try {
                        int linesCount = boundedSize(lines,10000); value.append(':').append(linesCount);
                        for(int j=0;j<linesCount;j++) {
                            if(++total[0]>10000) throw new IllegalStateException("Lyric line bound");
                            Object linePtr = call(lines,"get",new Class<?>[]{long.class},(long)j);
                            try {
                                Object line = call(linePtr,"get"); value.append('#').append(call(line,"getLineId")); timings(line,value);
                                value.append('t').append(ContentLanguageCache.digest(
                                    Objects.toString(call(line,"getHtmlLineText"),"")));
                                Object words = call(line,"getWords");
                                try {
                                    int wordCount = boundedSize(words,10000); value.append(':').append(wordCount);
                                    for(int k=0;k<wordCount;k++) {
                                        if(++total[1]>100000) throw new IllegalStateException("Lyric word bound");
                                        Object wordPtr=call(words,"get",new Class<?>[]{long.class},(long)k);
                                        try {
                                            Object word=call(wordPtr,"get");
                                            value.append('_').append(call(word,"getWordId"));timings(word,value);
                                            // Same clocks/counts do not prove the original text survived.
                                            // This fingerprint stays in memory and is never logged.
                                            value.append('t').append(ContentLanguageCache.digest(
                                                Objects.toString(call(word,"getHtmlLineText"),"")));
                                        }
                                        finally {release(wordPtr);}
                                    }
                                } finally {release(words);}
                            } finally {release(linePtr);}
                        }
                    } finally {release(lines);}
                } finally {release(sectionPtr);}
            }
        } finally {release(sections);}
        return ContentLanguageCache.digest(value.toString());
    }
    private static int boundedSize(Object vector,int max)throws Exception {
        if(vector==null)throw new IllegalStateException("Missing lyric timing vector");
        long size=((Number)call(vector,"size")).longValue();
        if(size<0||size>max)throw new IllegalStateException("Lyric vector bound");return (int)size;
    }
    private static void timings(Object timing,StringBuilder out)throws Exception {
        out.append('[').append(call(timing,"getBegin")).append(',').append(call(timing,"getEnd")).append(']');
    }
    static Object call(Object owner,String method)throws Exception {return call(owner,method,new Class<?>[0]);}
    static Object call(Object owner,String method,Class<?>[] types,Object...args)throws Exception {
        if((method.equals("setPronunciation")||method.equals("setScript"))&&types.length==1&&types[0]==String.class)
            synchronized(pronunciationLock){
                // Module-originated calls must not dereference a song wrapper
                // after its registered shared-pointer root was destroyed.
                if(lifeFor(owner)==null)return Boolean.FALSE;
                return invoke(owner,method,types,args);
            }
        return invoke(owner,method,types,args);
    }
    private static Object invoke(Object owner,String method,Class<?>[] types,Object...args)throws Exception {
        Method reflected=owner.getClass().getMethod(method,types);
        PronunciationAttempt attempt=null;
        boolean pronunciation=method.equals("setPronunciation")&&types.length==1&&types[0]==String.class;
        boolean script=method.equals("setScript")&&types.length==1&&types[0]==String.class;
        synchronized(pronunciationLock){
            if(observedPronunciationSetters.contains(reflected)){pronunciation=false;script=false;}
        }
        if(pronunciation||script)attempt=beforePronunciation(owner);
        Object result=null;boolean returned=false;
        try{result=reflected.invoke(owner,args);returned=true;return result;}
        catch(InvocationTargetException e){Throwable cause=e.getCause();if(cause instanceof LinkageError)throw new IllegalStateException("Lyric native implementation unavailable",cause);if(cause instanceof Error)throw (Error)cause;if(cause instanceof Exception)throw (Exception)cause;throw e;}
        finally{
            if(pronunciation)afterPronunciation(owner,args.length==1?Objects.toString(args[0],""):"",
                returned&&Boolean.TRUE.equals(result),attempt);
            else if(script)afterScript(attempt);
        }
    }
    private static Object optional(Object owner,String name){try{return call(owner,name);}catch(Exception unavailable){return null;}}
    static void release(Object owned){if(owned!=null){forgetPointer(owned);try{call(owned,"deallocate");}catch(Exception ignored){}}}
}
