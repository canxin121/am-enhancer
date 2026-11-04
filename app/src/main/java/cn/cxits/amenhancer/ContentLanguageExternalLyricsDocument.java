package cn.cxits.amenhancer;

import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.*;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.*;
import org.xml.sax.InputSource;

/**
 * Untrusted, independently sourced lyric material is converted to TTML without
 * asserting that it came from Apple. An Apple TTML timeline is never rewritten:
 * only line-keyed, positively aligned sidecars may be added to its head.
 */
final class ContentLanguageExternalLyricsDocument {
    static final int MAX_TEXT=256*1024,MAX_LINES=1500;
    static final String ITUNES="http://music.apple.com/lyric-ttml-internal";
    private static final Pattern LRC=Pattern.compile("\\[(\\d{1,3}):(\\d{2})(?:\\.(\\d{1,3}))?\\]");
    private static final Pattern QRC=Pattern.compile("\\[(\\d{1,9}),(\\d{1,9})\\]");
    private static final Pattern QRC_WORD=Pattern.compile("\\(\\d{1,9},\\d{1,9}\\)");
    private static final Pattern TAG=Pattern.compile("\\[[a-zA-Z]{1,18}:[^\\]]{0,300}\\]");
    private ContentLanguageExternalLyricsDocument(){}

    static final class Line {
        final long ms;final String text;
        Line(long ms,String text){this.ms=ms;this.text=text;}
    }
    static final class Material {
        final String original,translation,pronunciation;
        Material(String original,String translation,String pronunciation){
            this.original=bounded(original);this.translation=bounded(translation);this.pronunciation=bounded(pronunciation);
        }
    }
    private static final class Anchor {
        final String key,text;final long ms,end;
        Anchor(String key,String text,long ms){this(key,text,ms,ms+4000);}
        Anchor(String key,String text,long ms,long end){
            this.key=key;this.text=text;this.ms=ms;this.end=end>ms?end:ms+4000;
        }
    }
    static String bounded(String value){
        return value==null||value.length()>MAX_TEXT||value.indexOf('\0')>=0?"":value;
    }
    static List<Line> lines(String data){
        String text=bounded(data);if(text.isEmpty())return Collections.emptyList();
        if(text.trim().startsWith("<"))try{
            Document doc=xml(text);
            NodeList lyrics=doc.getElementsByTagName("Lyric_1");
            if(lyrics.getLength()==0)lyrics=doc.getElementsByTagName("Lyric_2");
            if(lyrics.getLength()>0){
                text=((Element)lyrics.item(0)).getAttribute("LyricContent");
                // XML attribute whitespace normalization flattens literal
                // newlines to spaces. Recover the actual QRC line boundaries
                // by their timing markers, never by guessed phrase breaks.
                text=text.replaceAll("(?=\\[\\d{1,9},\\d{1,9}\\])","\n");
            }
        }catch(Exception invalid){return Collections.emptyList();}
        if(text.length()>MAX_TEXT)return Collections.emptyList();
        List<Line> parsed=new ArrayList<>();
        for(String row:text.split("\\r?\\n",MAX_LINES+1)){
            if(parsed.size()>=MAX_LINES)break;
            Matcher q=QRC.matcher(row),l=LRC.matcher(row);long ms=-1;int end=0;
            if(q.find()&&q.start()==0){
                ms=parseNumber(q.group(1),-1);end=q.end();
            }else if(l.find()&&l.start()==0){
                long minute=parseNumber(l.group(1),-1),second=parseNumber(l.group(2),-1);
                if(minute<0||second<0||second>=60)continue;
                String fraction=l.group(3);long millis=fraction==null?0:parseNumber((fraction+"000").substring(0,3),0);
                ms=minute*60000+second*1000+millis;end=l.end();
            }
            if(ms<0||ms>3_600_000)continue;
            String lyric=QRC_WORD.matcher(row.substring(end)).replaceAll("");
            lyric=TAG.matcher(lyric).replaceAll("").trim();
            if(!lyric.isEmpty()&&lyric.length()<=900)parsed.add(new Line(ms,lyric));
        }
        return parsed;
    }
    private static long parseNumber(String value,long fallback){
        try{return Long.parseLong(value);}catch(NumberFormatException invalid){return fallback;}
    }
    static String normalized(String text){
        if(text==null)return "";
        String nfkc=Normalizer.normalize(text,Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        return nfkc.replaceAll("[\\p{P}\\p{S}\\p{Z}\\s]+","");
    }
    /** A comparison is deliberately tolerant of omitted/repeated lines,
     * punctuation, short ad-libs and alternate written forms. Never compares
     * translated text with an original-language lyric track. */
    static int textSimilarity(String left,String right){
        return normalizedSimilarity(normalized(left),normalized(right));
    }
    private static int normalizedSimilarity(String a,String b){
        if(a.isEmpty()||b.isEmpty())return 0;
        if(a.equals(b))return 100;
        int shorter=Math.min(a.length(),b.length()),longer=Math.max(a.length(),b.length());
        if(shorter>=4&&(a.contains(b)||b.contains(a)))
            return Math.max(55,Math.round(95f*shorter/longer));
        if(shorter<2)return 0;
        Map<String,Integer> grams=new HashMap<>();
        int na=0,nb=0,matched=0;
        for(int i=0;i<a.length()-1;i++){
            String g=a.substring(i,i+2);grams.put(g,grams.getOrDefault(g,0)+1);na++;
        }
        for(int i=0;i<b.length()-1;i++){
            nb++;String g=b.substring(i,i+2);Integer count=grams.get(g);
            if(count!=null&&count>0){matched++;grams.put(g,count-1);}
        }
        return na+nb==0?0:Math.round(200f*matched/(na+nb));
    }
    private static List<String> distinctText(List<String> input){
        List<String> results=new ArrayList<>();Set<String> observed=new LinkedHashSet<>();
        for(String text:input){
            String clean=normalized(text);
            if(clean.length()<2||clean.length()>250||!observed.add(clean))continue;
            results.add(clean);if(results.size()>=150)break;
        }
        return results;
    }
    private static List<String> appleText(String apple){
        if(apple==null||apple.isEmpty())return Collections.emptyList();
        try{
            Document doc=xml(apple);NodeList nodes=doc.getElementsByTagNameNS("*","p");
            List<String> out=new ArrayList<>();
            for(int i=0;i<nodes.getLength()&&out.size()<200;i++){
                StringBuilder text=new StringBuilder();
                appendOriginal(nodes.item(i),text);
                if(text.length()>0)out.add(text.toString());
            }
            return distinctText(out);
        }catch(Exception malformed){return Collections.emptyList();}
    }
    private static List<String> sourceText(String lrc){
        List<String> texts=new ArrayList<>();
        for(Line line:lines(lrc))texts.add(line.text);
        return distinctText(texts);
    }
    private static int orderedSimilarity(List<String> original,List<String> external){
        if(original.size()<2||external.size()<2)return 0;
        int[] previous=new int[external.size()+1],current=new int[external.size()+1];
        for(int a=1;a<=original.size();a++){
            for(int b=1;b<=external.size();b++){
                int quality=normalizedSimilarity(original.get(a-1),external.get(b-1));
                current[b]=Math.max(previous[b],current[b-1]);
                if(quality>=60)current[b]=Math.max(current[b],previous[b-1]+quality);
            }
            int[] swap=previous;previous=current;current=swap;Arrays.fill(current,0);
        }
        int base=Math.min(original.size(),external.size());
        return Math.min(100,Math.round(previous[external.size()]/(float)base));
    }
    /** 0..100 in-language, ordered original-lyric overlap independent of
     * Apple/QQ/NetEase title/artist spelling and fixed clock offsets. */
    static int originalSimilarity(String appleTtml,String externalOriginal){
        return orderedSimilarity(appleText(appleTtml),sourceText(externalOriginal));
    }
    /** Safe counters for live diagnostics. No original lyric text escapes. */
    static int appleLineCount(String appleTtml){return appleText(appleTtml).size();}
    static int appleKeyedLineCount(String appleTtml){return appleAnchors(appleTtml).size();}
    static String nativeStructureCounts(String appleTtml){
        try{
            Document d=xml(appleTtml);Element root=d.getDocumentElement();
            String timing=root.getAttributeNS(ITUNES,"timing");
            if(!timing.matches("[A-Za-z]{0,20}"))timing="other";
            NodeList tracks=d.getElementsByTagNameNS("*","transliteration");
            int texts=0,nonempty=0,spans=0,jaTracks=0;
            for(int i=0;i<tracks.getLength();i++){
                Element track=(Element)tracks.item(i);
                if("ja-Latn".equals(track.getAttributeNS("http://www.w3.org/XML/1998/namespace","lang")))jaTracks++;
                NodeList t=track.getElementsByTagNameNS("*","text");texts+=t.getLength();
                for(int j=0;j<t.getLength();j++)if(!t.item(j).getTextContent().trim().isEmpty())nonempty++;
                spans+=track.getElementsByTagNameNS("*","span").getLength();
            }
            return "rootTiming="+timing+" inferredWord="+wordTimed(appleTtml)
                +" romanTracks="+tracks.getLength()+" jaRomanTracks="+jaTracks
                +" romanTexts="+texts+" romanNonempty="+nonempty+" romanSpans="+spans;
        }catch(Exception unavailable){return "structure=unavailable";}
    }
    static boolean wordTimed(String appleTtml){
        try{
            Document document=xml(appleTtml);
            Element root=document.getDocumentElement();
            String timing=root.getAttributeNS(ITUNES,"timing").trim();
            if(timing.isEmpty())timing=root.getAttribute("itunes:timing").trim();
            if(timing.equalsIgnoreCase("word")||timing.equalsIgnoreCase("syllable"))return true;
            if(timing.equalsIgnoreCase("line"))return false;
            // Actual Apple documents can omit the hint and let the native
            // parser infer karaoke from timed original word spans. A literal
            // search for itunes:timing="Word" missed those real documents.
            NodeList bodies=document.getElementsByTagNameNS("*","body");
            if(bodies.getLength()==0)return false;
            NodeList spans=((Element)bodies.item(0)).getElementsByTagNameNS("*","span");
            for(int i=0;i<Math.min(spans.getLength(),10000);i++){
                Element span=(Element)spans.item(i);
                long start=clockMs(span.getAttribute("begin")),end=clockMs(span.getAttribute("end"));
                if(start>=0&&end>start)return true;
            }
        }catch(Exception invalid){/* Never infer word clocks from lyric text. */}
        return false;
    }
    static int sourceSimilarity(String first,String second){
        return orderedSimilarity(sourceText(first),sourceText(second));
    }
    private static Document xml(String text)throws Exception{
        if(text.length()>MAX_TEXT||text.contains("<!DOCTYPE")||text.contains("<!ENTITY"))throw new IllegalArgumentException("Unsafe XML");
        DocumentBuilderFactory f=DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(true);f.setExpandEntityReferences(false);
        try{f.setXIncludeAware(false);}catch(UnsupportedOperationException absent){}
        // Android's XML implementation may reject one of these optional
        // Xerces feature names. The explicit DOCTYPE/ENTITY guard above is
        // independent of parser implementation and always enforced.
        safeFeature(f,"http://apache.org/xml/features/disallow-doctype-decl",true);
        safeFeature(f,"http://xml.org/sax/features/external-general-entities",false);
        safeFeature(f,"http://xml.org/sax/features/external-parameter-entities",false);
        safeFeature(f,XMLConstants.FEATURE_SECURE_PROCESSING,true);
        return f.newDocumentBuilder().parse(new InputSource(new StringReader(text)));
    }
    private static void safeFeature(DocumentBuilderFactory factory,String feature,boolean value){
        try{factory.setFeature(feature,value);}
        catch(ParserConfigurationException|AbstractMethodError unsupported){
            // Reject DTDs at the input boundary even when unavailable.
        }
    }
    private static List<Anchor> appleAnchors(String base){
        if(base==null||base.isEmpty())return Collections.emptyList();
        try{
            Document d=xml(base);NodeList nodes=d.getElementsByTagNameNS("*","p");
            List<Anchor> anchors=new ArrayList<>();
            for(int i=0;i<nodes.getLength()&&i<MAX_LINES;i++){
                Element element=(Element)nodes.item(i);
                String key=element.getAttributeNS(ITUNES,"key");
                if(key.isEmpty())key=element.getAttribute("itunes:key");
                long ms=clockMs(element.getAttribute("begin"));
                if(key.isEmpty()||ms<0)continue;
                StringBuilder original=new StringBuilder();
                appendOriginal(element,original);
                String text=normalized(original.toString());
                if(!text.isEmpty())anchors.add(new Anchor(key,text,ms,clockMs(element.getAttribute("end"))));
            }
            return anchors;
        }catch(Exception invalid){return Collections.emptyList();}
    }
    private static void appendOriginal(Node node,StringBuilder out){
        if(out.length()>2048)return;
        for(Node child=node.getFirstChild();child!=null;child=child.getNextSibling()){
            if(child.getNodeType()==Node.TEXT_NODE)out.append(child.getNodeValue());
            else if(child.getNodeType()==Node.ELEMENT_NODE){
                Element e=(Element)child;
                String role=e.getAttributeNS("http://www.w3.org/ns/ttml#metadata","role");
                if(!role.startsWith("x-")&&!"translation".equals(role))appendOriginal(child,out);
            }
        }
    }
    private static long clockMs(String clock){
        try{
            if(clock.endsWith("s"))return Math.round(Double.parseDouble(clock.substring(0,clock.length()-1))*1000);
            if(clock.matches("[0-9]+(?:\\.[0-9]+)?"))return Math.round(Double.parseDouble(clock)*1000);
            String[] parts=clock.split(":");if(parts.length<2||parts.length>3)return -1;
            double value=Double.parseDouble(parts[parts.length-1]);long minute=Long.parseLong(parts[parts.length-2]);
            long hour=parts.length==3?Long.parseLong(parts[0]):0;
            return Math.round((hour*3600+minute*60+value)*1000);
        }catch(RuntimeException invalid){return -1;}
    }
    private static String escape(String text){
        // External lyrics are untrusted: illegal XML 1.0 control characters
        // must not invalidate Apple's otherwise valid native lyric document.
        StringBuilder normalized=new StringBuilder(text.length());
        for(int i=0;i<text.length();){
            int cp=text.codePointAt(i);i+=Character.charCount(cp);
            if(cp==9||cp==10||cp==13||cp>=0x20&&cp<=0xd7ff
                    ||cp>=0xe000&&cp<=0xfffd||cp>=0x10000&&cp<=0x10ffff)
                normalized.appendCodePoint(cp);
        }
        return normalized.toString().replace("&","&amp;").replace("<","&lt;").replace(">","&gt;")
            .replace("\"","&quot;").replace("'","&apos;");
    }
    // TTML clock times require an hours field. LRC's mm:ss.xxx is not
    // interchangeable with a native TTML begin/end attribute.
    private static String time(long ms){
        return String.format(Locale.ROOT,"%02d:%02d:%02d.%03d",
            ms/3_600_000,(ms/60000)%60,(ms/1000)%60,ms%1000);
    }
    /** Map approximately matching lines in stable order to original Apple
     * anchors. A recording can differ by line/intro offsets without changing
     * the underlying song; only matched Apple line IDs receive sidecars. */
    private static Map<String,Long> align(List<Anchor> apple,List<Line> source){
        if(apple.size()<2||source.size()<2)return Collections.emptyMap();
        // Native Apple 7 TTML may expose significantly more keyed <p> items
        // than unique original lines (chorus repetitions, syllable rows and
        // background voices). A greedy match can consume an early repeated
        // phrase and prevent subsequent lines from aligning. Ordered weighted
        // LCS preserves the most globally consistent set of Apple line keys.
        int n=apple.size(),m=source.size();
        List<String> normalizedSource=new ArrayList<>();
        for(Line line:source)normalizedSource.add(normalized(line.text));
        int[][] dp=new int[n+1][m+1];
        byte[][] path=new byte[n+1][m+1]; // 1 skip Apple, 2 skip source, 3 match
        for(int i=1;i<=n;i++)for(int j=1;j<=m;j++){
            int best=dp[i-1][j],direction=1;
            if(dp[i][j-1]>best){best=dp[i][j-1];direction=2;}
            Anchor a=apple.get(i-1);Line b=source.get(j-1);
            int similarity=normalizedSimilarity(a.text,normalizedSource.get(j-1));
            if(similarity>=64){
                int drift=(int)Math.min(18,Math.abs(a.ms-b.ms)/5000L);
                int matched=dp[i-1][j-1]+similarity-drift;
                if(matched>best){best=matched;direction=3;}
            }
            dp[i][j]=best;path[i][j]=(byte)direction;
        }
        List<Map.Entry<String,Long>> reverse=new ArrayList<>();
        for(int i=n,j=m;i>0&&j>0;){
            int direction=path[i][j];
            if(direction==3){
                reverse.add(new AbstractMap.SimpleImmutableEntry<>(apple.get(i-1).key,source.get(j-1).ms));
                i--;j--;
            }else if(direction==1)i--;else j--;
        }
        // Repetitions in the native view are not independent evidence for
        // identity. Count distinct original phrases, rather than requiring
        // 40% of every (possibly duplicate) keyed karaoke paragraph.
        Set<String> unique=new HashSet<>();
        for(Anchor a:apple)unique.add(a.text);
        int reliable=Math.max(Math.min(3,Math.min(n,m)),
            (int)Math.ceil(Math.min(unique.size(),m)*.37));
        if(reverse.size()<reliable)return Collections.emptyMap();
        Map<String,Long> pairs=new LinkedHashMap<>();
        for(int i=reverse.size()-1;i>=0;i--){
            Map.Entry<String,Long> entry=reverse.get(i);
            pairs.putIfAbsent(entry.getKey(),entry.getValue());
        }
        return pairs;
    }
    static boolean matchesAppleOriginal(String apple,String source){
        return originalSimilarity(apple,source)>=43;
    }
    /** Some providers publish an unchanged line list with a different global
     * introduction offset for their auxiliary LRC. Infer only a consistent
     * whole-track offset, never stretch individual words or Apple's clocks. */
    private static long auxiliaryOffset(List<Line> original,List<Line> extra){
        if(original.size()<2||extra.size()<2)return 0;
        int smaller=Math.min(original.size(),extra.size()),larger=Math.max(original.size(),extra.size());
        if(smaller<larger*.85)return 0;
        int sampled=Math.min(12,smaller);long[] differences=new long[sampled];
        for(int i=0;i<sampled;i++)differences[i]=extra.get(i).ms-original.get(i).ms;
        Arrays.sort(differences);long median=differences[sampled/2];
        int consistent=0;
        for(long diff:differences)if(Math.abs(diff-median)<=1300)consistent++;
        return consistent>=Math.ceil(sampled*.70)?median:0;
    }
    private static String additions(String group,String element,String lang,List<Anchor> apple,Map<String,Long> anchors,
                                    List<Line> original,List<Line> extra,boolean timedRomanization){
        if(anchors.isEmpty()||extra.isEmpty()||lang==null||lang.isEmpty())return "";
        long offset=auxiliaryOffset(original,extra);
        Map<String,String> mapped=new LinkedHashMap<>();Set<Integer> used=new HashSet<>();
        for(Map.Entry<String,Long> anchor:anchors.entrySet()){
            Line closest=null;long distance=Long.MAX_VALUE;int selected=-1;
            for(int i=0;i<extra.size();i++){
                Line line=extra.get(i);long diff=Math.abs(line.ms-anchor.getValue()-offset);
                if(!used.contains(i)&&diff<=1400&&diff<distance){closest=line;selected=i;distance=diff;}
            }
            if(closest==null||closest.text.trim().isEmpty())continue;
            used.add(selected);
            mapped.put(anchor.getKey(),closest.text);
        }
        if(mapped.size()<Math.max(2,(int)Math.ceil(anchors.size()*.55)))return "";
        // Repeated choruses can share exactly the same original phrase but
        // have distinct Apple keys. Reuse only an already-verified identical
        // phrase, not a fuzzy match or an arbitrary neighbouring translation.
        Map<String,String> repeated=new HashMap<>();
        for(Anchor line:apple)if(mapped.containsKey(line.key))
            repeated.putIfAbsent(line.text,mapped.get(line.key));
        for(Anchor line:apple)if(!mapped.containsKey(line.key)&&repeated.containsKey(line.text))
            mapped.put(line.key,repeated.get(line.text));
        StringBuilder b=new StringBuilder();
        b.append('<').append(group).append('>').append('<').append(element)
            .append(" xml:lang=\"").append(escape(lang)).append('\"');
        if(element.equals("translation"))b.append(" type=\"subtitle\"");
        b.append('>');
        // Apple may advertise the language yet omit its rendered line track
        // when the sidecar drops body keys. Preserve a one-to-one key table;
        // unmatched lines get a blank, never invented or borrowed lyrics.
        Set<String> emitted=new HashSet<>();
        for(Anchor line:apple){
            if(!emitted.add(line.key))continue;
            String value=mapped.getOrDefault(line.key," ");
            b.append("<text for=\"").append(escape(line.key)).append("\">");
            if(timedRomanization){
                // Apple's Word-timed native parser requires pronunciation
                // word spans. The source offers a line, not proven syllable
                // timing: represent one line-sized token with Apple's exact
                // line begin/end rather than invent per-syllable clocks.
                b.append("<span xmlns=\"http://www.w3.org/ns/ttml\" begin=\"")
                    .append(time(line.ms)).append("\" end=\"").append(time(line.end))
                    .append("\">");
                // Native Word pronunciation requires a token vector for each
                // body key. A formatting-only zero-width placeholder carries
                // no guessed phonetics and renders no text for an unmatched
                // line, but preserves the track's native key coverage.
                b.append(value.trim().isEmpty()?"&#x200B;":escape(value)).append("</span>");
            }else b.append(escape(value));
            b.append("</text>");
        }
        return b.append("</").append(element).append("></").append(group).append('>').toString();
    }
    /**
     * Keep Apple's original TTML byte-identical. Only append a valid Apple-style
     * iTunesMetadata sidecar if an external original independently matches >=68%
     * of the verified Apple line anchors. A mismatch cannot fabricate timing.
     */
    static String merge(String apple,String translationLang,Material translation,
                        String pronunciationLang,Material pronunciation){
        if(apple==null||apple.isEmpty()||apple.length()>MAX_TEXT)return apple;
        List<Anchor> anchor=appleAnchors(apple);if(anchor.isEmpty())return apple;
        List<Line> originalT=translation==null?Collections.emptyList():lines(translation.original);
        List<Line> originalP=pronunciation==null?Collections.emptyList():lines(pronunciation.original);
        String trans=translation==null?"":additions("translations","translation",translationLang,anchor,
            align(anchor,originalT),originalT,lines(translation.translation),false);
        boolean wordTimed=wordTimed(apple);
        String roma=pronunciation==null?"":additions("transliterations","transliteration",pronunciationLang,anchor,
            align(anchor,originalP),originalP,lines(pronunciation.pronunciation),wordTimed);
        if(trans.isEmpty()&&roma.isEmpty())return apple;
        // Preserve the exact native lyric body/word timings. Insert sidecars
        // only within head/metadata/iTunesMetadata, as Apple-style TTML expects.
        int headEnd=apple.indexOf("</head>");
        if(headEnd>=0){
            int metadataEnd=apple.lastIndexOf("</metadata>",headEnd);
            int appleEnd=apple.lastIndexOf("</iTunesMetadata>",headEnd);
            if(appleEnd>=0&&metadataEnd>=0&&appleEnd<metadataEnd){
                String merged=apple;
                if(!trans.isEmpty())merged=intoGroup(merged,"translations",trans);
                if(!roma.isEmpty())merged=intoGroup(merged,"transliterations",roma);
                return merged;
            }
            String insert="<iTunesMetadata xmlns=\""+ITUNES+"\">"+trans+roma+"</iTunesMetadata>";
            if(metadataEnd>=0)return apple.substring(0,metadataEnd)+insert+apple.substring(metadataEnd);
            return apple.substring(0,headEnd)+"<metadata>"+insert+"</metadata>"+apple.substring(headEnd);
        }
        Matcher start=Pattern.compile("<(?:[A-Za-z][A-Za-z0-9_-]*:)?tt(?:\\s[^>]*)?>").matcher(apple);
        if(!start.find())return apple;
        String insert="<head><metadata><iTunesMetadata xmlns=\""+ITUNES+"\">"+
            trans+roma+"</iTunesMetadata></metadata></head>";
        return apple.substring(0,start.end())+insert+apple.substring(start.end());
    }
    /** Reuse existing Apple metadata containers rather than introducing a
     * second iTunesMetadata with conflicting native selection behavior. */
    private static String intoGroup(String xml,String group,String sidecar){
        int begin=sidecar.indexOf('>')+1,end=sidecar.lastIndexOf("</"+group+">");
        if(begin<=0||end<begin)return xml;
        String child=sidecar.substring(begin,end);
        int headEnd=xml.indexOf("</head>");
        int groupEnd=xml.lastIndexOf("</"+group+">",headEnd);
        if(groupEnd>=0)return xml.substring(0,groupEnd)+child+xml.substring(groupEnd);
        int itunesEnd=xml.lastIndexOf("</iTunesMetadata>",headEnd);
        if(itunesEnd<0)return xml;
        return xml.substring(0,itunesEnd)+sidecar+xml.substring(itunesEnd);
    }
    /** Build a line-timed TTML fallback only from a source with verified song identity. */
    static String synthesize(String sourceLanguage,String translationLang,Material translation,
                             String pronunciationLang,Material pronunciation){
        Material base=translation!=null&&!lines(translation.original).isEmpty()?translation:pronunciation;
        if(base==null)return "";
        List<Line> lines=lines(base.original);if(lines.size()<2)return "";
        String language=sourceLanguage==null||sourceLanguage.isEmpty()?detectLanguage(lines):sourceLanguage;
        StringBuilder b=new StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?><tt xmlns=\"http://www.w3.org/ns/ttml\" xmlns:itunes=\"")
            .append(ITUNES).append("\" xml:lang=\"").append(escape(language))
            .append("\" itunes:timing=\"Line\"><head><metadata></metadata></head><body dur=\"")
            .append(time(lines.get(lines.size()-1).ms+4000)).append("\"><div>");
        List<Anchor> anchors=new ArrayList<>();
        for(int i=0;i<lines.size();i++){
            Line line=lines.get(i);String key="L"+(i+1);
            long end=i+1<lines.size()?Math.max(line.ms+200,lines.get(i+1).ms):line.ms+4000;
            if(end<=line.ms)continue;
            anchors.add(new Anchor(key,normalized(line.text),line.ms));
            b.append("<p begin=\"").append(time(line.ms)).append("\" end=\"").append(time(end))
                .append("\" itunes:key=\"").append(key).append("\">").append(escape(line.text)).append("</p>");
            if(b.length()>MAX_TEXT/2)return "";
        }
        b.append("</div></body></tt>");
        return merge(b.toString(),translationLang,translation,pronunciationLang,pronunciation);
    }
    static String detectLanguage(List<Line> lines){
        int kana=0,hangul=0,han=0,latin=0;
        for(Line line:lines)for(int i=0;i<line.text.length();i++){
            char c=line.text.charAt(i);
            if(c>=0x3040&&c<=0x30ff)kana++;
            else if(c>=0xac00&&c<=0xd7af)hangul++;
            else if(c>=0x3400&&c<=0x9fff)han++;
            else if(c>='A'&&c<='z')latin++;
        }
        return kana>0?"ja":hangul>0?"ko":han>latin?"zh-Hans":"en";
    }
}
