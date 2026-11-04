package cn.cxits.amenhancer;

import java.lang.reflect.*;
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
        song.getDeclaredMethod("getTranslation"); song.getDeclaredMethod("getPronunciation");
        if (song.getDeclaredMethod("getScript").getReturnType() != String.class) throw new NoSuchMethodException("Lyric script readback ABI");
        song.getDeclaredMethod("getAdamId"); song.getDeclaredMethod("getQueueId");
        song.getDeclaredMethod("setAdamId", long.class); song.getDeclaredMethod("setQueueId", long.class);
        song.getDeclaredMethod("setLyricsId", String.class); song.getDeclaredMethod("getSections");
        Class<?> line=Class.forName("com.apple.android.music.ttml.javanative.model.LyricsLine$LyricsLineNative",false,loader);
        Class<?> word=Class.forName("com.apple.android.music.ttml.javanative.model.LyricsWord$LyricsWordNative",false,loader);
        for(String member:Arrays.asList("getHtmlLineText","getHtmlTranslationLineText","getHtmlPronunciationLineText"))
            if(line.getMethod(member).getReturnType()!=String.class)throw new NoSuchMethodException("Lyric line text ABI");
        if(word.getMethod("getHtmlLineText").getReturnType()!=String.class)throw new NoSuchMethodException("Lyric word text ABI");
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
        return !target.isEmpty() && Boolean.TRUE.equals(call(song,"has"+field,new Class<?>[]{String.class},target))
            && Boolean.TRUE.equals(call(song,"set"+field,new Class<?>[]{String.class},target));
    }
    /** Evidence copied only from a disposable parse of the unmodified Apple
     * document. Language keys alone never establish an official candidate. */
    static final class Tracks {
        static final Tracks NONE=new Tracks(Collections.emptyList(),Collections.emptyList());
        final List<String> translations,pronunciations;
        Tracks(List<String> translations,List<String> pronunciations){
            this.translations=Collections.unmodifiableList(new ArrayList<>(translations));
            this.pronunciations=Collections.unmodifiableList(new ArrayList<>(pronunciations));
        }
        List<String> languages(boolean translation){return translation?translations:pronunciations;}
        boolean available(boolean translation){return !languages(translation).isEmpty();}
        boolean contains(boolean translation,String language){return languages(translation).contains(language);}
        String preferred(boolean translation,String requested){
            List<String> offered=languages(translation);
            if(offered.isEmpty())return "";
            String matched=ContentLanguageLyricsPolicy.matchLanguage(requested==null?"":requested,offered);
            return matched.isEmpty()?offered.get(0):matched;
        }
    }
    /** The caller must release this original parse, never publish it. Probing
     * selects tracks to inspect their real native text; live pointers are not
     * suitable because an empty previous selection cannot be assumed restorable. */
    static Tracks inspectOriginalTracks(Object disposableOriginal){
        return new Tracks(inspectAxis(disposableOriginal,true),inspectAxis(disposableOriginal,false));
    }
    private static List<String> inspectAxis(Object song,boolean translation){
        List<String> verified=new ArrayList<>();
        try{
            int checked=0;
            for(String language:languages(song,translation?"Translation":"Pronunciation")){
                if(++checked>24)break;
                if(language.isEmpty())continue;
                if(selectTrack(song,translation,language))verified.add(language);
            }
        }catch(Exception unavailable){/* Incomplete evidence never creates a candidate. */}
        return verified;
    }
    static String selectedLanguage(Object song,boolean translation){
        try{return Objects.toString(call(song,translation?"getTranslation":"getPronunciation"),"");}
        catch(Exception unavailable){return "";}
    }
    /** Selection requires the setter, exact readback and nonempty native text. */
    static boolean selectTrack(Object song,boolean translation,String language){
        if(song==null||language==null||language.isEmpty())return false;
        String axis=translation?"Translation":"Pronunciation";
        try{
            return Boolean.TRUE.equals(call(song,"has"+axis,new Class<?>[]{String.class},language))
                &&Boolean.TRUE.equals(call(song,"set"+axis,new Class<?>[]{String.class},language))
                &&selectedTrack(song,translation,language);
        }catch(Exception unavailable){return false;}
    }
    static boolean selectedTrack(Object song,boolean translation,String language){
        if(song==null||language==null||language.isEmpty()||!language.equals(selectedLanguage(song,translation)))return false;
        try{
            return Boolean.TRUE.equals(call(song,translation?"hasTranslation":"hasPronunciation",
                new Class<?>[]{String.class},language))&&hasNonemptyLines(song,translation);
        }catch(Exception unavailable){return false;}
    }
    static String actualSource(Object song,boolean translation,String externalSource,String externalLanguage,
                               boolean accepted,Tracks original){
        String language=selectedLanguage(song,translation);
        if(!selectedTrack(song,translation,language))return "";
        if(!externalSource.isEmpty()&&externalLanguage.equals(language))return accepted?externalSource:"";
        return original!=null&&original.contains(translation,language)?ContentLanguageExternalLyrics.APPLE:"";
    }
    static boolean hasNonemptyLines(Object song,boolean translation)throws Exception{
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
        try{return owner.getClass().getMethod(method,types).invoke(owner,args);}
        catch(InvocationTargetException e){Throwable cause=e.getCause();if(cause instanceof LinkageError)throw new IllegalStateException("Lyric native implementation unavailable",cause);if(cause instanceof Error)throw (Error)cause;if(cause instanceof Exception)throw (Exception)cause;throw e;}
    }
    private static Object optional(Object owner,String name){try{return call(owner,name);}catch(Exception unavailable){return null;}}
    static void release(Object owned){if(owned!=null)try{call(owned,"deallocate");}catch(Exception ignored){}}
}
