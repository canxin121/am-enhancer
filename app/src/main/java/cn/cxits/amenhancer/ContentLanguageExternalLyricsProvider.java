package cn.cxits.amenhancer;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/**
 * Anonymous, bounded, read-only community endpoints. These are not official
 * partner APIs, can be withdrawn without notice, and are never supplied with
 * Apple credentials or cookies. No audio, library history or IDs are sent.
 */
final class ContentLanguageExternalLyricsProvider {
    static final String NETEASE="netease", QQ="qq";
    static final int MAX_RESPONSE=768*1024,MAX_RESULTS=8;
    private static final String AGENT="AMEnhancer/0.1 (https://github.com/canxin121/am-enhancer; lyrics-only)";
    private static final Map<String,Long> backoff=new ConcurrentHashMap<>();
    private static final Map<String,Long> lastRequest=new ConcurrentHashMap<>();
    private ContentLanguageExternalLyricsProvider(){}
    interface Transport{JSONObject request(String url,JSONObject body)throws Exception;}
    static volatile Transport transport=ContentLanguageExternalLyricsProvider::request;

    static final class Candidate {
        final String provider,id,title,artist,album;
        final long durationSeconds;
        final int score;
        String original="",translation="",pronunciation="";
        boolean fetched;
        Candidate(String provider,String id,String title,String artist,String album,long seconds,int score){
            this.provider=provider;this.id=id;this.title=title;this.artist=artist;this.album=album;
            durationSeconds=seconds;this.score=score;
        }
        String key(){return provider+":"+id;}
        ContentLanguageExternalLyricsDocument.Material material(){
            return new ContentLanguageExternalLyricsDocument.Material(original,translation,pronunciation);
        }
        boolean available(boolean translation){return !ContentLanguageExternalLyricsDocument.lines(translation?this.translation:pronunciation).isEmpty();}
    }
    static String clean(String value){
        return ContentLanguageExternalLyricsDocument.normalized(value);
    }
    static int score(ContentLanguageCache.Item target,String title,String artist,String album,long seconds,long duration){
        String wantTitle=clean(target.originalTitle),wantArtist=clean(target.originalArtist);
        if(wantTitle.isEmpty()||wantArtist.isEmpty()||!wantTitle.equals(clean(title)))return 0;
        String candidateArtist=clean(artist);
        if(candidateArtist.isEmpty()||!(candidateArtist.equals(wantArtist)
                ||candidateArtist.contains(wantArtist)&&wantArtist.length()>=4
                ||wantArtist.contains(candidateArtist)&&candidateArtist.length()>=4))return 0;
        int points=90;
        if(clean(target.originalAlbum).equals(clean(album))&&!clean(album).isEmpty())points+=10;
        if(duration>0&&seconds>0){
            long delta=Math.abs(seconds-duration);
            if(delta<=2)points+=15;
            else if(delta<=5)points+=4;
            else if(delta>=9)return 0;
        }
        return points;
    }
    static List<Candidate> search(String provider,ContentLanguageCache.Item target,long seconds)throws Exception{
        String query=target.originalTitle+" "+target.originalArtist;
        if(query.length()>155||query.isEmpty())return Collections.emptyList();
        JSONArray results;
        if(NETEASE.equals(provider)){
            String url="https://music.163.com/api/search/get/web?type=1&limit=8&s="+url(query);
            JSONObject result=transport.request(url,null);
            if(result.optInt("code",-1)!=200)return Collections.emptyList();
            JSONObject box=result.optJSONObject("result");results=box==null?null:box.optJSONArray("songs");
        }else if(QQ.equals(provider)){
            String url="https://c.y.qq.com/soso/fcgi-bin/client_search_cp?format=json&p=1&n=8&w="+url(query);
            JSONObject result=transport.request(url,null);
            if(result.optInt("code",-1)!=0)return Collections.emptyList();
            JSONObject data=result.optJSONObject("data"),song=data==null?null:data.optJSONObject("song");
            results=song==null?null:song.optJSONArray("list");
        }else throw new IllegalArgumentException("Unknown provider");
        if(results==null)return Collections.emptyList();
        List<Candidate> found=new ArrayList<>();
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
            int score=score(target,title,artist,album,duration,seconds);
            if(score>=75)found.add(new Candidate(provider,id,title,artist,album,duration,score));
        }
        found.sort((a,b)->Integer.compare(b.score,a.score));return found;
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
        if(candidate.fetched)return;
        if(NETEASE.equals(candidate.provider)){
            JSONObject result=transport.request("https://music.163.com/api/song/lyric?os=pc&id="+candidate.id+"&lv=1&kv=1&tv=1&rv=1&yv=1",null);
            if(result.optInt("code",-1)!=200)throw new IOException("Lyrics source unavailable");
            candidate.original=lyric(result,"lrc");
            candidate.translation=lyric(result,"tlyric");
            candidate.pronunciation=lyric(result,"romalrc");
            if(candidate.pronunciation.isEmpty())candidate.pronunciation=lyric(result,"yromalrc");
        }else if(QQ.equals(candidate.provider)){
            JSONObject param=new JSONObject().put("songMID",candidate.id).put("songID",0).put("crypt",1)
                .put("qrc",1).put("roma",1).put("trans",1);
            JSONObject body=new JSONObject()
                .put("comm",new JSONObject().put("ct",11).put("cv",13020508))
                .put("req_1",new JSONObject().put("module","music.musichallSong.PlayLyricInfo")
                    .put("method","GetPlayLyricInfo").put("param",param));
            JSONObject response=transport.request("https://u.y.qq.com/cgi-bin/musicu.fcg",body).optJSONObject("req_1");
            if(response==null||response.optInt("code",-1)!=0)throw new IOException("QQ lyric source unavailable");
            JSONObject data=response.optJSONObject("data");
            if(data==null)throw new IOException("Missing QQ lyric response");
            candidate.original=decodeQQ(data.optString("lyric",""));
            candidate.translation=decodeQQ(data.optString("trans",""));
            candidate.pronunciation=decodeQQ(data.optString("roma",""));
        }else throw new IllegalArgumentException("Unknown lyric provider");
        candidate.original=ContentLanguageExternalLyricsDocument.bounded(candidate.original);
        candidate.translation=ContentLanguageExternalLyricsDocument.bounded(candidate.translation);
        candidate.pronunciation=ContentLanguageExternalLyricsDocument.bounded(candidate.pronunciation);
        // A speculative source must not be considered verified without actual timed original text.
        if(ContentLanguageExternalLyricsDocument.lines(candidate.original).size()<2)
            throw new IOException("No verifiable original lyric track");
        candidate.fetched=true;
    }
    private static String lyric(JSONObject json,String key){
        JSONObject part=json.optJSONObject(key);return part==null?"":part.optString("lyric","");
    }
    static String decodeQQ(String value)throws Exception{
        if(value==null||value.isEmpty())return "";
        if(value.startsWith("<?xml")||value.startsWith("<Qrc")||value.startsWith("["))return value;
        return ContentLanguageExternalLyricsQrcCodec.decryptHex(value);
    }
    private static String url(String text)throws UnsupportedEncodingException{return URLEncoder.encode(text,"UTF-8");}
    private static JSONObject request(String address,JSONObject body)throws Exception{
        URL url=new URL(address);String host=url.getHost();
        if(!"https".equals(url.getProtocol())||!(host.equals("music.163.com")||host.equals("c.y.qq.com")||host.equals("u.y.qq.com")))
            throw new SecurityException("Unrecognized lyrics endpoint");
        long current=System.currentTimeMillis(),until=backoff.getOrDefault(host,0L);
        if(current<until)throw new IOException("Lyrics provider cooling down");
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
            if(code!=200)throw new IOException("Lyric source status "+code);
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
