package cn.cxits.amenhancer;

import java.io.StringReader;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;
import org.xml.sax.SAXParseException;
import org.xml.sax.helpers.DefaultHandler;

/**
 * Source-owned QRC word evidence. This never estimates readings from a line's
 * word count, character count, nearby timestamps, or another provider's text.
 */
final class ContentLanguageExternalLyricsWords {
    private static final int MAX_TEXT=256*1024,MAX_LINES=1500,MAX_LINE_TEXT=900,MAX_WORDS=256;
    private static final long MAX_TIME=3_600_000;
    private static final Pattern LINE=Pattern.compile("\\[(\\d{1,9}),(\\d{1,9})\\]");
    private static final Pattern WORD=Pattern.compile("\\((\\d{1,9}),(\\d{1,9})\\)");
    private static final Pattern TAG=Pattern.compile("\\[[a-zA-Z]{1,18}:[^\\]]{0,300}\\]");
    // QQ may carry a long phonetic metadata field before any timed lyric row.
    // It is metadata, not a source word vector, even when its value has clocks.
    private static final Pattern PREFIX_TAG=Pattern.compile("\\[[a-zA-Z]{1,18}:[^\\]]{0,16384}\\]");
    private static final Pattern BAD_CLOCK=Pattern.compile("[\\[(]\\s*-?\\d+\\s*[,\\:]");
    private static final Pattern UNSAFE_XML=Pattern.compile("<!\\s*(?:DOCTYPE|ENTITY)\\b",Pattern.CASE_INSENSITIVE);
    private ContentLanguageExternalLyricsWords(){}

    static final class Word {
        final String text;
        final long begin,end;
        Word(String text,long begin,long end){
            this.text=text==null?"":text;this.begin=begin;this.end=end;
        }
    }
    static final class Line {
        final String text;
        final long begin,end;
        final List<Word> words;
        Line(String text,long begin,long end,List<Word> words){
            this.text=text==null?"":text;this.begin=begin;this.end=end;
            this.words=words==null?Collections.emptyList():
                Collections.unmodifiableList(new ArrayList<>(words));
        }
    }
    private static final class Header {
        final int contentStart,nextStart;
        final long begin,end;
        Header(int contentStart,int nextStart,long begin,long end){
            this.contentStart=contentStart;this.nextStart=nextStart;this.begin=begin;this.end=end;
        }
    }
    private static String normalized(String value){
        return Normalizer.normalize(value,Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)
            .replaceAll("[\\p{P}\\p{S}\\p{Z}\\s]+","");
    }
    private static boolean bounded(String value){
        return value!=null&&value.length()<=MAX_TEXT&&value.indexOf('\0')<0;
    }
    private static long number(String value){
        try{return Long.parseLong(value);}catch(NumberFormatException invalid){return -1;}
    }
    private static void feature(DocumentBuilderFactory factory,String name,boolean value){
        try{factory.setFeature(name,value);}
        catch(ParserConfigurationException|AbstractMethodError unsupported){}
    }
    private static String unwrap(String input)throws Exception{
        if(!input.trim().startsWith("<"))return input;
        // Android may not implement Xerces feature names. Reject DTD/entity
        // declarations before parsing independently of optional XML features.
        if(UNSAFE_XML.matcher(input).find())return "";
        DocumentBuilderFactory factory=DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);factory.setExpandEntityReferences(false);
        try{factory.setXIncludeAware(false);}catch(UnsupportedOperationException unsupported){}
        feature(factory,"http://apache.org/xml/features/disallow-doctype-decl",true);
        feature(factory,"http://xml.org/sax/features/external-general-entities",false);
        feature(factory,"http://xml.org/sax/features/external-parameter-entities",false);
        feature(factory,XMLConstants.FEATURE_SECURE_PROCESSING,true);
        DocumentBuilder builder=factory.newDocumentBuilder();
        builder.setErrorHandler(new DefaultHandler(){
            @Override public void error(SAXParseException failure)throws SAXParseException{throw failure;}
            @Override public void fatalError(SAXParseException failure)throws SAXParseException{throw failure;}
        });
        Document document=builder.parse(new InputSource(new StringReader(input)));
        NodeList lyrics=document.getElementsByTagName("Lyric_1");
        if(lyrics.getLength()==0)lyrics=document.getElementsByTagName("Lyric_2");
        return lyrics.getLength()==0?"":((Element)lyrics.item(0)).getAttribute("LyricContent");
    }
    /** Ordered, fully timed QRC lines only. Plain LRC and YRC are not word evidence. */
    static List<Line> parse(String input){
        if(!bounded(input)||input.isEmpty())return Collections.emptyList();
        String data;
        try{data=unwrap(input);}
        catch(Exception invalid){return Collections.emptyList();}
        if(!bounded(data)||data.isEmpty())return Collections.emptyList();
        Matcher matcher=LINE.matcher(data);
        List<int[]> spans=new ArrayList<>();
        List<long[]> clocks=new ArrayList<>();
        while(matcher.find()){
            if(spans.size()>=MAX_LINES)return Collections.emptyList();
            long begin=number(matcher.group(1)),duration=number(matcher.group(2));
            spans.add(new int[]{matcher.start(),matcher.end()});
            clocks.add(new long[]{begin,begin+duration});
        }
        if(spans.isEmpty())return Collections.emptyList();
        String prefix=PREFIX_TAG.matcher(data.substring(0,spans.get(0)[0])).replaceAll("").trim();
        if(!prefix.isEmpty())return Collections.emptyList();
        List<Line> parsed=new ArrayList<>();
        long previousBegin=-1;
        for(int i=0;i<spans.size();i++){
            long[] clock=clocks.get(i);
            // Never sort ambiguous source occurrences into a fabricated order.
            if(clock[0]<previousBegin)return Collections.emptyList();
            previousBegin=clock[0];
            Header header=new Header(spans.get(i)[1],
                i+1<spans.size()?spans.get(i+1)[0]:data.length(),clock[0],clock[1]);
            Line line=parseLine(data.substring(header.contentStart,header.nextStart),header.begin,header.end);
            if(line!=null)parsed.add(line);
        }
        // Overlapping source lines can be background voices or duplicate
        // scopes. Neither side is a unique source for an Apple lead word.
        boolean[] overlapping=new boolean[parsed.size()];
        for(int i=0;i<parsed.size();i++){
            for(int j=i+1;j<parsed.size()&&parsed.get(j).begin<parsed.get(i).end;j++){
                overlapping[i]=true;overlapping[j]=true;
            }
        }
        List<Line> safe=new ArrayList<>();
        for(int i=0;i<parsed.size();i++)if(!overlapping[i])safe.add(parsed.get(i));
        return Collections.unmodifiableList(safe);
    }
    private static Line parseLine(String input,long begin,long end){
        if(begin<0||end<=begin||end>MAX_TIME)return null;
        String row=TAG.matcher(input).replaceAll("");
        Matcher matcher=WORD.matcher(row);
        List<Word> words=new ArrayList<>();
        StringBuilder text=new StringBuilder();
        int offset=0;
        while(matcher.find()){
            if(words.size()>=MAX_WORDS)return null;
            String value=row.substring(offset,matcher.start());
            if(BAD_CLOCK.matcher(value).find())return null;
            long start=number(matcher.group(1)),duration=number(matcher.group(2));
            if(value.trim().isEmpty()){
                // A real QQ format tick contains only whitespace, has zero
                // duration, and lies exactly between two real word intervals.
                // Preserve its whitespace without inventing an audible token.
                // Empty/missing text with positive duration is never ignored.
                if(value.isEmpty()||duration!=0||words.isEmpty()||start<begin||start>end)
                    return null;
                Word previous=words.get(words.size()-1);
                Matcher next=WORD.matcher(row);
                if(previous.end!=start||!next.find(matcher.end())
                        ||number(next.group(1))!=start||number(next.group(2))<=0
                        ||row.substring(matcher.end(),next.start()).trim().isEmpty())
                    return null;
                words.set(words.size()-1,new Word(previous.text+value,previous.begin,previous.end));
                text.append(value);offset=matcher.end();
                continue;
            }
            words.add(new Word(value,start,start+duration));
            text.append(value);offset=matcher.end();
        }
        // An untimed suffix must not disappear just because earlier tokens
        // happened to have valid clocks.
        if(!row.substring(offset).trim().isEmpty())return null;
        Line line=new Line(text.toString().trim(),begin,end,words);
        return validLine(line)?line:null;
    }
    private static boolean validWord(Word word){
        if(word==null||word.begin<0||word.end<=word.begin||word.end>MAX_TIME
                ||word.text.isEmpty()||word.text.length()>MAX_LINE_TEXT
                ||word.text.indexOf('\0')>=0)return false;
        // Do not allow a word boundary to bisect a Unicode character.
        for(int i=0;i<word.text.length();i++){
            char ch=word.text.charAt(i);
            if(Character.isHighSurrogate(ch)){
                if(i+1>=word.text.length()||!Character.isLowSurrogate(word.text.charAt(++i)))return false;
            }else if(Character.isLowSurrogate(ch))return false;
        }
        return !word.text.trim().isEmpty();
    }
    private static boolean validWords(List<Word> words){
        if(words==null||words.isEmpty()||words.size()>MAX_WORDS)return false;
        long previousEnd=-1;
        for(Word word:words){
            if(!validWord(word)||word.begin<previousEnd)return false;
            previousEnd=word.end;
        }
        return true;
    }
    private static boolean validLine(Line line){
        if(line==null||line.begin<0||line.end<=line.begin||line.end>MAX_TIME
                ||line.text.isEmpty()||line.text.length()>MAX_LINE_TEXT||!validWords(line.words))return false;
        StringBuilder joined=new StringBuilder();
        for(Word word:line.words){
            if(word.begin<line.begin||word.end>line.end)return false;
            joined.append(word.text);
        }
        return joined.toString().trim().equals(line.text);
    }
    private static String rawText(List<Word> words){
        StringBuilder joined=new StringBuilder();
        for(Word word:words)joined.append(word.text);
        return joined.toString();
    }
    private static List<String> normalizedWords(List<Word> words){
        List<String> result=new ArrayList<>();
        for(Word word:words){
            String value=normalized(word.text);
            if(value.isEmpty())return Collections.emptyList();
            result.add(value);
        }
        return result;
    }
    private static String join(List<String> values){
        StringBuilder result=new StringBuilder();
        for(String value:values)result.append(value);
        return result.toString();
    }
    /**
     * Maps one exact source sentence onto the complete Apple word vector.
     * Source original character boundaries select source time intervals; only
     * complete consecutive romanization intervals may cover them. Output uses
     * the original Apple word clocks, without modifying or splitting a word.
     * Any unmatched source text, token, overlap or boundary rejects the line.
     */
    static List<Word> align(Line original,Line pronunciation,List<Word> nativeWords){
        if(!validLine(original)||!validLine(pronunciation)||!validWords(nativeWords)
                ||original.begin!=pronunciation.begin||original.end!=pronunciation.end)
            return Collections.emptyList();
        String sentence=normalized(original.text);
        String nativeSentence=normalized(rawText(nativeWords));
        if(sentence.isEmpty()||!sentence.equals(nativeSentence))return Collections.emptyList();
        List<String> sourceText=normalizedWords(original.words),nativeText=normalizedWords(nativeWords);
        List<String> readingText=normalizedWords(pronunciation.words);
        if(sourceText.size()!=original.words.size()||nativeText.size()!=nativeWords.size()
                ||readingText.size()!=pronunciation.words.size()
                ||!join(sourceText).equals(sentence)||!join(nativeText).equals(nativeSentence)
                ||!join(readingText).equals(normalized(pronunciation.text)))
            return Collections.emptyList();
        int sourceIndex=0,readingIndex=0;
        List<Word> result=new ArrayList<>();
        for(int nativeIndex=0;nativeIndex<nativeWords.size();nativeIndex++){
            String target=nativeText.get(nativeIndex);
            int needed=target.codePointCount(0,target.length()),count=0,startIndex=sourceIndex;
            StringBuilder matchedText=new StringBuilder();
            while(count<needed&&sourceIndex<original.words.size()){
                if(sourceIndex>startIndex
                        &&original.words.get(sourceIndex-1).end!=original.words.get(sourceIndex).begin)
                    return Collections.emptyList();
                String part=sourceText.get(sourceIndex);
                count+=part.codePointCount(0,part.length());
                matchedText.append(part);sourceIndex++;
            }
            if(count!=needed||!matchedText.toString().equals(target)||sourceIndex==startIndex)
                return Collections.emptyList();
            long begin=original.words.get(startIndex).begin,end=original.words.get(sourceIndex-1).end;
            if(readingIndex>=pronunciation.words.size()||pronunciation.words.get(readingIndex).begin!=begin)
                return Collections.emptyList();
            long cursor=begin;
            StringBuilder reading=new StringBuilder();
            while(cursor<end&&readingIndex<pronunciation.words.size()){
                Word word=pronunciation.words.get(readingIndex);
                if(word.begin!=cursor||word.end>end)return Collections.emptyList();
                reading.append(word.text);cursor=word.end;readingIndex++;
            }
            if(cursor!=end||reading.toString().trim().isEmpty())return Collections.emptyList();
            Word nativeWord=nativeWords.get(nativeIndex);
            result.add(new Word(reading.toString().trim(),nativeWord.begin,nativeWord.end));
        }
        if(sourceIndex!=original.words.size()||readingIndex!=pronunciation.words.size())
            return Collections.emptyList();
        return Collections.unmodifiableList(result);
    }
}
