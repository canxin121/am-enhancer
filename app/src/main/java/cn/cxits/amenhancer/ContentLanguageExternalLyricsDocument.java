package cn.cxits.amenhancer;

import java.io.StringReader;
import java.io.StringWriter;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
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
    /** Receipt for this merge only, never evidence of native parser acceptance. */
    static final class MergeResult {
        final String ttml;final int translationRows,pronunciationRows;
        MergeResult(String ttml,int translationRows,int pronunciationRows){
            this.ttml=ttml;this.translationRows=translationRows;this.pronunciationRows=pronunciationRows;
        }
    }
    private static final class Anchor {
        final String key,text;final long ms,end;final Element paragraph;
        Anchor(String key,String text,long ms){this(key,text,ms,-1,null);}
        Anchor(String key,String text,long ms,long end){
            this(key,text,ms,end,null);
        }
        Anchor(String key,String text,long ms,long end,Element paragraph){
            this.key=key;this.text=text;this.ms=ms;this.end=end;this.paragraph=paragraph;
        }
    }
    /** Native word boundaries are evidence, not positions into an external LRC line. */
    private static final class NativeWord {
        final String text,beginClock,endClock;final long begin,end;
        NativeWord(String text,long begin,long end,String beginClock,String endClock){
            this.text=text;this.begin=begin;this.end=end;this.beginClock=beginClock;this.endClock=endClock;
        }
    }
    /** A source sentence may cover several Apple paragraphs. Only a complete
     * native scope can receive its pronunciation; a group's first key is never
     * a surrogate for the entire group. */
    private static final class PronunciationGroup {
        final List<Anchor> paragraphs;final String original;
        final List<NativeWord> words=new ArrayList<>();
        final List<Integer> wordEnds=new ArrayList<>();
        final boolean completeWords;
        PronunciationGroup(List<Anchor> paragraphs){
            this.paragraphs=paragraphs;
            StringBuilder text=new StringBuilder();
            boolean complete=!paragraphs.isEmpty();
            for(Anchor paragraph:paragraphs){
                text.append(paragraph.text);
                List<NativeWord> local=new ArrayList<>();
                if(paragraph.paragraph==null||!collectNativeWords(paragraph.paragraph,local)||local.isEmpty())
                    complete=false;
                StringBuilder covered=new StringBuilder();
                for(NativeWord word:local){
                    covered.append(word.text);
                    if(word.begin<paragraph.ms||paragraph.end>paragraph.ms&&word.end>paragraph.end)
                        complete=false;
                }
                if(!paragraph.text.equals(covered.toString()))complete=false;
                words.addAll(local);
                wordEnds.add(words.size());
            }
            original=text.toString();
            completeWords=complete&&!words.isEmpty();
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
                if(!text.isEmpty())anchors.add(new Anchor(key,text,ms,clockMs(element.getAttribute("end")),element));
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
    private static boolean nonOriginalRole(Element element){
        String role=element.getAttributeNS("http://www.w3.org/ns/ttml#metadata","role");
        if(role.isEmpty())role=element.getAttribute("ttm:role");
        return role.startsWith("x-")||"translation".equals(role);
    }
    private static boolean backgroundScope(Anchor anchor){
        if(anchor.paragraph==null)return true;
        // A role may be on the paragraph, a containing voice group, or a child
        // span. Mixed lead/background word vectors need their own proved map.
        for(Node node=anchor.paragraph;node instanceof Element;node=node.getParentNode())
            if(nonOriginalRole((Element)node))return true;
        NodeList children=anchor.paragraph.getElementsByTagNameNS("*","*");
        for(int i=0;i<children.getLength();i++)if(nonOriginalRole((Element)children.item(i)))return true;
        return false;
    }
    private static boolean hasTimedChildren(Element element){
        NodeList spans=element.getElementsByTagNameNS("*","span");
        for(int i=0;i<spans.getLength();i++){
            Element span=(Element)spans.item(i);
            if(clockMs(span.getAttribute("begin"))>=0
                    &&clockMs(span.getAttribute("end"))>clockMs(span.getAttribute("begin")))return true;
        }
        return false;
    }
    private static boolean collectNativeWords(Element element,List<NativeWord> words){
        boolean complete=true;
        for(Node child=element.getFirstChild();child!=null;child=child.getNextSibling()){
            if(child.getNodeType()==Node.TEXT_NODE){
                if(!normalized(child.getNodeValue()).isEmpty())complete=false;
            }else if(child instanceof Element){
                Element span=(Element)child;
                if(nonOriginalRole(span)){complete=false;continue;}
                long begin=clockMs(span.getAttribute("begin")),end=clockMs(span.getAttribute("end"));
                if("span".equals(span.getLocalName())&&begin>=0&&end>begin&&!hasTimedChildren(span)){
                    StringBuilder text=new StringBuilder();appendOriginal(span,text);
                    String word=normalized(text.toString());
                    if(!word.isEmpty())words.add(new NativeWord(word,begin,end,
                        span.getAttribute("begin"),span.getAttribute("end")));
                }else complete=collectNativeWords(span,words)&&complete;
            }
        }
        return complete;
    }
    private static List<PronunciationGroup> pronunciationGroups(List<Anchor> apple,List<Line> source){
        Set<String> sentences=new HashSet<>();
        for(Line line:source)sentences.add(normalized(line.text));
        Map<String,Integer> keys=new HashMap<>();
        for(Anchor anchor:apple)keys.put(anchor.key,keys.getOrDefault(anchor.key,0)+1);
        List<PronunciationGroup> groups=new ArrayList<>();
        for(int i=0;i<apple.size();i++){
            Anchor first=apple.get(i);
            if(backgroundScope(first)||keys.get(first.key)!=1)continue;
            if(sentences.contains(first.text)){
                groups.add(new PronunciationGroup(Collections.singletonList(first)));continue;
            }
            // Recognize a full source sentence split over native p keys, but
            // retain the entire scope. No individual key can represent it.
            List<Anchor> parts=new ArrayList<>();parts.add(first);
            StringBuilder text=new StringBuilder(first.text);
            Anchor previous=first;
            for(int j=i+1;j<Math.min(apple.size(),i+8);j++){
                Anchor next=apple.get(j);
                if(backgroundScope(next)||keys.get(next.key)!=1
                        ||next.paragraph.getParentNode()!=first.paragraph.getParentNode()
                        ||previous.end<previous.ms||next.ms<previous.end
                        ||next.ms-previous.end>1200||next.ms-first.ms>30000)break;
                parts.add(next);text.append(next.text);
                if(sentences.contains(text.toString())){
                    groups.add(new PronunciationGroup(new ArrayList<>(parts)));break;
                }
                if(text.length()>900)break;
                previous=next;
            }
        }
        // A provider may list both a whole sentence and one of its fragments,
        // or two sentences whose candidate native groups overlap. Neither is a
        // unique scope: never emit duplicate for= keys or let the first group
        // win a conflicting reading. Unrelated complete groups remain usable.
        Map<String,Integer> ownership=new HashMap<>();
        for(PronunciationGroup group:groups)for(Anchor paragraph:group.paragraphs)
            ownership.put(paragraph.key,ownership.getOrDefault(paragraph.key,0)+1);
        List<PronunciationGroup> disjoint=new ArrayList<>();
        for(PronunciationGroup group:groups){
            boolean unique=true;
            for(Anchor paragraph:group.paragraphs)
                if(ownership.get(paragraph.key)!=1){unique=false;break;}
            if(unique)disjoint.add(group);
        }
        return disjoint;
    }
    /** Establish a recording offset using complete, unique original sentences.
     * Repeated chorus text alone cannot choose which occurrence is intended. */
    private static Long pronunciationRecordingOffset(List<PronunciationGroup> groups,List<Line> source){
        Map<String,Integer> appleCounts=new HashMap<>(),sourceCounts=new HashMap<>();
        Map<String,Long> sourceTime=new HashMap<>();
        for(PronunciationGroup group:groups)appleCounts.put(group.original,appleCounts.getOrDefault(group.original,0)+1);
        for(Line line:source){
            String text=normalized(line.text);sourceCounts.put(text,sourceCounts.getOrDefault(text,0)+1);
            sourceTime.put(text,line.ms);
        }
        List<Long> differences=new ArrayList<>();
        for(PronunciationGroup group:groups)
            if(appleCounts.get(group.original)==1&&sourceCounts.getOrDefault(group.original,0)==1)
                differences.add(group.paragraphs.get(0).ms-sourceTime.get(group.original));
        if(differences.size()<2)return null;
        Collections.sort(differences);long median=differences.get(differences.size()/2);
        int consistent=0;
        for(long difference:differences)if(Math.abs(difference-median)<=1500)consistent++;
        return consistent>=Math.max(2,(int)Math.ceil(differences.size()*.80))?median:null;
    }
    private static int nearestAuxiliary(List<Line> candidates,long at,long offset){
        int selected=-1;long best=Long.MAX_VALUE,next=Long.MAX_VALUE;
        for(int i=0;i<candidates.size();i++){
            long difference=Math.abs(candidates.get(i).ms-at-offset);
            if(difference<best){next=best;best=difference;selected=i;}
            else if(difference<next)next=difference;
        }
        // Unlike translated sentences, a wrong neighbouring phonetic line can
        // corrupt reading order. A tie or near-tie is not an alignment proof.
        return best<=450&&next-best>200?selected:-1;
    }
    private static Map<Integer,Integer> pronunciationAuxiliaryRows(List<Line> original,List<Line> extra){
        if(original.size()<2||extra.size()<2)return Collections.emptyMap();
        long offset=0;
        if(original.size()==extra.size()){
            List<Long> differences=new ArrayList<>();
            for(int i=0;i<original.size();i++)differences.add(extra.get(i).ms-original.get(i).ms);
            Collections.sort(differences);long median=differences.get(differences.size()/2);
            int consistent=0;
            for(long difference:differences)if(Math.abs(difference-median)<=200)consistent++;
            if(consistent>=Math.ceil(differences.size()*.90))offset=median;
        }
        if(Math.abs(offset)>450){
            int unchangedPairs=0;
            for(int i=0;i<original.size();i++){
                int selected=nearestAuxiliary(extra,original.get(i).ms,0);
                if(selected>=0&&nearestAuxiliary(original,extra.get(selected).ms,0)==i)unchangedPairs++;
            }
            // An apparent ordinal offset can instead be a missing first line
            // plus an added last line. If both clocks have substantial support,
            // timestamps alone cannot decide which pronunciation belongs here.
            if(unchangedPairs>=Math.max(2,(int)Math.ceil(Math.min(original.size(),extra.size())*.50)))
                return Collections.emptyMap();
        }
        Map<Integer,Integer> matches=new LinkedHashMap<>();
        int previous=-1;
        for(int i=0;i<original.size();i++){
            int selected=nearestAuxiliary(extra,original.get(i).ms,offset);
            if(selected<0||selected<=previous||extra.get(selected).text.trim().isEmpty())continue;
            if(nearestAuxiliary(original,extra.get(selected).ms,-offset)!=i)continue;
            matches.put(i,selected);previous=selected;
        }
        return matches.size()>=2?matches:Collections.emptyMap();
    }
    /** Pronunciation has a stricter scope contract than subtitle translation.
     * Line LRC is not a word vector. Apple's Word renderer looks up each
     * pronunciation by the original word's begin clock. A line-sized span
     * beginning at the first word therefore annotates only that word; its end
     * clock cannot expand the scope to the remaining original sentence. */
    static String pronunciationDiagnostics(String apple,Material material){
        List<Line> original=lines(material.original),reading=lines(material.pronunciation);
        List<PronunciationGroup> groups=pronunciationGroups(appleAnchors(apple),original);
        int complete=0,words=0;
        for(PronunciationGroup group:groups){if(group.completeWords)complete++;words+=group.words.size();}
        return "sourceRows="+original.size()+" pronunciationRows="+reading.size()
            +" wordGroups="+complete+" sentenceGroups="+groups.size()+" nativeWords="+words
            +" sourceWordRows="+ContentLanguageExternalLyricsWords.parse(material.original).size()
            +" readingWordRows="+ContentLanguageExternalLyricsWords.parse(material.pronunciation).size()
            +" recordingOffsetKnown="+(pronunciationRecordingOffset(groups,original)!=null)
            +" auxiliaryRows="+pronunciationAuxiliaryRows(original,reading).size();
    }
    private static String pronunciationAdditions(String lang,List<Anchor> apple,List<Line> original,
                                                List<Line> extra,Material material,boolean wordTimed){
        if(lang==null||lang.isEmpty()||original.size()<2||extra.size()<2)return "";
        List<PronunciationGroup> groups=pronunciationGroups(apple,original);
        Long recordingOffset=pronunciationRecordingOffset(groups,original);
        if(recordingOffset==null)return "";
        Map<Integer,Integer> auxiliary=pronunciationAuxiliaryRows(original,extra);
        if(auxiliary.isEmpty())return "";
        List<ContentLanguageExternalLyricsWords.Line> timedOriginal=wordTimed?
            ContentLanguageExternalLyricsWords.parse(material.original):Collections.emptyList();
        List<ContentLanguageExternalLyricsWords.Line> timedExtra=wordTimed?
            ContentLanguageExternalLyricsWords.parse(material.pronunciation):Collections.emptyList();
        List<String> originalText=new ArrayList<>();
        for(Line line:original)originalText.add(normalized(line.text));
        StringBuilder texts=new StringBuilder();Set<Integer> used=new HashSet<>();
        Set<String> emitted=new HashSet<>();
        int previous=-1;
        for(PronunciationGroup group:groups){
            // Multiple paragraph keys can share one proved source sentence,
            // but only a complete word mapping can distribute its reading.
            if(group.paragraphs.size()!=1&&!wordTimed)continue;
            Anchor paragraph=group.paragraphs.get(0);
            if(wordTimed&&!group.completeWords)continue;
            int selected=-1;long best=Long.MAX_VALUE,next=Long.MAX_VALUE;
            for(int i=0;i<original.size();i++){
                if(!group.original.equals(originalText.get(i)))continue;
                long difference=Math.abs(paragraph.ms-original.get(i).ms-recordingOffset);
                if(difference<best){next=best;best=difference;selected=i;}
                else if(difference<next)next=difference;
            }
            if(selected<0||best>1500||next-best<=200||selected<=previous
                    ||used.contains(selected)||!auxiliary.containsKey(selected))continue;
            Line extraLine=extra.get(auxiliary.get(selected));String value=extraLine.text;
            if(value.replaceAll("[\\s\\p{Z}\\p{Cf}]","").isEmpty())continue;
            List<ContentLanguageExternalLyricsWords.Word> readings=Collections.emptyList();
            if(wordTimed){
                readings=nativeReadings(group,original.get(selected),extraLine,timedOriginal,timedExtra);
                if(readings.size()!=group.words.size())continue;
            }
            used.add(selected);previous=selected;
            int firstWord=0;
            for(int scope=0;scope<group.paragraphs.size();scope++){
                Anchor owned=group.paragraphs.get(scope);
                int lastWord=group.wordEnds.get(scope);
                boolean visible=!wordTimed;
                if(wordTimed)for(int i=firstWord;i<lastWord;i++)if(!readings.get(i).text.isEmpty())visible=true;
                if(!visible){firstWord=lastWord;continue;}
                emitted.add(owned.key);
                texts.append("<text for=\"").append(escape(owned.key)).append("\">");
                if(wordTimed){
                    for(int i=firstWord;i<lastWord;i++){
                        if(readings.get(i).text.isEmpty())continue;
                        NativeWord word=group.words.get(i);
                        texts.append("<span xmlns=\"http://www.w3.org/ns/ttml\" begin=\"")
                            .append(escape(word.beginClock)).append("\" end=\"").append(escape(word.endClock)).append("\">")
                            .append(escape(readings.get(i).text)).append("</span>");
                    }
                    firstWord=lastWord;
                }else texts.append(escape(value));
                texts.append("</text>");
            }
        }
        if(texts.length()==0)return "";
        if(!completePronunciationKeys(texts,apple,emitted,wordTimed))return "";
        return "<transliterations><transliteration xml:lang=\""+escape(lang)+"\">"+texts
            +"</transliteration></transliterations>";
    }
    /** Real Apple 7 parser experiment: a word track missing any body key is
     * rejected as a whole. An EMPTY timed span creates the required key entry
     * without a phonetic token. No zero-width characters, invented readings,
     * guessed clocks or body changes are used. These rows never count as coverage. */
    private static boolean completePronunciationKeys(StringBuilder out,List<Anchor> anchors,
                                                     Set<String> emitted,boolean wordTimed){
        if(anchors.isEmpty()||anchors.get(0).paragraph==null)return false;
        Document document=anchors.get(0).paragraph.getOwnerDocument();
        NodeList bodies=document.getElementsByTagNameNS("*","body");
        if(bodies.getLength()!=1)return false;
        NodeList paragraphs=((Element)bodies.item(0)).getElementsByTagNameNS("*","p");
        if(paragraphs.getLength()>MAX_LINES)return false;
        for(int i=0;i<paragraphs.getLength();i++){
            Element p=(Element)paragraphs.item(i);
            String key=p.getAttributeNS(ITUNES,"key");
            if(key.isEmpty())key=p.getAttribute("itunes:key");
            if(key.isEmpty()||!emitted.add(key))continue;
            out.append("<text for=\"").append(escape(key)).append("\">");
            if(wordTimed){
                Element clock=p;NodeList spans=p.getElementsByTagNameNS("*","span");
                for(int j=0;j<spans.getLength();j++){
                    Element span=(Element)spans.item(j);
                    long begin=clockMs(span.getAttribute("begin")),end=clockMs(span.getAttribute("end"));
                    if(begin>=0&&end>begin){clock=span;break;}
                }
                long begin=clockMs(clock.getAttribute("begin")),end=clockMs(clock.getAttribute("end"));
                if(begin<0||end<=begin)return false;
                out.append("<span xmlns=\"http://www.w3.org/ns/ttml\" begin=\"")
                    .append(escape(clock.getAttribute("begin"))).append("\" end=\"")
                    .append(escape(clock.getAttribute("end"))).append("\"></span>");
            }else out.append(' ');
            out.append("</text>");
        }
        return true;
    }
    private static ContentLanguageExternalLyricsWords.Line richLine(
            List<ContentLanguageExternalLyricsWords.Line> lines,Line expected){
        ContentLanguageExternalLyricsWords.Line selected=null;String text=normalized(expected.text);
        for(ContentLanguageExternalLyricsWords.Line line:lines){
            if(line.begin!=expected.ms||!text.equals(normalized(line.text)))continue;
            if(selected!=null)return null;
            selected=line;
        }
        return selected;
    }
    private static List<ContentLanguageExternalLyricsWords.Word> nativeReadings(
            PronunciationGroup group,Line original,Line pronunciation,
            List<ContentLanguageExternalLyricsWords.Line> timedOriginal,
            List<ContentLanguageExternalLyricsWords.Line> timedExtra){
        // Each word was already checked against its owning paragraph. The
        // source alignment sees the complete sentence; emission restores each
        // exact paragraph key instead of using the first key as the group.
        List<ContentLanguageExternalLyricsWords.Word> nativeWords=new ArrayList<>();
        for(NativeWord word:group.words)
            nativeWords.add(new ContentLanguageExternalLyricsWords.Word(word.text,word.begin,word.end));
        // A complete single native word is already a safe whole-reading
        // scope. Several native words need source word evidence as well.
        if(nativeWords.size()==1){
            NativeWord word=group.words.get(0);
            return Collections.singletonList(new ContentLanguageExternalLyricsWords.Word(
                pronunciation.text,word.begin,word.end));
        }
        ContentLanguageExternalLyricsWords.Line source=richLine(timedOriginal,original),
            reading=richLine(timedExtra,pronunciation);
        List<ContentLanguageExternalLyricsWords.Word> projected=source==null||reading==null?Collections.emptyList():
            ContentLanguageExternalLyricsWords.align(source,reading,nativeWords);
        // A contradictory complete word clock track is not permission to
        // discard its evidence. Phonetic anchors are only a fallback when
        // the provider has no complete original/reading word pair.
        if(projected.size()!=nativeWords.size()&&(source==null||reading==null))
            projected=ContentLanguageExternalLyricsKana.align(original.text,pronunciation.text,nativeWords,
                reading==null?Collections.emptyList():reading.words);
        if(projected.size()!=nativeWords.size())return Collections.emptyList();
        for(int i=0;i<projected.size();i++)
            if(projected.get(i).begin!=nativeWords.get(i).begin||projected.get(i).end!=nativeWords.get(i).end)
                return Collections.emptyList();
        return projected;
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
                                    List<Line> original,List<Line> extra){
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
            b.append(escape(value));
            b.append("</text>");
        }
        return b.append("</").append(element).append("></").append(group).append('>').toString();
    }
    /**
     * Keep Apple's original body byte-identical. Subtitle translations retain
     * their ordered text alignment; pronunciation additionally requires an
     * exact complete original sentence and a supported native rendering scope.
     */
    static String merge(String apple,String translationLang,Material translation,
                        String pronunciationLang,Material pronunciation){
        return mergeDetailed(apple,translationLang,translation,pronunciationLang,pronunciation).ttml;
    }
    static MergeResult mergeDetailed(String apple,String translationLang,Material translation,
                                     String pronunciationLang,Material pronunciation){
        if(apple==null||apple.isEmpty()||apple.length()>MAX_TEXT)return new MergeResult(apple,0,0);
        List<Anchor> anchor=appleAnchors(apple);if(anchor.isEmpty())return new MergeResult(apple,0,0);
        List<Line> originalT=translation==null?Collections.emptyList():lines(translation.original);
        List<Line> originalP=pronunciation==null?Collections.emptyList():lines(pronunciation.original);
        String trans=translation==null?"":additions("translations","translation",translationLang,anchor,
            align(anchor,originalT),originalT,lines(translation.translation));
        String roma=pronunciation==null?"":pronunciationAdditions(pronunciationLang,anchor,
            originalP,lines(pronunciation.pronunciation),pronunciation,wordTimed(apple));
        int translationRows=populatedRows(trans),pronunciationRows=populatedRows(roma);
        if(trans.isEmpty()&&roma.isEmpty())return new MergeResult(apple,0,0);
        // Preserve the exact native lyric body/word timings. Insert sidecars
        // only within head/metadata/iTunesMetadata, as Apple-style TTML expects.
        int headEnd=apple.indexOf("</head>");
        if(headEnd>=0){
            int metadataEnd=apple.lastIndexOf("</metadata>",headEnd);
            int appleEnd=apple.lastIndexOf("</iTunesMetadata>",headEnd);
            if(appleEnd>=0&&metadataEnd>=0&&appleEnd<metadataEnd){
                String merged=apple;
                if(!trans.isEmpty()){
                    String changed=intoGroup(merged,"translations",trans);
                    if(changed.equals(merged))translationRows=0;
                    merged=changed;
                }
                if(!roma.isEmpty()){
                    String changed=intoGroup(merged,"transliterations",roma);
                    if(changed.equals(merged))pronunciationRows=0;
                    merged=changed;
                }
                return new MergeResult(merged,translationRows,pronunciationRows);
            }
            String insert="<iTunesMetadata xmlns=\""+ITUNES+"\">"+trans+roma+"</iTunesMetadata>";
            if(metadataEnd>=0)return new MergeResult(apple.substring(0,metadataEnd)+insert+apple.substring(metadataEnd),
                translationRows,pronunciationRows);
            return new MergeResult(apple.substring(0,headEnd)+"<metadata>"+insert+"</metadata>"+apple.substring(headEnd),
                translationRows,pronunciationRows);
        }
        Matcher start=Pattern.compile("<(?:[A-Za-z][A-Za-z0-9_-]*:)?tt(?:\\s[^>]*)?>").matcher(apple);
        if(!start.find())return new MergeResult(apple,0,0);
        String insert="<head><metadata><iTunesMetadata xmlns=\""+ITUNES+"\">"+
            trans+roma+"</iTunesMetadata></metadata></head>";
        return new MergeResult(apple.substring(0,start.end())+insert+apple.substring(start.end()),
            translationRows,pronunciationRows);
    }
    private static int populatedRows(String sidecar){
        if(sidecar.isEmpty())return 0;
        try{
            NodeList rows=xml(sidecar).getElementsByTagNameNS("*","text");int populated=0;
            for(int i=0;i<rows.getLength();i++)
                if(!rows.item(i).getTextContent().replaceAll("[\\s\\p{Z}\\p{Cf}]", "").isEmpty())populated++;
            return populated;
        }catch(Exception invalid){return 0;}
    }
    /** Reuse existing Apple metadata containers rather than introducing a
     * second iTunesMetadata with conflicting native selection behavior. */
    private static String intoGroup(String base,String group,String sidecar){
        try{
            Document document=xml(base);
            NodeList heads=document.getElementsByTagNameNS("*","head");
            if(heads.getLength()!=1)return base;
            Element head=(Element)heads.item(0);
            NodeList boxes=head.getElementsByTagNameNS(ITUNES,"iTunesMetadata");
            if(boxes.getLength()!=1)return base;
            Element box=(Element)boxes.item(0),target=null;
            for(Node child=box.getFirstChild();child!=null;child=child.getNextSibling())
                if(child instanceof Element&&group.equals(child.getLocalName())&&ITUNES.equals(child.getNamespaceURI())){
                    if(target!=null)return base;
                    target=(Element)child;
                }
            if(target==null){target=document.createElementNS(ITUNES,group);box.appendChild(target);}
            Document addition=xml("<iTunesMetadata xmlns=\""+ITUNES+"\">"+sidecar+"</iTunesMetadata>");
            String element=group.equals("translations")?"translation":"transliteration";
            NodeList tracks=addition.getElementsByTagNameNS(ITUNES,element);
            if(tracks.getLength()!=1)return base;
            Element replacement=(Element)tracks.item(0);
            String language=replacement.getAttributeNS("http://www.w3.org/XML/1998/namespace","lang");
            if(language.isEmpty())return base;
            // Appending a duplicate language does not prove which track the
            // parser selected. Replace only this axis/language; the caller
            // retains the untouched official document for an Apple selection.
            for(Node child=target.getFirstChild();child!=null;){
                Node next=child.getNextSibling();
                if(child instanceof Element&&element.equals(child.getLocalName())
                        &&ITUNES.equals(child.getNamespaceURI())
                        &&language.equalsIgnoreCase(((Element)child).getAttributeNS(
                            "http://www.w3.org/XML/1998/namespace","lang")))target.removeChild(child);
                child=next;
            }
            target.appendChild(document.importNode(replacement,true));
            int headEnd=base.indexOf("</head>"),headStart=base.lastIndexOf("<head",headEnd);
            if(headStart<0||headEnd<headStart)return base;
            Transformer transformer=TransformerFactory.newInstance().newTransformer();
            transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION,"yes");
            transformer.setOutputProperty(OutputKeys.INDENT,"no");
            StringWriter rendered=new StringWriter();
            transformer.transform(new DOMSource(head),new StreamResult(rendered));
            // Only head is serialized; no original p, word or clock is emitted
            // through a serializer, even when duplicate official tracks exist.
            return base.substring(0,headStart)+rendered+base.substring(headEnd+7);
        }catch(Exception unsupported){return base;}
    }
    /** Build a line-timed TTML fallback only from a source with verified song identity. */
    static String synthesize(String sourceLanguage,String translationLang,Material translation,
                             String pronunciationLang,Material pronunciation){
        return synthesizeDetailed(sourceLanguage,translationLang,translation,pronunciationLang,pronunciation).ttml;
    }
    static MergeResult synthesizeDetailed(String sourceLanguage,String translationLang,Material translation,
                                          String pronunciationLang,Material pronunciation){
        Material base=translation!=null&&!lines(translation.original).isEmpty()?translation:pronunciation;
        if(base==null)return new MergeResult("",0,0);
        List<Line> lines=lines(base.original);if(lines.size()<2)return new MergeResult("",0,0);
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
            if(b.length()>MAX_TEXT/2)return new MergeResult("",0,0);
        }
        b.append("</div></body></tt>");
        return mergeDetailed(b.toString(),translationLang,translation,pronunciationLang,pronunciation);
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
