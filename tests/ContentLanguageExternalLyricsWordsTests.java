package cn.cxits.amenhancer;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import static cn.cxits.amenhancer.ContentLanguageExternalLyricsWords.*;

public final class ContentLanguageExternalLyricsWordsTests {
    private static int checks;
    private static final String ORIGINAL="[1000,600]星(1000,200)の(1200,100)道(1300,300)";
    private static final String READING="[1000,600]ho (1000,100)shi (1100,100)no (1200,100)mi (1300,150)chi(1450,150)";
    private static void check(boolean value,String message){
        checks++;if(!value)throw new AssertionError(message);
    }
    private static Line one(String value){
        List<Line> lines=parse(value);
        check(lines.size()==1,"fixture must contain one fully timed source sentence");
        return lines.get(0);
    }
    private static List<Word> apple(){
        return Arrays.asList(new Word("星",5100,5360),new Word("の",5360,5500),new Word("道",5500,5980));
    }
    private static void expectEmpty(String source,String reading,List<Word> nativeWords,String message){
        check(align(one(source),one(reading),nativeWords).isEmpty(),message);
    }
    private static void mapsOnlyProvedBoundaries(){
        Line original=one(ORIGINAL),reading=one(READING);
        List<Word> nativeWords=apple(),mapped=align(original,reading,nativeWords);
        check(mapped.size()==3,"a source kanji may consume two precisely bounded reading syllables");
        check(mapped.get(0).text.equals("ho shi")&&mapped.get(1).text.equals("no")
                &&mapped.get(2).text.equals("mi chi"),"each complete Apple word receives its own source reading");
        check(mapped.get(0).begin==5100&&mapped.get(0).end==5360
                &&mapped.get(1).begin==5360&&mapped.get(1).end==5500
                &&mapped.get(2).begin==5500&&mapped.get(2).end==5980,
            "external timing proves associations while every output clock remains Apple's");
        check(nativeWords.get(0).text.equals("星")&&nativeWords.get(2).text.equals("道"),
            "mapping does not replace or move original characters");
        List<Word> grouped=align(original,reading,
            Arrays.asList(new Word("星の",9000,9400),new Word("道",9500,10000)));
        check(grouped.size()==2&&grouped.get(0).text.equals("ho shi no")
                &&grouped.get(0).begin==9000&&grouped.get(1).begin==9500,
            "one Apple word may cover complete adjacent source words without changing native gaps");
        List<Word> sentence=align(original,reading,Collections.singletonList(new Word("星の道",20000,22000)));
        check(sentence.size()==1&&sentence.get(0).text.equals("ho shi no mi chi"),
            "a genuinely whole-sentence native word may receive the complete corresponding reading");
        List<Word> normalized=align(one("[1000,600]星 (1000,200)の (1200,100)道(1300,300)"),reading,apple());
        check(normalized.size()==3,"harmless source spacing does not alter character boundaries");
    }
    private static void rejectsGranularityGuesses(){
        expectEmpty(ORIGINAL,READING,Collections.singletonList(new Word("星",5100,5360)),
            "regression: never bind an entire sentence reading to the opening original character");
        expectEmpty(ORIGINAL,READING,
            Arrays.asList(new Word("月",5100,5360),new Word("の",5360,5500),new Word("道",5500,5980)),
            "same length and nearby clocks cannot substitute a different original sentence");
        expectEmpty("[1000,600]星の(1000,300)道(1300,300)",READING,apple(),
            "never split a source original word by native character count");
        expectEmpty(ORIGINAL,"[1000,600]ho shi no (1000,300)mi chi(1300,300)",apple(),
            "a reading token crossing two native word boundaries cannot be divided by length");
        expectEmpty(ORIGINAL,"[1000,600]ho shi (1000,200)no(1200,100)",apple(),
            "a partially timed reading rejects the complete output instead of returning partial spans");
        expectEmpty("[1000,800]星(1000,200)の(1200,100)道(1300,300)",
            "[1000,800]ho shi (1000,200)no (1200,100)mi chi (1300,300)extra(1600,200)",apple(),
            "every source reading token must be consumed; an extra tail is not silently discarded");
        check(parse("[00:01.000]ho shi no mi chi").isEmpty(),
            "whole-line LRC is not falsely promoted to source word evidence");
        check(parse("[1000,600](1000,200,0)星(1200,100,0)の(1300,300,0)道").isEmpty(),
            "YRC's different timing grammar is not misread as QRC");
    }
    private static void rejectsTimingFaults(){
        String[] unsafe={
            "[1000,600]星(1000,300)の(1200,100)道(1300,300)",
            "[1000,600]星(1200,200)の(1000,100)道(1400,200)",
            "[1000,600]星(999,200)の(1200,100)道(1300,300)",
            "[1000,600]星(1000,200)の(1200,100)道(1300,301)",
            "[1000,600]星(1000,0)の(1200,100)道(1300,300)",
            "[1000,600]星(1000,200)の(1200,100)道",
            "[1000,600]星(1000,200)の(1200,100)道(1300,300)untimed",
            "[1000,600]星(1000,200)の(1200,-100)道(1300,300)"
        };
        for(String value:unsafe)check(parse(value).isEmpty(),
            "overlap, descending, out-of-row, zero-duration and incomplete tokens fail closed");
        expectEmpty(ORIGINAL,"[1000,600]ho (1000,90)shi (1100,100)no (1200,100)mi chi(1300,300)",apple(),
            "a gap inside one source word's reading cannot be guessed away");
        List<Word> overlap=Arrays.asList(new Word("星",5100,5400),new Word("の",5360,5500),new Word("道",5500,5980));
        check(align(one(ORIGINAL),one(READING),overlap).isEmpty(),
            "overlapping native voices are not flattened into a lead-word vector");
        List<Word> descending=Arrays.asList(new Word("星",5360,5500),new Word("の",5100,5360),new Word("道",5500,5980));
        check(align(one(ORIGINAL),one(READING),descending).isEmpty(),
            "out-of-order native words cannot be repaired by sorting them");
    }
    private static void preservesOccurrencesAndOffsets(){
        String secondOriginal="[7000,600]星(7000,200)の(7200,100)道(7300,300)";
        String secondReading="[7000,600]ho (7000,100)shi (7100,100)no (7200,100)mi (7300,150)chi(7450,150)";
        List<Line> originals=parse("[ti:Synthetic]\n"+ORIGINAL+"\n"+secondOriginal);
        List<Line> readings=parse(READING+"\n"+secondReading);
        check(originals.size()==2&&readings.size()==2&&originals.get(0).begin==1000&&originals.get(1).begin==7000,
            "repeated sentences retain stable, separate source occurrences");
        check(align(originals.get(0),readings.get(1),apple()).isEmpty(),
            "the later chorus cannot supply timings for the earlier source occurrence");
        List<Word> late=Arrays.asList(new Word("星",41000,41300),new Word("の",41300,41400),new Word("道",41400,41900));
        List<Word> mapped=align(originals.get(1),readings.get(1),late);
        check(mapped.size()==3&&mapped.get(0).begin==41000&&mapped.get(2).end==41900,
            "a different intro or global offset never shifts the Apple word clocks");
        check(parse(secondOriginal+"\n"+ORIGINAL).isEmpty(),
            "an out-of-order source track is not silently reordered");
        check(parse("[1000,700]lead(1000,700)\n[1600,200]backing(1600,200)").isEmpty(),
            "overlapping background source scopes are excluded together");
        check(parse(ORIGINAL+"\n"+ORIGINAL).isEmpty(),
            "duplicate source scopes cannot masquerade as unique occurrences");
    }
    private static void separatesFormattingFromMissingSpeech(){
        Line original=one("[1000,600]星(1000,200) (1200,0)の(1200,100)道(1300,300)");
        check(original.words.size()==3&&original.text.equals("星 の道")
                &&original.words.get(0).text.equals("星 "),
            "a zero-duration whitespace tick preserves text while adding no source word boundary");
        Line reading=one("[1000,600]ho (1000,100)shi (1100,100) (1200,0)no (1200,100)mi (1300,150)chi(1450,150)");
        List<Word> mapped=align(original,reading,apple());
        check(mapped.size()==3&&mapped.get(0).text.equals("ho shi")&&mapped.get(1).text.equals("no"),
            "proved formatting ticks preserve exact interval unions and every audible reading");
        check(parse("[1000,700]星(1000,200) (1200,100)の(1300,100)道(1400,300)").isEmpty(),
            "positive-duration whitespace may hide missing speech and is not skipped");
        check(parse("[1000,600]星(1000,200)(1200,0)の(1200,100)道(1300,300)").isEmpty(),
            "a missing-text token is not treated as a proved whitespace format tick");
        check(parse("[1000,600]星(1000,200) (1199,0)の(1200,100)道(1300,300)").isEmpty(),
            "a zero-duration tick must equal both adjacent real-word boundaries");
        check(parse("[1000,600] (1000,0)星(1000,200)の(1200,100)道(1300,300)").isEmpty(),
            "an opening whitespace clock has no proved preceding word boundary");
        check(parse(ORIGINAL+" (1600,0)").isEmpty(),
            "a trailing whitespace clock has no proved following word boundary");
        StringBuilder metadata=new StringBuilder("[kana:");
        for(int i=0;i<100;i++)metadata.append("syllable(1,2)");
        metadata.append("]\n");
        Line fromMetadata=one(metadata.toString()+ORIGINAL);
        check(fromMetadata.words.size()==3&&fromMetadata.text.equals("星の道"),
            "long bounded metadata with clock-like content never becomes lyric word evidence");
        check(parse("unscoped text "+ORIGINAL).isEmpty(),
            "relaxing metadata length does not accept an arbitrary unscoped text prefix");
    }
    private static void handlesXmlAndUnicodeSafely(){
        String xml="<?xml version=\"1.0\"?><QrcInfos><LyricInfo><Lyric_1 LyricContent=\"[ti:Synthetic]\n"
            +ORIGINAL+"\n[7000,100]星&amp;月(7000,100)\"/></LyricInfo></QrcInfos>";
        List<Line> lines=parse(xml);
        check(lines.size()==2&&lines.get(0).text.equals("星の道")&&lines.get(1).text.equals("星&月"),
            "XML attribute whitespace and entities preserve exact source text and QRC row boundaries");
        check(parse("<QrcInfos><Lyric_2 LyricContent=\""+ORIGINAL+"\"/></QrcInfos>").size()==1,
            "the alternate QRC payload tag has the same strict grammar");
        check(parse("<!DOCTYPE QrcInfos [<!ENTITY payload SYSTEM \"file:///not-a-lyric\">]>"
                +"<QrcInfos><Lyric_1 LyricContent=\"&payload;\"/></QrcInfos>").isEmpty(),
            "external entities are rejected before parser resolution");
        check(parse("<QrcInfos><Lyric_1").isEmpty(),"malformed XML produces no word evidence");
        check(parse(new String(new char[256*1024+1]).replace('\0','x')).isEmpty(),
            "oversized data is rejected before XML or timing parsing");
        String supplementary="\uD842\uDFB7";
        Line original=one("[1000,300]"+supplementary+"(1000,200)川(1200,100)");
        Line reading=one("[1000,300]yo (1000,100)shi (1100,100)kawa(1200,100)");
        List<Word> mapped=align(original,reading,
            Arrays.asList(new Word(supplementary,8000,8300),new Word("川",8300,8500)));
        check(mapped.size()==2&&mapped.get(0).text.equals("yo shi"),
            "supplementary Unicode characters remain one original boundary");
        check(parse("[1000,100]\uD842(1000,100)").isEmpty(),
            "malformed surrogate boundaries cannot enter the evidence model");
        expectEmpty("[1000,200]ﬁ(1000,200)","[1000,200]f (1000,100)i(1100,100)",
            Arrays.asList(new Word("f",8000,8100),new Word("i",8100,8200)),
            "normalization expansion does not grant permission to split a source token");
    }
    public static void main(String[] args){
        mapsOnlyProvedBoundaries();
        rejectsGranularityGuesses();
        rejectsTimingFaults();
        preservesOccurrencesAndOffsets();
        separatesFormattingFromMissingSpeech();
        handlesXmlAndUnicodeSafely();
        System.out.println("External lyrics QRC word evidence tests passed: "+checks+" checks");
    }
}
