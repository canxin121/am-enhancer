package cn.cxits.amenhancer;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;
import org.json.*;

/**
 * Anonymous, bounded, read-only community endpoints. These are not official
 * partner APIs, can be withdrawn without notice, and are never supplied with
 * Apple credentials or cookies. No audio, library history or IDs are sent.
 */
final class ContentLanguageExternalLyricsProvider {
    static final String NETEASE="netease", QQ="qq";
    static final int MAX_RESPONSE=768*1024,MAX_RESULTS=12,MAX_CANDIDATES=24;
    private static final String AGENT="AMEnhancer/0.1 (https://github.com/canxin121/am-enhancer; lyrics-only)";
    private static final Map<String,Long> backoff=new ConcurrentHashMap<>();
    private static final Map<String,Long> lastRequest=new ConcurrentHashMap<>();
    // A Chinese subtitle after an otherwise identical Latin title is a
    // translation label, not a different recording. Never strip Live,
    // Instrumental, Remix or other version tags to force an identity match.
    private static final Pattern TRANSLATED_TITLE=Pattern.compile("^(.+?)\\s*[（(]([\\p{IsHan}\\s·，。！!？?、：:]{2,40})[）)]\\s*$");
    private static final String[] DISTINCT_VERSIONS={"现场","现场版","演唱会","伴奏","纯音乐","混音","重制","翻唱","版本","试听","剪辑","器乐","原声","卡拉ok"};
    private ContentLanguageExternalLyricsProvider(){}
    interface Transport{JSONObject request(String url,JSONObject body)throws Exception;}
    static volatile Transport transport=ContentLanguageExternalLyricsProvider::request;

    static final class Failure extends IOException {
        final String reason;
        Failure(String reason){super(reason);this.reason=reason;}
    }
    static String failureCode(Exception failure){
        if(failure instanceof Failure)return ((Failure)failure).reason;
        if(failure instanceof SocketTimeoutException)return "NETWORK_TIMEOUT";
        if(failure instanceof UnknownHostException||failure instanceof ConnectException)return "NETWORK_UNAVAILABLE";
        if(failure instanceof JSONException)return "SOURCE_RESPONSE_INVALID";
        return "FETCH_FAILED";
    }
    static final class Candidate {
        final String provider,id,title,artist,album;
        final long durationSeconds;
        long songId;
        String translationFailure="",pronunciationFailure="";
        final int score;
        String original="",translation="",pronunciation="";
        // Content is published once, atomically via the final volatile flag.
        // Failed/partial replies never become selectable material.
        volatile boolean fetched;
        Candidate(String provider,String id,String title,String artist,String album,long seconds,int score){
            this.provider=provider;this.id=id;this.title=title;this.artist=artist;this.album=album;
            durationSeconds=seconds;this.score=score;
        }
        String key(){return provider+":"+id;}
        String unavailableReason(boolean translated){
            String reason=translated?translationFailure:pronunciationFailure;
            return !reason.isEmpty()?reason:translated?"SOURCE_TRANSLATION_MISSING":"SOURCE_PRONUNCIATION_MISSING";
        }
        ContentLanguageExternalLyricsDocument.Material material(){
            return new ContentLanguageExternalLyricsDocument.Material(original,translation,pronunciation);
        }
        boolean available(boolean translation){return fetched&&!ContentLanguageExternalLyricsDocument.lines(translation?this.translation:pronunciation).isEmpty();}
    }
    static String clean(String value){
        return ContentLanguageExternalLyricsDocument.normalized(value);
    }
    /** Only human-readable translations of an already identical Latin title
     * may be discarded. A live/remix/instrumental suffix always stays. */
    static String comparableTitle(String title){
        if(title==null)return "";
        Matcher m=TRANSLATED_TITLE.matcher(title);
        if(!m.matches()||!m.group(1).matches(".*[A-Za-z].*"))return clean(title);
        String suffix=clean(m.group(2));
        for(String version:DISTINCT_VERSIONS)if(suffix.contains(clean(version)))return clean(title);
        return clean(m.group(1));
    }
    /** Known aliases help ranking, but not admission: users may inspect and
     * select candidates with unknown transliterations or language scripts. */
    private static String artistIdentity(String name){
        String value=clean(name);
        if(value.contains("宇多田光")||value.contains("宇多田ヒカル")
                ||value.contains("utadahikaru")||value.contains("hikaruutada"))
            return "utada-hikaru";
        return value;
    }
    private static boolean artistMatches(String original,String candidate){
        String wanted=clean(original),offered=clean(candidate);
        if(wanted.isEmpty()||offered.isEmpty())return false;
        if(artistIdentity(original).equals(artistIdentity(candidate)))return true;
        if(artistIdentity(original).equals("utada-hikaru")
                &&artistIdentity(candidate).equals("utada-hikaru"))return true;
        return offered.equals(wanted)
            ||wanted.length()>=4&&offered.contains(wanted)
            ||offered.length()>=4&&wanted.contains(offered);
    }
    static int score(ContentLanguageCache.Item target,String title,String artist,String album,long seconds,long duration){
        String wantedTitle=comparableTitle(target.originalTitle),candidateTitle=comparableTitle(title);
        int titleSimilarity=ContentLanguageExternalLyricsDocument.textSimilarity(wantedTitle,candidateTitle);
        int artistSimilarity=artistMatches(target.originalArtist,artist)?100:
            ContentLanguageExternalLyricsDocument.textSimilarity(target.originalArtist,artist);
        int albumSimilarity=ContentLanguageExternalLyricsDocument.textSimilarity(target.originalAlbum,album);
        int points=Math.round(titleSimilarity*.68f+artistSimilarity*.25f+albumSimilarity*.07f);
        if(duration>0&&seconds>0){
            long delta=Math.abs(seconds-duration);
            if(delta<=3)points+=15;
            else if(delta<=10)points+=6;
            else if(delta<=25)points-=8;
            else points-=22;
        }
        // An alternate live/instrumental/remix version remains visible, but
        // ranks below the ordinary recording until lyric evidence agrees.
        String versions="live instrumental karaoke cover remix acoustic alternate edition 现场 伴奏 翻唱 混音";
        String requested=clean(target.originalTitle),offered=clean(title);
        for(String token:versions.split(" ")){
            if(offered.contains(clean(token))&&!requested.contains(clean(token))){points-=19;break;}
        }
        return Math.max(0,Math.min(120,points));
    }
    static List<Candidate> search(String provider,ContentLanguageCache.Item target,long seconds)throws Exception{
        return search(provider,target,seconds,page->{});
    }
    /** Publish a usable first page before waiting for the alternate query. */
    static List<Candidate> search(String provider,ContentLanguageCache.Item target,long seconds,
                                  java.util.function.Consumer<List<Candidate>> onPage)throws Exception{
        return search(provider,target,target,seconds,onPage);
    }
    static List<Candidate> search(String provider,ContentLanguageCache.Item target,ContentLanguageCache.Item queryTarget,
                                  long seconds,java.util.function.Consumer<List<Candidate>> onPage)throws Exception{
        if(queryTarget==null||queryTarget.originalTitle.isEmpty())return Collections.emptyList();
        // The second title-only query is essential for mixed Chinese/Japanese
        // artist names, transliterations, honorifics and featured credits.
        String[] queries={queryTarget.originalTitle+" "+queryTarget.originalArtist,queryTarget.originalTitle};
        Map<String,Candidate> combined=new LinkedHashMap<>();
        Exception failure=null;int completed=0;
        for(String query:queries){
            if(query.length()>155||query.isEmpty())continue;
            JSONArray results;
            try{results=searchPage(provider,query);completed++;}
            catch(Exception unavailable){
                failure=unavailable;continue;
            }
            if(results==null)continue;
            for(int i=0;i<Math.min(results.length(),MAX_RESULTS);i++){
            JSONObject entry=results.optJSONObject(i);if(entry==null)continue;
            String id,title,artist,album;long duration;
            if(NETEASE.equals(provider)){
                id=Long.toString(entry.optLong("id",0));
                title=entry.optString("name","");
                album=string(entry.optJSONObject("album"),"name");
                artist=names(entry.optJSONArray("artists"),"name");
                duration=entry.optLong("duration",0)/1000;
            }else{
                id=entry.optString("songmid",entry.optString("mid",""));
                title=entry.optString("songname",entry.optString("name",""));
                album=entry.optString("albumname","");
                if(album.isEmpty())album=string(entry.optJSONObject("album"),"name");
                artist=names(entry.optJSONArray("singer"),"name");
                duration=entry.optLong("interval",0);
            }
            if(!id.matches(NETEASE.equals(provider)?"[1-9][0-9]{0,17}":"[a-zA-Z0-9]{8,24}"))continue;
            if(title.isEmpty()||title.length()>230||artist.length()>230||album.length()>230)continue;
            int score=Math.max(score(target,title,artist,album,duration,seconds),
                score(queryTarget,title,artist,album,duration,seconds));
            // All plausible search-returned IDs remain in the manual list,
            // including zero-score alternate languages and versions.
            Candidate candidate=new Candidate(provider,id,title,artist,album,duration,score);
            if(QQ.equals(provider))candidate.songId=Math.max(0,entry.optLong("songid",entry.optLong("id",0)));
            combined.putIfAbsent(candidate.key(),candidate);
            }
            List<Candidate> page=new ArrayList<>(combined.values());
            page.sort((a,b)->Integer.compare(b.score,a.score));
            if(onPage!=null)onPage.accept(Collections.unmodifiableList(page));
            if(combined.size()>=MAX_CANDIDATES)break;
        }
        if(completed==0&&failure!=null)throw failure;
        List<Candidate> found=new ArrayList<>(combined.values());
        found.sort((a,b)->Integer.compare(b.score,a.score));return found;
    }
    private static JSONArray searchPage(String provider,String query)throws Exception{
        if(NETEASE.equals(provider)){
            JSONObject result=transport.request("https://music.163.com/api/search/get/web?type=1&limit=12&s="+url(query),null);
            if(result.optInt("code",-1)!=200)return null;
            JSONObject box=result.optJSONObject("result");return box==null?null:box.optJSONArray("songs");
        }
        if(QQ.equals(provider)){
            JSONObject result=transport.request("https://c.y.qq.com/soso/fcgi-bin/client_search_cp?format=json&p=1&n=12&w="+url(query),null);
            if(result.optInt("code",-1)!=0)return null;
            JSONObject data=result.optJSONObject("data"),song=data==null?null:data.optJSONObject("song");
            return song==null?null:song.optJSONArray("list");
        }
        throw new IllegalArgumentException("Unknown provider");
    }
    private static String string(JSONObject value,String key){return value==null?"":value.optString(key,"");}
    private static String names(JSONArray list,String key){
        if(list==null)return "";StringBuilder b=new StringBuilder();
        for(int i=0;i<Math.min(4,list.length());i++){
            JSONObject item=list.optJSONObject(i);if(item==null)continue;
            String name=item.optString(key,"");if(name.isEmpty())continue;
            if(b.length()>0)b.append(' ');b.append(name);
        }
        return b.toString();
    }
    static void fetch(Candidate candidate)throws Exception{
        synchronized(candidate){
        if(candidate.fetched)return;
        String original,translation,pronunciation;
        if(NETEASE.equals(candidate.provider)){
            JSONObject result=transport.request("https://music.163.com/api/song/lyric?os=pc&id="+candidate.id+"&lv=1&kv=1&tv=1&rv=1&yv=1",null);
            if(result.optInt("code",-1)!=200)throw new Failure("PROVIDER_REJECTED");
            if(result.optBoolean("nolyric",false))throw new Failure("SOURCE_NO_LYRICS");
            original=lyric(result,"lrc");
            translation=lyric(result,"tlyric");
            pronunciation=lyric(result,"romalrc");
            if(pronunciation.isEmpty())pronunciation=lyric(result,"yromalrc");
        }else if(QQ.equals(candidate.provider)){
            JSONObject param=new JSONObject().put("songMID",candidate.id).put("songID",candidate.songId).put("crypt",1)
                .put("qrc",1).put("roma",1).put("trans",1);
            JSONObject body=new JSONObject()
                .put("comm",new JSONObject().put("ct",11).put("cv",13020508))
                .put("req_1",new JSONObject().put("module","music.musichallSong.PlayLyricInfo")
                    .put("method","GetPlayLyricInfo").put("param",param));
            JSONObject response=transport.request("https://u.y.qq.com/cgi-bin/musicu.fcg",body).optJSONObject("req_1");
            if(response==null)throw new Failure("SOURCE_RESPONSE_INVALID");
            if(response.optInt("code",-1)!=0)throw new Failure("PROVIDER_REJECTED");
            JSONObject data=response.optJSONObject("data");
            if(data==null)throw new Failure("SOURCE_RESPONSE_INVALID");
            original=decodeQQ(data.optString("lyric",""));
            // One unsupported optional axis must not discard valid material on
            // the other axis. Each failure is surfaced for that source alone.
            translation="";pronunciation="";
            try{translation=decodeQQ(data.optString("trans",""));}
            catch(Exception invalid){candidate.translationFailure="SOURCE_DECODE_FAILED";}
            try{pronunciation=decodeQQ(data.optString("roma",""));}
            catch(Exception invalid){candidate.pronunciationFailure="SOURCE_DECODE_FAILED";}
        }else throw new IllegalArgumentException("Unknown lyric provider");
        original=ContentLanguageExternalLyricsDocument.bounded(original);
        translation=ContentLanguageExternalLyricsDocument.bounded(translation);
        pronunciation=ContentLanguageExternalLyricsDocument.bounded(pronunciation);
        // A speculative source must not be considered verified without actual timed original text.
        if(original.trim().isEmpty())throw new Failure("SOURCE_NO_LYRICS");
        if(ContentLanguageExternalLyricsDocument.lines(original).size()<2)
            throw new Failure("SOURCE_UNSYNCED");
        candidate.original=original;candidate.translation=translation;candidate.pronunciation=pronunciation;
        candidate.fetched=true;
        }
    }
    private static String lyric(JSONObject json,String key){
        JSONObject part=json.optJSONObject(key);return part==null?"":part.optString("lyric","");
    }
    static String decodeQQ(String value)throws Exception{
        if(value==null||value.isEmpty())return "";
        if(value.startsWith("<?xml")||value.startsWith("<Qrc")||value.startsWith("["))return value;
        try{
            if(value.matches("[0-9A-Fa-f]+"))return ContentLanguageExternalLyricsQrcCodec.decryptHex(value);
            String decoded=new String(java.util.Base64.getDecoder().decode(value.trim()),StandardCharsets.UTF_8);
            if(decoded.startsWith("<?xml")||decoded.startsWith("<Qrc")||decoded.startsWith("["))return decoded;
        }catch(Exception invalid){throw new Failure("SOURCE_DECODE_FAILED");}
        throw new Failure("SOURCE_DECODE_FAILED");
    }
    private static String url(String text)throws UnsupportedEncodingException{return URLEncoder.encode(text,"UTF-8");}
    private static JSONObject request(String address,JSONObject body)throws Exception{
        URL url=new URL(address);String host=url.getHost();
        if(!"https".equals(url.getProtocol())||!(host.equals("music.163.com")||host.equals("c.y.qq.com")||host.equals("u.y.qq.com")))
            throw new SecurityException("Unrecognized lyrics endpoint");
        long current=System.currentTimeMillis(),until=backoff.getOrDefault(host,0L);
        if(current<until)throw new Failure("PROVIDER_RATE_LIMIT");
        // A bounded per-host request cadence is shared by all current-song
        // lookups. Concurrent QQ and NetEase readers never share a throttle.
        long wait;
        synchronized(lastRequest){
            long available=lastRequest.getOrDefault(host,0L);
            wait=Math.max(0,available-current);
            lastRequest.put(host,Math.max(available,current)+400);
        }
        if(wait>0)Thread.sleep(Math.min(wait,1600));
        HttpURLConnection connection=(HttpURLConnection)url.openConnection();
        try{
            connection.setInstanceFollowRedirects(false);connection.setConnectTimeout(4000);connection.setReadTimeout(6500);
            connection.setRequestProperty("User-Agent",AGENT);connection.setRequestProperty("Accept","application/json");
            if(host.endsWith("qq.com"))connection.setRequestProperty("Referer","https://y.qq.com/");
            if(body!=null){
                connection.setRequestMethod("POST");connection.setDoOutput(true);connection.setRequestProperty("Content-Type","application/json; charset=UTF-8");
                byte[] data=body.toString().getBytes(StandardCharsets.UTF_8);
                if(data.length>6000)throw new IOException("Oversized lyric request");
                try(OutputStream out=connection.getOutputStream()){out.write(data);}
            }
            int code=connection.getResponseCode();
            if(code==429||code==503){
                long delay=600_000;String header=connection.getHeaderField("Retry-After");
                if(header!=null)try{delay=Math.max(10_000,Math.min(3_600_000,Long.parseLong(header)*1000));}catch(NumberFormatException ignored){}
                backoff.put(host,System.currentTimeMillis()+delay);
            }
            if(code==429||code==503)throw new Failure("PROVIDER_RATE_LIMIT");
            if(code==404)throw new Failure("SOURCE_NO_LYRICS");
            if(code==401||code==403)throw new Failure("PROVIDER_REJECTED");
            if(code!=200)throw new Failure("PROVIDER_UNAVAILABLE");
            long advertised=connection.getContentLengthLong();if(advertised>MAX_RESPONSE)throw new IOException("Oversized lyric response");
            try(InputStream in=connection.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] bytes=new byte[8192];int n;while((n=in.read(bytes))!=-1){
                    if(out.size()+n>MAX_RESPONSE)throw new IOException("Oversized lyric response");
                    out.write(bytes,0,n);
                }
                String json=new String(out.toByteArray(),StandardCharsets.UTF_8);
                // Some legacy QQ endpoints return JSON with a UTF-8 BOM.
                if(json.startsWith("\ufeff"))json=json.substring(1);
                return new JSONObject(json);
            }
        }finally{connection.disconnect();}
    }
}
