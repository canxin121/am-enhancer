package cn.cxits.amenhancer;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.*;

/**
 * Independent, account-scoped lyric source selection and bounded disk cache.
 * Never writes Apple preferences or feeds a third-party response through the
 * Apple HTTP endpoint. Only the current observed song may consume a result.
 */
final class ContentLanguageExternalLyrics {
    static final String AUTO="auto",OFF="off",TRANSLATION="translation",PRONUNCIATION="pronunciation";
    private static final long SEARCH_TTL=24L*3600_000,NEGATIVE_TTL=30L*60_000;
    private static final long MAX_DISK_BYTES=12L*1024*1024;
    private static final int MAX_RECORDS=64,MAX_ENTRIES=16;
    private static final AtomicInteger diagnostics=new AtomicInteger();
    private static final String MATCH_REVISION="lyric-overlap-search-v2";
    static final String APPLE="apple";
    private static final ThreadPoolExecutor readers=new ThreadPoolExecutor(2,2,30,TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(24),r->{Thread t=new Thread(r,"AMEnhancer-external-lyrics");t.setDaemon(true);return t;},
        new ThreadPoolExecutor.AbortPolicy());
    private static final Map<String,Entry> memory=new LinkedHashMap<>();
    private static volatile String account="";
    private static volatile File directory;
    private ContentLanguageExternalLyrics(){}
    static final class Option {
        final String key;final int score;final boolean translation,pronunciation,ready;
        final String provider,title,artist,album;
        final long durationSeconds;
        Option(String key,int score,boolean translation,boolean pronunciation,boolean ready,
               String provider,String title,String artist,String album,long durationSeconds){
            this.key=key;this.score=score;this.translation=translation;this.pronunciation=pronunciation;this.ready=ready;
            this.provider=provider;this.title=title;this.artist=artist;this.album=album;this.durationSeconds=durationSeconds;
        }
    }
    /** One real provider per card. AUTO/OFF remain internal policy values. */
    static final class DisplayOption {
        final String key,provider,title,artist,album;
        final long durationSeconds;
        final int score;
        final boolean ready,available,applied,apple;
        DisplayOption(String key,String provider,String title,String artist,String album,long duration,
                      int score,boolean ready,boolean available,boolean applied,boolean apple){
            this.key=key;this.provider=provider;this.title=title;this.artist=artist;
            this.album=album;durationSeconds=duration;this.score=score;
            this.ready=ready;this.available=available;this.applied=applied;this.apple=apple;
        }
    }
    static List<DisplayOption> displayOptions(ContentLanguageCache.Item item,boolean translation,
                                               String appliedKey,boolean appleVerified){
        List<DisplayOption> result=new ArrayList<>();
        if(item==null)return result;
        if(appleVerified)
            result.add(new DisplayOption(APPLE,"apple",item.originalTitle,item.originalArtist,
                item.originalAlbum,0,120,true,true,APPLE.equals(appliedKey),true));
        for(Option candidate:options(item,translation)){
            boolean available=translation?candidate.translation:candidate.pronunciation;
            result.add(new DisplayOption(candidate.key,candidate.provider,candidate.title,candidate.artist,
                candidate.album,candidate.durationSeconds,candidate.score,candidate.ready,
                available,candidate.key.equals(appliedKey),false));
        }
        return result;
    }
    static final class Projection {
        final String ttml,translationSource,pronunciationSource,translationLanguage,pronunciationLanguage;
        Projection(String ttml,String translationSource,String pronunciationSource){
            this(ttml,translationSource,pronunciationSource,"","");
        }
        Projection(String ttml,String translationSource,String pronunciationSource,
                   String translationLanguage,String pronunciationLanguage){
            this.ttml=ttml;this.translationSource=translationSource;this.pronunciationSource=pronunciationSource;
            this.translationLanguage=translationLanguage;this.pronunciationLanguage=pronunciationLanguage;
        }
    }
    private static final class Entry {
        final ContentLanguageCache.Item item;final String hash,namespace;final File root;
        final Map<String,ContentLanguageExternalLyricsProvider.Candidate> candidates=new LinkedHashMap<>();
        long searchedAt,retryAt,revision,durationSeconds;
        String nativeOriginal="";
        int outstanding;
        volatile Runnable onUpdate=()->{};
        String choiceT=AUTO,choiceP=AUTO;
        boolean loaded,loading,searching;
        Entry(ContentLanguageCache.Item item,String namespace,File root){
            this.item=item;this.namespace=namespace;this.root=root;
            hash=ContentLanguageCache.digest(MATCH_REVISION+"\n"+namespace+"\n"+item.sourceId+"\n"+item.catalogId+"\n"+item.originalTitle+"\n"+item.originalArtist+"\n"+item.originalAlbum);
        }
        String selected(boolean translation){return translation?choiceT:choiceP;}
    }
    static synchronized void ready(File storageRoot,String namespace){
        if(storageRoot==null||namespace==null||!namespace.matches("[0-9a-f]{64}"))return;
        File dir=new File(new File(storageRoot,"external-lyrics"),namespace);
        if(!namespace.equals(account)||directory==null||!directory.equals(dir)){account=namespace;directory=dir;memory.clear();}
    }
    static synchronized void invalidateAccount(){account="";directory=null;memory.clear();}
    /** The existing explicit lyric-cache clear also withdraws supplementary
     * selections. Only files in this account's hashed external namespace go. */
    static synchronized void clearSelected(File root,String namespace){
        if(root==null||namespace==null||!namespace.matches("[0-9a-f]{64}"))return;
        File target=new File(new File(root,"external-lyrics"),namespace);
        if(target.equals(directory))memory.clear();
        File[] records=target.listFiles((dir,name)->name.matches("[0-9a-f]{64}\\.json"));
        if(records!=null)for(File file:records)file.delete();
    }
    private static synchronized Entry find(ContentLanguageCache.Item item,boolean create){
        if(item==null||item.preserveOriginal||!"songs".equals(item.resourceType)||item.originalTitle.isEmpty()
                ||item.originalArtist.isEmpty()||account.isEmpty()||directory==null)return null;
        String hash=ContentLanguageCache.digest(MATCH_REVISION+"\n"+account+"\n"+item.sourceId+"\n"+item.catalogId+"\n"+item.originalTitle+"\n"+item.originalArtist+"\n"+item.originalAlbum);
        Entry entry=memory.get(hash);
        if(entry==null&&create){
            entry=new Entry(item,account,directory);memory.put(hash,entry);
            while(memory.size()>MAX_ENTRIES){Iterator<String> iter=memory.keySet().iterator();iter.next();iter.remove();}
        }
        return entry;
    }
    private static synchronized boolean current(Entry e){
        return e!=null&&account.equals(e.namespace)&&directory!=null
            &&directory.equals(e.root)&&memory.get(e.hash)==e;
    }
    static void observe(ContentLanguageCache.Item item,Runnable onUpdate){observe(item,0,onUpdate);}
    static void observe(ContentLanguageCache.Item item,long seconds,Runnable onUpdate){
        Entry e=find(item,true);if(e==null)return;
        if(onUpdate!=null)e.onUpdate=onUpdate;
        synchronized(e){
            if(seconds>=20&&seconds<=1800)e.durationSeconds=seconds;
            if(!e.loaded){
                if(e.loading)return;
                e.loading=true;
                if(!submit(()->{load(e);boolean existing;synchronized(e){
                    e.loaded=true;e.loading=false;existing=!e.candidates.isEmpty();
                }if(existing)notifyUpdate(e);searchIfNeeded(e,false);}))
                    synchronized(e){e.loading=false;}
                return;
            }
        }
        searchIfNeeded(e,false);
    }
    static void refresh(ContentLanguageCache.Item item){
        Entry e=find(item,false);if(e!=null)searchIfNeeded(e,true);
    }
    static boolean searching(ContentLanguageCache.Item item){
        Entry e=find(item,false);
        if(e==null)return false;
        synchronized(e){return e.loading||e.searching;}
    }
    private static void trace(String provider,String result,int candidates){
        if(diagnostics.incrementAndGet()<=48)HostRuntime.log("CONTENT_EXTERNAL_LYRICS_SEARCH",
            "provider="+provider+" result="+result+" candidates="+candidates);
    }
    private static void searchIfNeeded(Entry e,boolean force){
        if(Boolean.getBoolean("amenhancer.externalLyrics.disableNetwork"))return;
        synchronized(e){
            long now=System.currentTimeMillis();
            if(!current(e)||e.searching||(!force&&(now<e.retryAt||now-e.searchedAt<(e.candidates.isEmpty()?NEGATIVE_TTL:SEARCH_TTL))))return;
            e.searching=true;e.outstanding=2;e.searchedAt=now;
        }
        for(String provider:new String[]{ContentLanguageExternalLyricsProvider.NETEASE,ContentLanguageExternalLyricsProvider.QQ}){
            if(!submit(()->{
                try{
                    if(!current(e))return;
                    // Two distinct providers run concurrently; each has a single search
                    // and at most one speculative material fetch per observed song.
                    List<ContentLanguageExternalLyricsProvider.Candidate> found=
                        ContentLanguageExternalLyricsProvider.search(provider,e.item,e.durationSeconds);
                    trace(provider,"COMPLETE",found.size());
                    if(current(e))synchronized(e){
                        for(ContentLanguageExternalLyricsProvider.Candidate candidate:found)e.candidates.put(candidate.key(),candidate);
                        e.revision++;
                    }
                    notifyUpdate(e);
                    // Prefetch a small, ranked group so lyric overlap can
                    // rescue alternate languages/titles during auto matching.
                    // Remaining results stay in the manual list and are
                    // fetched only when explicitly selected.
                    for(int index=0;index<Math.min(4,found.size());index++){
                        if(!current(e))break;
                        ContentLanguageExternalLyricsProvider.Candidate candidate=found.get(index);
                        try{
                            ContentLanguageExternalLyricsProvider.fetch(candidate);
                            synchronized(e){e.revision++;}
                            notifyUpdate(e);
                        }catch(Exception unavailable){/* Keep candidate selectable. */}
                    }
                }catch(Exception failure){
                    trace(provider,"FAILED_"+failure.getClass().getSimpleName(),0);
                    synchronized(e){e.retryAt=Math.max(e.retryAt,System.currentTimeMillis()+NEGATIVE_TTL);}
                }finally{
                    synchronized(e){
                        // Record is safe to persist even when the other provider is
                        // running: state is copied under the same monitor.
                        e.revision++;
                    }
                    save(e);
                    synchronized(e){if(--e.outstanding<=0){e.outstanding=0;e.searching=false;}}
                }
            }))synchronized(e){
                e.retryAt=System.currentTimeMillis()+NEGATIVE_TTL;
                if(--e.outstanding<=0){e.outstanding=0;e.searching=false;}
            }
        }
    }
    private static boolean submit(Runnable work){
        try{readers.execute(work);return true;}
        catch(RejectedExecutionException overflow){return false;}
    }
    static List<Option> options(ContentLanguageCache.Item item,boolean translation){
        Entry e=find(item,true);if(e==null)return Collections.emptyList();
        List<Option> out=new ArrayList<>();
        synchronized(e){
            for(ContentLanguageExternalLyricsProvider.Candidate c:e.candidates.values()){
                out.add(new Option(c.key(),c.score,c.available(true),c.available(false),c.fetched,
                    c.provider,c.title,c.artist,c.album,c.durationSeconds));
            }
        }
        out.sort((a,b)->Integer.compare(b.score,a.score));return out;
    }
    static String selected(ContentLanguageCache.Item item,boolean translation){
        Entry e=find(item,false);if(e==null)return AUTO;
        synchronized(e){return e.selected(translation);}
    }
    /** For the picker, distinguish the chosen policy from native-accepted
     * material. No source may be called Apple-official without provenance. */
    static String actualSourceLabel(boolean translation,String nativeSourceKey){
        String track=translation?"翻译":"注音";
        if(nativeSourceKey!=null){
            if(nativeSourceKey.startsWith("qq:"))
                return "当前实际"+track+"：QQ 音乐（已接入原生歌词）";
            if(nativeSourceKey.startsWith("netease:"))
                return "当前实际"+track+"：网易云音乐（已接入原生歌词）";
            if("native".equals(nativeSourceKey))
                return "当前实际"+track+"：原生轨道（提供者未确定）";
        }
        return "当前实际"+track+"：尚未确认已接入的来源";
    }
    static void select(ContentLanguageCache.Item item,boolean translation,String choice){
        Entry e=find(item,true);if(e==null)return;
        synchronized(e){
            if(!AUTO.equals(choice)&&!OFF.equals(choice)&&!APPLE.equals(choice)
                    &&!e.candidates.containsKey(choice))return;
            if(translation)e.choiceT=choice;else e.choiceP=choice;
            e.revision++;
        }
        save(e);notifyUpdate(e);
        if(!AUTO.equals(choice)&&!OFF.equals(choice)&&!APPLE.equals(choice)){
            ContentLanguageExternalLyricsProvider.Candidate c;
            synchronized(e){c=e.candidates.get(choice);}
            if(c!=null&&!c.fetched)submit(()->{
                try{ContentLanguageExternalLyricsProvider.fetch(c);}catch(Exception failure){return;}
                synchronized(e){e.revision++;}save(e);notifyUpdate(e);
            });
        }
    }
    private static ContentLanguageExternalLyricsProvider.Candidate pick(
            Entry e,boolean translation,String apple,boolean nativeAvailable){
        return pick(e,translation,apple,nativeAvailable,Collections.emptySet());
    }
    private static ContentLanguageExternalLyricsProvider.Candidate pick(
            Entry e,boolean translation,String apple,boolean nativeAvailable,Set<String> skipped){
        String selected=e.selected(translation);
        if(OFF.equals(selected)||APPLE.equals(selected)&&nativeAvailable)return null;
        if(!AUTO.equals(selected)&&!APPLE.equals(selected)){
            ContentLanguageExternalLyricsProvider.Candidate c=e.candidates.get(selected);
            // Explicit per-song user choices are not hidden for title/artist
            // or version spelling differences. Apply-time alignment still
            // guards the actual Apple lyric document.
            if(c!=null&&!skipped.contains(c.key())&&c.available(translation)
                    &&(apple==null||apple.isEmpty()
                        ||ContentLanguageExternalLyricsDocument.originalSimilarity(apple,c.original)>=30))
                return c;
            // A persisted manual ID may disappear or become unavailable;
            // keep the app capable of using another high-confidence source.
        }
        ContentLanguageExternalLyricsProvider.Candidate best=null;
        int bestWeight=Integer.MIN_VALUE;
        for(ContentLanguageExternalLyricsProvider.Candidate candidate:e.candidates.values()){
            if(skipped.contains(candidate.key())||!candidate.available(translation))continue;
            int overlap=apple==null||apple.isEmpty()?-1:
                ContentLanguageExternalLyricsDocument.originalSimilarity(apple,candidate.original);
            if(overlap>=0&&overlap<43)continue;
            if(overlap<0&&!fallbackIdentity(e,candidate))continue;
            int weight=candidate.score+(overlap<0?0:overlap*2);
            if(best==null||weight>bestWeight
                ||weight==bestWeight&&prefer(candidate,translation)>prefer(best,translation)){
                best=candidate;bestWeight=weight;
            }
        }
        // Without an Apple body, equal-confidence alternative recordings
        // with different words or timing are ambiguous, not an auto pick.
        if(best!=null&&(apple==null||apple.isEmpty())){
            for(ContentLanguageExternalLyricsProvider.Candidate c:e.candidates.values()){
                if(c!=best&&c.score==best.score&&c.available(translation)
                    &&ContentLanguageExternalLyricsDocument.sourceSimilarity(c.original,best.original)<45)return null;
            }
        }
        return best;
    }
    private static boolean fallbackIdentity(Entry e,ContentLanguageExternalLyricsProvider.Candidate candidate){
        long seconds=e.durationSeconds,duration=candidate.durationSeconds;
        boolean time=seconds>=20&&duration>=20&&Math.abs(seconds-duration)<=12;
        if(!time)return false;
        boolean album=ContentLanguageExternalLyricsDocument.textSimilarity(e.item.originalAlbum,candidate.album)>=65;
        if(album&&candidate.score>=55)return true;
        for(ContentLanguageExternalLyricsProvider.Candidate other:e.candidates.values()){
            if(other==candidate||other.provider.equals(candidate.provider)||other.original.isEmpty())continue;
            if(ContentLanguageExternalLyricsDocument.sourceSimilarity(candidate.original,other.original)>=57
                    &&other.durationSeconds>0&&Math.abs(other.durationSeconds-duration)<=14)return true;
        }
        return false;
    }
    private static int prefer(ContentLanguageExternalLyricsProvider.Candidate c,boolean translation){
        // Stable and independent tie-break order, not response completion order.
        return c.provider.equals(translation?"netease":"qq")?1:0;
    }
    private static String originalSignature(ContentLanguageExternalLyricsProvider.Candidate candidate){
        StringBuilder text=new StringBuilder();
        for(ContentLanguageExternalLyricsDocument.Line line:ContentLanguageExternalLyricsDocument.lines(candidate.original)){
            text.append(line.ms/1000).append(':').append(ContentLanguageExternalLyricsDocument.normalized(line.text)).append(';');
        }
        return text.toString();
    }
    static Projection project(ContentLanguageCache.Item item,String apple,String wantedTranslation,String nativeSourceLanguage,
                              boolean nativeTranslation,boolean nativePronunciation){
        Entry e=find(item,false);if(e==null)return new Projection(apple,"","");
        ContentLanguageExternalLyricsProvider.Candidate t,p;
        synchronized(e){
            if(apple!=null&&!apple.isEmpty()&&apple.length()<ContentLanguageExternalLyricsDocument.MAX_TEXT)
                e.nativeOriginal=apple;
            // An official track wins automatically, but an explicit choice
            // of QQ/NetEase is still allowed to replace that policy.
            t=nativeTranslation&&(AUTO.equals(e.choiceT)||APPLE.equals(e.choiceT))
                ?null:pick(e,true,apple,nativeTranslation);
            p=nativePronunciation&&(AUTO.equals(e.choiceP)||APPLE.equals(e.choiceP))
                ?null:pick(e,false,apple,nativePronunciation);
        }
        if(t==null&&p==null)return new Projection(apple,"","");
        String tLanguage=validTranslation(wantedTranslation,t);
        // The available QQ/NetEase translation is Chinese even when Apple's
        // system-language getter is en-US or an unrelated storefront locale.
        // Attach it truthfully as Chinese; the native lyric ViewModel must use
        // the advertised material language, never relabel it as English.
        if(t!=null&&tLanguage.isEmpty())tLanguage=validTranslation("zh-Hans",t);
        if(tLanguage.isEmpty())t=null;
        String original=p!=null?p.original:t!=null?t.original:"";
        if(apple==null||apple.isEmpty()){
            // When Apple supplies no lyrics there is no timeline against which
            // to prove the source. Require the audited playback duration AND
            // an exactly matching album for any automatically chosen result.
            // Explicit song-specific source selection is still available.
            ContentLanguageExternalLyricsProvider.Candidate base=t!=null?t:p;
            boolean manuallyChosen=(t!=null&&!AUTO.equals(e.choiceT))||(p!=null&&!AUTO.equals(e.choiceP));
            if(base==null)return new Projection(apple,"","");
            if(!manuallyChosen&&!fallbackIdentity(e,base))
                return new Projection(apple,"","");
        }
        String from=ContentLanguageLyricsPolicy.sourceLanguage(nativeSourceLanguage);
        if(from.isEmpty())from=ContentLanguageExternalLyricsDocument.detectLanguage(ContentLanguageExternalLyricsDocument.lines(original));
        String spoken=java.util.Locale.forLanguageTag(from).getLanguage();
        String pLanguage=spoken.equals("zh")||spoken.equals("cmn")?"zh-Latn":
            spoken.equals("en")?"":spoken+"-Latn";
        if(pLanguage.isEmpty())p=null;
        if(t==null&&p==null)return new Projection(apple,"","");
        ContentLanguageExternalLyricsDocument.Material mt=t==null?null:t.material(),mp=p==null?null:p.material();
        ContentLanguageExternalLyricsDocument.MergeResult merged=apple==null||apple.isEmpty()
            ?ContentLanguageExternalLyricsDocument.synthesizeDetailed(from,tLanguage,mt,pLanguage,mp)
            :ContentLanguageExternalLyricsDocument.mergeDetailed(apple,tLanguage,mt,pLanguage,mp);
        // AUTO chooses among material that can actually be aligned. An
        // otherwise stronger LRC-only candidate must not block a lower-ranked
        // provider with real word evidence. Manual choices remain explicit.
        if(p!=null&&merged.pronunciationRows==0&&!nativePronunciation&&apple!=null&&!apple.isEmpty()){
            Set<String> skipped=new HashSet<>();skipped.add(p.key());
            for(int attempt=0;attempt<8;attempt++){
                ContentLanguageExternalLyricsProvider.Candidate alternative;
                synchronized(e){
                    if(!AUTO.equals(e.choiceP))break;
                    alternative=pick(e,false,apple,false,skipped);
                }
                if(alternative==null)break;
                skipped.add(alternative.key());
                ContentLanguageExternalLyricsDocument.MergeResult retry=ContentLanguageExternalLyricsDocument.mergeDetailed(
                    apple,tLanguage,mt,pLanguage,alternative.material());
                if(retry.pronunciationRows>0){p=alternative;merged=retry;break;}
            }
        }
        String adapted=merged.ttml;
        if(adapted==null||adapted.isEmpty())return new Projection(apple,"","");
        if(adapted.equals(apple))return new Projection(apple,"","");
        // A rejected pronunciation alignment may accompany a valid translation.
        // Provider provenance follows each axis's actual write receipt, never
        // the requested candidate or a change elsewhere in the document.
        boolean wroteTranslation=t!=null&&merged.translationRows>0;
        boolean wrotePronunciation=p!=null&&merged.pronunciationRows>0;
        return new Projection(adapted,wroteTranslation?t.key():"",wrotePronunciation?p.key():"",
            wroteTranslation?tLanguage:"",wrotePronunciation?pLanguage:"");
    }
    /** Privacy-safe field-level diagnosis for already-observed current lyrics.
     * Do not record song title, source IDs, lyric lines or exact cache keys. */
    static String lyricMatchDiagnostics(ContentLanguageCache.Item item,String apple){
        Entry entry=find(item,false);
        if(entry==null)return "entry=missing";
        ContentLanguageExternalLyricsProvider.Candidate selected;
        int candidateCount;
        boolean manual;
        synchronized(entry){
            candidateCount=entry.candidates.size();
            manual=!AUTO.equals(entry.choiceT)&&!OFF.equals(entry.choiceT);
            selected=manual?entry.candidates.get(entry.choiceT):null;
        }
        int keyed=ContentLanguageExternalLyricsDocument.appleKeyedLineCount(apple);
        int originalLines=ContentLanguageExternalLyricsDocument.appleLineCount(apple);
        int overlap=selected==null?-1:
            ContentLanguageExternalLyricsDocument.originalSimilarity(apple,selected.original);
        int sourceLines=selected==null?0:ContentLanguageExternalLyricsDocument.lines(selected.original).size();
        int translationLines=selected==null?0:ContentLanguageExternalLyricsDocument.lines(selected.translation).size();
        return "candidates="+candidateCount+" manual="+manual+
            " appleLines="+originalLines+" appleKeyed="+keyed+
            " sourceLines="+sourceLines+" translationLines="+translationLines+
            " overlap="+overlap;
    }
    private static String validTranslation(String wanted,ContentLanguageExternalLyricsProvider.Candidate c){
        if(c==null)return "";
        // Both anonymous endpoints are primarily Chinese translations. Never
        // mislabel their Chinese text as English/French/etc.
        String language=wanted==null?"":wanted;
        if(!(language.equals("zh")||language.startsWith("zh-")))return "";
        if(language.equalsIgnoreCase("zh-Hant")||language.equalsIgnoreCase("zh-TW")
                ||language.equalsIgnoreCase("zh-HK")||language.equalsIgnoreCase("zh-MO"))
            return "";
        String text=c.translation;int chinese=0,nonSpace=0;
        for(int i=0;i<text.length();i++){
            char ch=text.charAt(i);if(ch>=0x4e00&&ch<=0x9fff)chinese++;
            if(Character.isLetter(ch))nonSpace++;
        }
        return chinese>=4&&chinese*4>=nonSpace?language:"";
    }
    private static void notifyUpdate(Entry e){
        if(!current(e))return;
        try{e.onUpdate.run();}catch(RuntimeException ignored){}
    }
    private static File file(Entry e){
        return e==null?null:new File(e.root,e.hash+".json");
    }
    private static void load(Entry e){
        File file=file(e);if(file==null||!file.isFile()||file.length()>650_000)return;
        try{
            JSONObject json=new JSONObject(new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8));
            if(!e.hash.equals(json.optString("key","")))return;
            JSONArray items=json.optJSONArray("items");
            synchronized(e){
                e.searchedAt=json.optLong("searched",0);e.retryAt=json.optLong("retry",0);
                // Legacy OFF persisted by the removed mode picker is not a
                // valid default in the new real-provider-only source gallery.
                // Migrate it to automatic best-source selection on load.
                String tChoice=json.optString("translation",AUTO);
                String pChoice=json.optString("pronunciation",AUTO);
                e.choiceT=OFF.equals(tChoice)?AUTO:tChoice;
                e.choiceP=OFF.equals(pChoice)?AUTO:pChoice;
                if(items!=null)for(int i=0;i<Math.min(48,items.length());i++){
                    JSONObject item=items.optJSONObject(i);if(item==null)continue;
                    String provider=item.optString("provider",""),id=item.optString("id","");
                    if(!provider.equals("qq")&&!provider.equals("netease"))continue;
                    if(!id.matches("[a-zA-Z0-9]{1,24}"))continue;
                    String title=item.optString("title",""),artist=item.optString("artist",""),
                        album=item.optString("album","");
                    long duration=item.optLong("duration",0);
                    int score=ContentLanguageExternalLyricsProvider.score(e.item,title,artist,album,duration,e.durationSeconds);
                    ContentLanguageExternalLyricsProvider.Candidate c=new ContentLanguageExternalLyricsProvider.Candidate(
                        provider,id,title,artist,album,duration,score);
                    c.original=ContentLanguageExternalLyricsDocument.bounded(item.optString("original",""));
                    c.translation=ContentLanguageExternalLyricsDocument.bounded(item.optString("tlyric",""));
                    c.pronunciation=ContentLanguageExternalLyricsDocument.bounded(item.optString("romalrc",""));
                    c.fetched=ContentLanguageExternalLyricsDocument.lines(c.original).size()>=2;
                    e.candidates.put(c.key(),c);
                }
            }
        }catch(Exception corrupt){/* Cache is opportunistic, never authority. */}
    }
    private static void save(Entry e){
        // Both providers can finish together. The complete snapshot and
        // atomic rename must be serialized per song, or an older one-provider
        // snapshot could overwrite a newer merged two-provider snapshot.
        synchronized(e){saveLocked(e);}
    }
    private static void saveLocked(Entry e){
        File target=file(e);if(target==null||!current(e))return;
        try{
            JSONObject json=new JSONObject().put("key",e.hash);
            JSONArray items=new JSONArray();
            synchronized(e){
                json.put("searched",e.searchedAt).put("retry",e.retryAt)
                    .put("translation",e.choiceT).put("pronunciation",e.choiceP);
                int count=0;
                for(ContentLanguageExternalLyricsProvider.Candidate c:e.candidates.values()){
                    if(count++>=48)break;
                    items.put(new JSONObject().put("provider",c.provider).put("id",c.id).put("title",c.title)
                        .put("artist",c.artist).put("album",c.album).put("duration",c.durationSeconds)
                        .put("score",c.score).put("original",c.original).put("tlyric",c.translation).put("romalrc",c.pronunciation));
                }
            }
            json.put("items",items);byte[] bytes=json.toString().getBytes(StandardCharsets.UTF_8);
            if(bytes.length>650_000)return;
            File parent=target.getParentFile();if(!parent.isDirectory()&&!parent.mkdirs())return;
            Path tmp=Files.createTempFile(parent.toPath(),"staged-",".tmp");
            try{
                Files.write(tmp,bytes);
                try{Files.move(tmp,target.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
                catch(AtomicMoveNotSupportedException unsupported){Files.move(tmp,target.toPath(),StandardCopyOption.REPLACE_EXISTING);}
                // Clear/account withdrawal may race the last rename. If it
                // wins, this stale write is revoked immediately.
                if(!current(e))Files.deleteIfExists(target.toPath());
            }finally{Files.deleteIfExists(tmp);}
            prune(parent);
        }catch(Exception storageUnavailable){/* Does not affect Apple's lyric path. */}
    }
    private static void prune(File folder){
        File[] items=folder.listFiles((dir,name)->name.endsWith(".json"));
        if(items==null)return;
        Arrays.sort(items,(a,b)->Long.compare(b.lastModified(),a.lastModified()));
        long size=0;
        for(int i=0;i<items.length;i++){
            long n=items[i].length();
            if(i>=MAX_RECORDS||size+n>MAX_DISK_BYTES)items[i].delete();
            else size+=n;
        }
    }
}
