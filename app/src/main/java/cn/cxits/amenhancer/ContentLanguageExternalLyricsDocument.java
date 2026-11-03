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
        final String key,text;final long ms;
        Anchor(String key,String text,long ms){this.key=key;this.text=text;this.ms=ms;}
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
                if(!text.isEmpty())anchors.add(new Anchor(key,text,ms));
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
    /** Reject alternate releases whose line times or original words fail to match Apple. */
    private static Map<String,Long> align(List<Anchor> apple,List<Line> source){
        if(apple.size()<2||source.size()<2)return Collections.emptyMap();
        Map<String,Long> pairs=new LinkedHashMap<>();Set<Integer> taken=new HashSet<>();
        for(Anchor a:apple){
            int best=-1;long delta=Long.MAX_VALUE;
            for(int i=0;i<source.size();i++){
                Line candidate=source.get(i);long diff=Math.abs(candidate.ms-a.ms);
                if(taken.contains(i)||diff>2300||!a.text.equals(normalized(candidate.text)))continue;
                if(diff<delta){delta=diff;best=i;}
            }
            if(best>=0){taken.add(best);pairs.put(a.key,source.get(best).ms);}
        }
        if(pairs.size()<2||pairs.size()<Math.ceil(apple.size()*.68)
            ||pairs.size()<Math.ceil(source.size()*.55))return Collections.emptyMap();
        return pairs;
    }
    static boolean matchesAppleOriginal(String apple,String source){
        return !align(appleAnchors(apple),lines(source)).isEmpty();
    }
    private static String additions(String group,String element,String lang,Map<String,Long> anchors,List<Line> extra){
        if(anchors.isEmpty()||extra.isEmpty()||lang==null||lang.isEmpty())return "";
        StringBuilder b=new StringBuilder();int accepted=0;Set<Integer> used=new HashSet<>();
        for(Map.Entry<String,Long> anchor:anchors.entrySet()){
            Line closest=null;long distance=Long.MAX_VALUE;int selected=-1;
            for(int i=0;i<extra.size();i++){
                Line line=extra.get(i);long diff=Math.abs(line.ms-anchor.getValue());
                if(!used.contains(i)&&diff<=1400&&diff<distance){closest=line;selected=i;distance=diff;}
            }
            if(closest==null||closest.text.trim().isEmpty())continue;
            used.add(selected);
            if(accepted++==0)b.append('<').append(group).append('>').append('<').append(element)
                .append(" xml:lang=\"").append(escape(lang)).append('\"');
            // The Apple TTML translation type is a subtitle, not a replacement lyric.
            if(element.equals("translation")&&accepted==1)b.append(" type=\"subtitle\"");
            if(accepted==1)b.append('>');
            b.append("<text for=\"").append(escape(anchor.getKey())).append("\">")
                .append(escape(closest.text)).append("</text>");
        }
        if(accepted<Math.max(2,(int)Math.ceil(anchors.size()*.55)))return "";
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
        String trans=translation==null?"":additions("translations","translation",translationLang,
            align(anchor,lines(translation.original)),lines(translation.translation));
        String roma=pronunciation==null?"":additions("transliterations","transliteration",pronunciationLang,
            align(anchor,lines(pronunciation.original)),lines(pronunciation.pronunciation));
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
