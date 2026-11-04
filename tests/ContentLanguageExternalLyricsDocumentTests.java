package cn.cxits.amenhancer;

import java.util.*;
import javax.xml.parsers.*;
import java.io.*;
import org.xml.sax.InputSource;

/** Offline, synthetic LRC/QRC and native TTML sidecar safety tests. */
public final class ContentLanguageExternalLyricsDocumentTests {
    private static int checks;
    private static void check(boolean ok,String message){checks++;if(!ok)throw new AssertionError(message);}
    private static final String ORIGINAL="[00:01.00]こんにちは\n[00:03.00]世界です\n[00:05.00]さようなら";
    private static final String TRANS="[00:01.00]你好\n[00:03.00]这是世界\n[00:05.00]再见";
    private static final String ROMA="[00:01.00]konnichiwa\n[00:03.00]sekai desu\n[00:05.00]sayounara";
    private static final String BASE="<?xml version=\"1.0\"?><tt xmlns=\"http://www.w3.org/ns/ttml\" xmlns:itunes=\""
        +ContentLanguageExternalLyricsDocument.ITUNES+"\" xml:lang=\"ja\" itunes:timing=\"Line\"><head></head><body><div>"
        +"<p begin=\"00:01.000\" end=\"00:02.000\" itunes:key=\"L1\">こんにちは</p>"
        +"<p begin=\"00:03.000\" end=\"00:04.000\" itunes:key=\"L2\">世界です</p>"
        +"<p begin=\"00:05.000\" end=\"00:06.000\" itunes:key=\"L3\">さようなら</p></div></body></tt>";
    public static void main(String[] args)throws Exception {
        List<ContentLanguageExternalLyricsDocument.Line> source=ContentLanguageExternalLyricsDocument.lines(ORIGINAL);
        check(source.size()==3,"three synchronized original lyrics");
        check(ContentLanguageExternalLyricsDocument.appleLineCount(BASE)==3,
            "safe Apple text-line count reflects three original paragraphs");
        check(ContentLanguageExternalLyricsDocument.appleKeyedLineCount(BASE)==3,
            "safe Apple key count reflects three anchored paragraphs");
        // Apple Music 7 can expose more keyed karaoke paragraphs than distinct
        // sung phrases. A one-pass greedy/40%-of-all-keys gate rejected a real
        // One Last Kiss source despite 91% original text overlap.
        StringBuilder repeated=new StringBuilder("<?xml version=\"1.0\"?><tt xmlns=\"http://www.w3.org/ns/ttml\" xmlns:itunes=\"")
            .append(ContentLanguageExternalLyricsDocument.ITUNES).append("\"><head></head><body><div>");
        for(int i=0;i<7;i++)
            repeated.append("<p begin=\"00:00:").append(String.format(java.util.Locale.ROOT,"%02d",i+1))
                .append(".000\" itunes:key=\"R").append(i+1).append("\">")
                .append(i<3?"こんにちは":i<5?"世界です":"さようなら").append("</p>");
        repeated.append("</div></body></tt>");
        String sevenKeys=repeated.toString();
        check(ContentLanguageExternalLyricsDocument.appleKeyedLineCount(sevenKeys)==7
                &&ContentLanguageExternalLyricsDocument.appleLineCount(sevenKeys)==3,
            "repeated native karaoke keys do not masquerade as seven distinct song phrases");
        String repeatedMerged=ContentLanguageExternalLyricsDocument.merge(sevenKeys,"zh-Hans",
            new ContentLanguageExternalLyricsDocument.Material(ORIGINAL,TRANS,""),"",null);
        check(!repeatedMerged.equals(sevenKeys)&&repeatedMerged.contains("<translations>")
                &&repeatedMerged.contains("xml:lang=\"zh-Hans\""),
            "weighted ordered line alignment recovers verified translations despite duplicate native Apple paragraph keys");
        check(repeatedMerged.split("<text for=",-1).length-1==7,
            "Apple sidecar covers every original key, with blank placeholders for unmatched paragraphs");
        check(repeatedMerged.contains("<p begin=\"00:00:07.000\" itunes:key=\"R7\">さようなら</p>"),
            "adding a translation preserves the original Apple karaoke/body timestamps byte-identically");
        check(source.get(0).ms==1000&&source.get(2).ms==5000,"LRC fractions parsed in milliseconds");
        check(ContentLanguageExternalLyricsDocument.lines("[ar:artist]\n[offset:0]\n[01:02.5]ok").get(0).ms==62500,"LRC metadata skipped and fractions scaled");
        check(ContentLanguageExternalLyricsDocument.lines("[00:02.00]Hi(2000,100) there(2100,200)").get(0).text.equals("Hi there"),"QRC word timings removed without losing syllables");
        String qrc="<?xml version=\"1.0\"?><QrcInfos><LyricInfo><Lyric_1 LyricContent=\"[1000,1800]hello(1000,500) world(1500,500)&#10;[3000,1000]goodbye(3000,1000)\"/></LyricInfo></QrcInfos>";
        List<ContentLanguageExternalLyricsDocument.Line> q=ContentLanguageExternalLyricsDocument.lines(qrc);
        check(q.size()==2&&q.get(0).ms==1000&&q.get(0).text.equals("hello world"),"encrypted QRC XML decoded line-time and word-time syntax");
        check(ContentLanguageExternalLyricsDocument.lines("<!DOCTYPE a [<!ENTITY x SYSTEM 'file:///etc/passwd'>]><tt/>").isEmpty(),"XML entity expansion is refused");
        ContentLanguageExternalLyricsDocument.Material sourceT=new ContentLanguageExternalLyricsDocument.Material(ORIGINAL,TRANS,"");
        ContentLanguageExternalLyricsDocument.Material sourceP=new ContentLanguageExternalLyricsDocument.Material(ORIGINAL,"",ROMA);
        String result=ContentLanguageExternalLyricsDocument.merge(BASE,"zh-Hans",sourceT,"ja-Latn",sourceP);
        check(result.length()>BASE.length()&&result.contains("<translations>")&&result.contains("<transliterations>"),"merge both independently verified TTML sidecars");
        check(result.contains("for=\"L1\">你好")&&result.contains("for=\"L3\">sayounara"),"source lines align with native line keys");
        String wordApple=BASE.replace("itunes:timing=\"Line\"","itunes:timing=\"Word\"");
        String wordRoma=ContentLanguageExternalLyricsDocument.merge(wordApple,"",null,"ja-Latn",sourceP);
        check(wordRoma.contains("<span xmlns=\"http://www.w3.org/ns/ttml\" begin=\"00:00:01.000\" end=\"00:00:02.000\">konnichiwa</span>"),
            "Word-timed Apple original receives pronunciation spans in the TTML namespace using its exact line interval");
        check(wordRoma.substring(wordRoma.indexOf("<body>")).equals(wordApple.substring(wordApple.indexOf("<body>"))),
            "word-timed pronunciation sidecar never changes Apple's original word or line timestamps");
        String withUnmatched=wordApple.replace("</div></body>","<p begin=\"00:00:07.000\" end=\"00:00:08.000\" itunes:key=\"L4\">追加の声</p></div></body>");
        String paddedRoma=ContentLanguageExternalLyricsDocument.merge(withUnmatched,"",null,"ja-Latn",sourceP);
        check(paddedRoma.contains("&#x200B;")&&paddedRoma.split("<text for=",-1).length-1==4,
            "unmatched native karaoke keys retain an invisible timed token without invented romanization");
        check(!result.contains("<span xmlns=\"http://www.w3.org/ns/ttml\" begin="),
            "line-timed originals retain simple line pronunciation text rather than fabricated syllable timing");
        String implicitWord=BASE.replace(" itunes:timing=\"Line\"", "")
            .replace(">こんにちは</p>", "><span begin=\"00:00:01.000\" end=\"00:00:02.000\">こんにちは</span></p>");
        check(ContentLanguageExternalLyricsDocument.wordTimed(implicitWord),
            "native Apple karaoke can infer Word timing from original spans without the explicit hint");
        String implicitRoma=ContentLanguageExternalLyricsDocument.merge(implicitWord,"",null,"ja-Latn",sourceP);
        check(implicitRoma.contains("<span xmlns=\"http://www.w3.org/ns/ttml\" begin=\"00:00:01.000\""),
            "implicitly word-timed native originals receive real pronunciation word spans");
        check(ContentLanguageExternalLyricsDocument.wordTimed(BASE.replace("itunes:timing=\"Line\"","itunes:timing = 'word'")),
            "namespace-aware timing detection handles XML attribute whitespace and lower-case values");

        check(result.contains("<p begin=\"00:05.000\" end=\"00:06.000\" itunes:key=\"L3\">さようなら</p>"),"the original Apple native line stays byte-identical");
        check(result.contains("<head><metadata><iTunesMetadata"),
            "Apple-style auxiliary tracks live in head/metadata rather than directly under head");
        DocumentBuilderFactory f=DocumentBuilderFactory.newInstance();f.setNamespaceAware(true);
        check(f.newDocumentBuilder().parse(new InputSource(new StringReader(result))).getElementsByTagNameNS("*","iTunesMetadata").getLength()==1,"Apple-style merged TTML is well-formed XML");
        String wrong=ContentLanguageExternalLyricsDocument.merge(BASE,"zh-Hans",
            new ContentLanguageExternalLyricsDocument.Material("[00:01.00]違う歌\n[00:03.00]違う歌詞\n[00:05.00]違う",TRANS,""),"",null);
        check(wrong.equals(BASE),"different lyric text cannot acquire Apple timing anchor");
        wrong=ContentLanguageExternalLyricsDocument.merge(BASE,"zh-Hans",
            new ContentLanguageExternalLyricsDocument.Material("[00:31.00]こんにちは\n[00:33.00]世界です\n[00:35.00]さようなら",TRANS,""),"",null);
        check(!wrong.equals(BASE),"same original words can be aligned despite different intro lengths");
        check(ContentLanguageExternalLyricsDocument.originalSimilarity(BASE,ORIGINAL)>=90,
            "a direct Apple/external Japanese original scores as the same song");
        check(ContentLanguageExternalLyricsDocument.originalSimilarity(BASE,
            "[00:04.00]こん にちは\n[00:06.00]世界です\n[00:08.00]さようなら")>=60,
            "small line differences and a shifted timeline still count as a similar recording");
        check(ContentLanguageExternalLyricsDocument.originalSimilarity(BASE,
            "[00:02.00]違う歌\n[00:04.00]違う歌詞\n[00:06.00]違う")<40,
            "completely different original text stays dissimilar");
        String appMeta="<head><metadata><iTunesMetadata xmlns=\""+ContentLanguageExternalLyricsDocument.ITUNES
            +"\"><translations><translation xml:lang=\"en\"><text for=\"L1\">Hello</text>"
            +"</translation></translations></iTunesMetadata></metadata></head>";
        String existing=BASE.replace("<head></head>",appMeta);
        String extended=ContentLanguageExternalLyricsDocument.merge(existing,"zh-Hans",sourceT,"ja-Latn",sourceP);
        check(extended.contains("<translation xml:lang=\"en\">")&&extended.contains("xml:lang=\"zh-Hans\""),
            "pre-existing official translation is retained when adding another language");
        check(extended.split("<iTunesMetadata", -1).length==2,
            "existing native metadata container is reused, never duplicated");
        check(extended.contains("</translations><transliterations>")&&extended.contains("for=\"L3\">sayounara"),
            "original translation and the additional romanization use independent header tracks");
        String decimalTime=BASE.replace("begin=\"00:01.000\"","begin=\"1.000\"")
            .replace("begin=\"00:03.000\"","begin=\"3.000\"")
            .replace("begin=\"00:05.000\"","begin=\"5.000\"");
        check(!ContentLanguageExternalLyricsDocument.merge(decimalTime,"zh-Hans",sourceT,"",null).equals(decimalTime),
            "Apple TTML bare-decimal-second clocks remain alignable");
        String synthesized=ContentLanguageExternalLyricsDocument.synthesize("ja","zh-Hans",sourceT,"ja-Latn",sourceP);
        check(!synthesized.isEmpty()&&synthesized.contains("itunes:timing=\"Line\""),"external source creates line-timed Apple-compatible TTML");
        check(synthesized.contains("begin=\"00:00:01.000\"")&&synthesized.contains("dur=\"00:00:09.000\""),
            "synthesized TTML has valid full hours/minutes/seconds clock times and body duration");
        check(f.newDocumentBuilder().parse(new InputSource(new StringReader(synthesized))).getElementsByTagNameNS("*","p").getLength()==3,"synthetic fallback TTML has three time-bound lyric lines");
        check(ContentLanguageExternalLyricsDocument.detectLanguage(source).equals("ja"),"Japanese original detected by kana without interpreting Latin romaji as original");
        check(ContentLanguageExternalLyricsDocument.lines("[00:01]hi\n").size()==1,"empty and metadata lines skipped");
        System.out.println("External lyric document normalization: "+checks+" assertions passed (synthetic XML, not native device parser)");
    }
}
