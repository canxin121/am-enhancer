package cn.cxits.amenhancer;

import java.lang.reflect.*;
import java.util.*;

/** Audited native parser/member boundary; only calls selection APIs after advertised availability. */
final class ContentLanguageLyricsNative {
    static final String PARSER = "com.apple.android.music.ttml.javanative.TTMLParser$TTMLParserNative";
    static final String SONG = "com.apple.android.music.ttml.javanative.model.SongInfo$SongInfoNative";
    static final String POINTER = "com.apple.android.music.ttml.javanative.model.SongInfo$SongInfoPtr";
    private final ClassLoader loader;
    // Probe only a fixed, identity-free document. It is never persisted or displayed.
    private static final String IDENTITY_PROBE = "<tt xmlns=\"http://www.w3.org/ns/ttml\" xml:lang=\"en\"><body><div><p begin=\"00:00:00.000\" end=\"00:00:01.000\">AM Enhancer parser probe</p></div></body></tt>";
    private volatile int negativeSentinelState; // 0 unknown, 1 verified -1, 2 rejected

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
        song.getDeclaredMethod("getLanguage"); song.getDeclaredMethod("getAdamId"); song.getDeclaredMethod("getQueueId");
        song.getDeclaredMethod("setAdamId", long.class); song.getDeclaredMethod("setQueueId", long.class);
        song.getDeclaredMethod("setLyricsId", String.class); song.getDeclaredMethod("getSections");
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
    private synchronized boolean verifiedNegativeSentinel() throws Exception {
        if (negativeSentinelState != 0) return negativeSentinelState == 1;
        Object parser = null, pointer = null;
        negativeSentinelState = 2; // A failed or unexpected probe remains fail-closed.
        try {
            parser = Class.forName(PARSER, false, loader).getDeclaredConstructor().newInstance();
            pointer = call(parser, "songInfoFromTTML", new Class<?>[]{String.class}, IDENTITY_PROBE);
            Object song = pointer == null ? null : call(pointer, "get");
            if (song != null && !Boolean.TRUE.equals(optional(song, "isNull"))
                    && ((Number) call(song, "getAdamId")).longValue() == -1) negativeSentinelState = 1;
            ContentLanguageTrace.event("CONTENT_LYRIC_IDENTITY_AUDIT", "source", "FIXED_TTML",
                "state", negativeSentinelState == 1 ? "UNASSIGNED_MINUS_ONE" : "UNEXPECTED_NATIVE_ID",
                "audited", Boolean.toString(negativeSentinelState == 1));
            return negativeSentinelState == 1;
        } finally { release(pointer); release(parser); }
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
            long expected = Long.parseLong(expectedCatalog), embedded = ((Number)call(song,"getAdamId")).longValue();
            // Audited Apple 6.5.3 DEX assigns the response's catalog ID after
            // songInfoFromTTML. A native -1 can therefore be an unassigned value,
            // not a second resource. Accept it only after this exact parser also
            // produces -1 for our fixed document. The response envelope and cache
            // identity checks still precede this boundary; positive mismatches fail.
            boolean unassigned = embedded == 0 || (embedded == -1 && verifiedNegativeSentinel());
            if (expected <= 0 || (!unassigned && embedded != expected)) {
                String reason = embedded < 0 ? "NATIVE_ID_UNASSIGNED_NEGATIVE" : "EMBEDDED_OTHER_CATALOG";
                ContentLanguageTrace.event("CONTENT_LYRIC_IDENTITY", "resource", ContentLanguageTrace.ref("resource", "songs:" + expectedCatalog),
                    "model", embedded > 0 ? ContentLanguageTrace.ref("resource", "songs:" + embedded) : "none",
                    "reason", reason, "identity_match", "false");
                // Do not treat a negative sentinel or another edition as verified
                // without a separately audited host/parser contract.
                throw new CatalogIdentityException(reason);
            }
            // Host does exactly this after parsing the independently identified response.
            call(song,"setAdamId",new Class<?>[]{long.class},expected);
            call(song,"setQueueId",new Class<?>[]{long.class},queueId);
            call(song,"setLyricsId",new Class<?>[]{String.class},lyricsId == null ? "" : lyricsId);
            Parsed parsed = new Parsed(pointer, song); pointer = null; return parsed;
        } finally { release(pointer); release(parser); }
    }
    Choice select(Object song, ContentLanguageLyricsPolicy.Selection selection) throws Exception {
        String sourceLanguage = Objects.toString(call(song, "getLanguage"), "");
        String translation = ContentLanguageLyricsPolicy.matchLanguage(selection.translation, languages(song, "Translation"));
        String script = ContentLanguageLyricsPolicy.matchScript(selection.script, languages(song, "Script"));
        String pronunciation = ContentLanguageLyricsPolicy.matchPronunciation(selection, languages(song, "Pronunciation"));
        boolean translated = choose(song, "Translation", translation), scripted = choose(song, "Script", script), pronounced = choose(song, "Pronunciation", pronunciation);
        return new Choice(sourceLanguage, translation, script, pronunciation,
            state(!selection.translation.isEmpty(), translation, translated), state(!selection.script.isEmpty(), script, scripted),
            state(!selection.pronunciation.isEmpty() || !selection.pronunciationScript.isEmpty(), pronunciation, pronounced), translated, scripted, pronounced);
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
                                Object words = call(line,"getWords");
                                try {
                                    int wordCount = boundedSize(words,10000); value.append(':').append(wordCount);
                                    for(int k=0;k<wordCount;k++) {
                                        if(++total[1]>100000) throw new IllegalStateException("Lyric word bound");
                                        Object wordPtr=call(words,"get",new Class<?>[]{long.class},(long)k);
                                        try {Object word=call(wordPtr,"get");value.append('_').append(call(word,"getWordId"));timings(word,value);}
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
