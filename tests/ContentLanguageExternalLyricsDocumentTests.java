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
    private static String body(String document){return document.substring(document.indexOf("<body"));}
    private static String multiWordApple(){
        return BASE.replace("itunes:timing=\"Line\"","itunes:timing=\"Word\"")
            .replace(">こんにちは</p>","><span begin=\"00:00:01.000\" end=\"00:00:01.200\">こ</span>"
                +"<span begin=\"00:00:01.200\" end=\"00:00:02.000\">んにちは</span></p>")
            .replace(">世界です</p>","><span begin=\"00:00:03.000\" end=\"00:00:03.400\">世界</span>"
                +"<span begin=\"00:00:03.400\" end=\"00:00:04.000\">です</span></p>")
            .replace(">さようなら</p>","><span begin=\"00:00:05.000\" end=\"00:00:05.200\">さ</span>"
                +"<span begin=\"00:00:05.200\" end=\"00:00:06.000\">ようなら</span></p>");
    }
    private static String oneWordApple(){
        return BASE.replace("itunes:timing=\"Line\"","itunes:timing=\"Word\"")
            .replace(">こんにちは</p>","><span begin=\"00:00:01.100\" end=\"00:00:01.900\">こんにちは</span></p>")
            .replace(">世界です</p>","><span begin=\"00:00:03.100\" end=\"00:00:03.900\">世界です</span></p>")
            .replace(">さようなら</p>","><span begin=\"00:00:05.100\" end=\"00:00:05.900\">さようなら</span></p>");
    }
    /** Deliberately uses only the historical public package contract so this
     * same regression can be compiled against the old implementation. It is a
     * serialization/scope regression, not a real-device visual acceptance. */
    private static void firstWordInjectionRegression(){
        String original=multiWordApple();
        String merged=ContentLanguageExternalLyricsDocument.merge(original,"",null,"ja-Latn",
            new ContentLanguageExternalLyricsDocument.Material(ORIGINAL,"",ROMA));
        check(!merged.contains("<transliterations>"),
            "REGRESSION: a whole-line pronunciation must not bind to the first native word begin and split the original");
        check(body(merged).equals(body(original)),"unsafe multi-word pronunciation leaves original body bytes unchanged");
    }
    private static int trackCount(String document,String type,String language)throws Exception{
        DocumentBuilderFactory factory=DocumentBuilderFactory.newInstance();factory.setNamespaceAware(true);
        org.w3c.dom.NodeList tracks=factory.newDocumentBuilder().parse(new InputSource(new StringReader(document)))
            .getElementsByTagNameNS("*",type);
        int count=0;
        for(int i=0;i<tracks.getLength();i++)
            if(language.equals(((org.w3c.dom.Element)tracks.item(i)).getAttributeNS(
                "http://www.w3.org/XML/1998/namespace","lang")))count++;
        return count;
    }
    /** Empty native routing entries carry no reading and are not coverage. */
    private static boolean hasReadingFor(String document,String key)throws Exception {
        DocumentBuilderFactory factory=DocumentBuilderFactory.newInstance();factory.setNamespaceAware(true);
        org.w3c.dom.Document doc=factory.newDocumentBuilder().parse(new InputSource(new StringReader(document)));
        org.w3c.dom.NodeList tracks=doc.getElementsByTagNameNS("*","transliteration");
        for(int i=0;i<tracks.getLength();i++){
            org.w3c.dom.NodeList rows=((org.w3c.dom.Element)tracks.item(i)).getElementsByTagNameNS("*","text");
            for(int j=0;j<rows.getLength();j++){
                org.w3c.dom.Element row=(org.w3c.dom.Element)rows.item(j);
                if(key.equals(row.getAttribute("for"))&&!row.getTextContent().trim().isEmpty())return true;
            }
        }
        return false;
    }
    private static int receiptRows(String apple,boolean translation,
            ContentLanguageExternalLyricsDocument.Material t,ContentLanguageExternalLyricsDocument.Material p)throws Exception{
        // Reflection keeps this file compilable against HEAD for the negative
        // first-word regression; current production callers use the typed receipt.
        java.lang.reflect.Method merge=ContentLanguageExternalLyricsDocument.class.getDeclaredMethod("mergeDetailed",
            String.class,String.class,ContentLanguageExternalLyricsDocument.Material.class,
            String.class,ContentLanguageExternalLyricsDocument.Material.class);
        Object receipt=merge.invoke(null,apple,"zh-Hans",t,"ja-Latn",p);
        return receipt.getClass().getDeclaredField(translation?"translationRows":"pronunciationRows").getInt(receipt);
    }
    private static void splitParagraphWordScopeRegression()throws Exception {
        String first="<p begin=\"00:01.000\" end=\"00:02.000\" itunes:key=\"L1\">"
            +"<span begin=\"00:00:01.000\" end=\"00:00:01.200\">こ</span>"
            +"<span begin=\"00:00:01.200\" end=\"00:00:02.000\">んにちは</span></p>";
        String parts="<p begin=\"00:01.000\" end=\"00:01.200\" itunes:key=\"L1a\">"
            +"<span begin=\"00:00:01.000\" end=\"00:00:01.200\">こ</span></p>"
            +"<p begin=\"00:01.200\" end=\"00:02.000\" itunes:key=\"L1b\">"
            +"<span begin=\"00:00:01.200\" end=\"00:00:02.000\">んにちは</span></p>";
        String apple=multiWordApple().replace(first,parts);
        check(!apple.equals(multiWordApple()),"split-paragraph fixture contains two real native scopes");
        String original="[31000,1000]こ(31000,200)んにちは(31200,800)\n"
            +"[33000,1000]世界(33000,400)です(33400,600)\n"
            +"[35000,1000]さ(35000,200)ようなら(35200,800)";
        String reading="[31000,1000]ko(31000,200)nni(31200,300)chiwa(31500,500)\n"
            +"[33000,1000]sekai(33000,400)desu(33400,600)\n"
            +"[35000,1000]sa(35000,200)younara(35200,800)";
        ContentLanguageExternalLyricsDocument.Material source=new ContentLanguageExternalLyricsDocument.Material(
            original,"",reading);
        String merged=ContentLanguageExternalLyricsDocument.merge(apple,"",null,"ja-Latn",source);
        check(merged.contains("<text for=\"L1a\"><span xmlns=\"http://www.w3.org/ns/ttml\" begin=\"00:00:01.000\" end=\"00:00:01.200\">ko</span></text>")
                &&merged.contains("<text for=\"L1b\"><span xmlns=\"http://www.w3.org/ns/ttml\" begin=\"00:00:01.200\" end=\"00:00:02.000\">nnichiwa</span></text>"),
            "a proved full source sentence distributes only each paragraph's own timed readings to its key");
        check(receiptRows(apple,false,null,source)==4&&body(merged).equals(body(apple)),
            "multi-paragraph word projection keeps every original byte and clock while reporting its real four scopes");
        check(!merged.contains(">konnichiwa</span>"),
            "a complete reading is never placed on the first one-character paragraph");
        ContentLanguageExternalLyricsDocument.Material wholeReading=new ContentLanguageExternalLyricsDocument.Material(
            original,"",reading.replace("ko(31000,200)nni(31200,300)chiwa(31500,500)","konnichiwa(31000,1000)"));
        String unsafe=ContentLanguageExternalLyricsDocument.merge(apple,"",null,"ja-Latn",wholeReading);
        check(!hasReadingFor(unsafe,"L1a")&&!hasReadingFor(unsafe,"L1b")
                &&receiptRows(apple,false,null,wholeReading)==2&&body(unsafe).equals(body(apple)),
            "an indivisible reading crossing native paragraph boundaries still rejects the entire source sentence");
        String overlapping=apple.replace("<p begin=\"00:01.200\" end=\"00:02.000\" itunes:key=\"L1b\">",
            "<p begin=\"00:01.100\" end=\"00:02.000\" itunes:key=\"L1b\">");
        String overlap=ContentLanguageExternalLyricsDocument.merge(overlapping,"",null,"ja-Latn",source);
        check(!hasReadingFor(overlap,"L1a")&&!hasReadingFor(overlap,"L1b")
                &&body(overlap).equals(body(overlapping)),
            "overlapping native paragraphs are not treated as consecutive lead scopes");
        String invalidWord=apple.replace("<span begin=\"00:00:01.200\" end=\"00:00:02.000\">んにちは",
            "<span begin=\"00:00:01.100\" end=\"00:00:02.000\">んにちは");
        String invalid=ContentLanguageExternalLyricsDocument.merge(invalidWord,"",null,"ja-Latn",source);
        check(!hasReadingFor(invalid,"L1a")&&!hasReadingFor(invalid,"L1b")
                &&body(invalid).equals(body(invalidWord)),
            "a word outside its own native paragraph invalidates the whole group's projection");
        String background=apple.replace("<tt xmlns=","<tt xmlns:ttm=\"http://www.w3.org/ns/ttml#metadata\" xmlns=")
            .replace("itunes:key=\"L1b\"","itunes:key=\"L1b\" ttm:role=\"x-bg\"");
        String bg=ContentLanguageExternalLyricsDocument.merge(background,"",null,"ja-Latn",source);
        check(!hasReadingFor(bg,"L1a")&&!hasReadingFor(bg,"L1b")
                &&body(bg).equals(body(background)),
            "a lead/background pair cannot be assembled into an external sentence scope");
        String duplicate=apple.replace("itunes:key=\"L1b\"","itunes:key=\"L1a\"");
        String repeatedKey=ContentLanguageExternalLyricsDocument.merge(duplicate,"",null,"ja-Latn",source);
        check(!hasReadingFor(repeatedKey,"L1a")&&body(repeatedKey).equals(body(duplicate)),
            "ambiguous native keys cannot receive grouped pronunciation");
        ContentLanguageExternalLyricsDocument.Material lineOnly=new ContentLanguageExternalLyricsDocument.Material(ORIGINAL,"",ROMA);
        String noEvidence=ContentLanguageExternalLyricsDocument.merge(apple,"",null,"ja-Latn",lineOnly);
        check(!noEvidence.contains("<transliterations>")&&body(noEvidence).equals(body(apple)),
            "multiple complete paragraphs do not turn line-only pronunciation into word evidence");
        String reprise=parts.replace("L1a","R4a").replace("L1b","R4b")
            .replace("00:01.","00:07.").replace("00:02.","00:08.")
            .replace("00:00:01.","00:00:07.").replace("00:00:02.","00:00:08.");
        String repeated=apple.replace("</div></body>",reprise+"</div></body>");
        ContentLanguageExternalLyricsDocument.Material chorus=new ContentLanguageExternalLyricsDocument.Material(
            original+"\n[37000,1000]こ(37000,200)んにちは(37200,800)","",
            reading+"\n[37000,1000]ko(37000,200)nni(37200,300)chiwa(37500,500)");
        String mappedRepeat=ContentLanguageExternalLyricsDocument.merge(repeated,"",null,"ja-Latn",chorus);
        check(mappedRepeat.contains("<text for=\"R4a\"><span xmlns=\"http://www.w3.org/ns/ttml\" begin=\"00:00:07.000\"")
                &&mappedRepeat.contains("<text for=\"R4b\"><span xmlns=\"http://www.w3.org/ns/ttml\" begin=\"00:00:07.200\"")
                &&receiptRows(repeated,false,null,chorus)==6&&body(mappedRepeat).equals(body(repeated)),
            "repeated multi-paragraph choruses map to their own source occurrence after a fixed intro offset");
        String separate=apple.replace("</span></p><p begin=\"00:01.200\"",
            "</span></p></div><div><p begin=\"00:01.200\"");
        String notJoined=ContentLanguageExternalLyricsDocument.merge(separate,"",null,"ja-Latn",source);
        check(!hasReadingFor(notJoined,"L1a")&&!hasReadingFor(notJoined,"L1b")
                &&body(notJoined).equals(body(separate)),
            "paragraphs in different native groups cannot be joined to manufacture a complete source scope");

        // The same native B paragraph must not be annotated once through AB
        // and again through a nearby external B occurrence. The two source
        // rows do not overlap, and their 800 ms drift is within line tolerance.
        String sharedScope=apple.replace(parts,parts.replace("00:01.200","00:01.300")
            .replace("00:00:01.200","00:00:01.300"));
        check(!sharedScope.equals(apple),"shared-scope fixture moves the native word boundary to 300 ms");
        ContentLanguageExternalLyricsDocument.Material competing=new ContentLanguageExternalLyricsDocument.Material(
            "[31000,1000]こ(31000,300)んにちは(31300,700)\n"
                +"[32100,700]んにちは(32100,700)\n"
                +"[33000,1000]世界(33000,400)です(33400,600)\n"
                +"[35000,1000]さ(35000,200)ようなら(35200,800)","",
            "[31000,1000]ko(31000,300)nni(31300,300)chiwa(31600,400)\n"
                +"[32100,700]alternate(32100,700)\n"
                +"[33000,1000]sekai(33000,400)desu(33400,600)\n"
                +"[35000,1000]sa(35000,200)younara(35200,800)");
        String shared=ContentLanguageExternalLyricsDocument.merge(sharedScope,"",null,"ja-Latn",competing);
        check(!hasReadingFor(shared,"L1a")&&!hasReadingFor(shared,"L1b"),
            "all complete sentence groups sharing a native paragraph are rejected before any reading is emitted");
        check(receiptRows(sharedScope,false,null,competing)==2&&body(shared).equals(body(sharedScope)),
            "rejecting AB/B ownership ambiguity preserves independent safe scopes and every original body byte");
    }
    public static void main(String[] args)throws Exception {
        firstWordInjectionRegression();
        splitParagraphWordScopeRegression();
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
        String wordApple=oneWordApple();
        String wordRoma=ContentLanguageExternalLyricsDocument.merge(wordApple,"",null,"ja-Latn",sourceP);
        check(wordRoma.contains("<span xmlns=\"http://www.w3.org/ns/ttml\" begin=\"00:00:01.100\" end=\"00:00:01.900\">konnichiwa</span>"),
            "a genuine single-word complete scope uses the exact native word begin/end rather than the paragraph interval");
        check(body(wordRoma).equals(body(wordApple)),
            "word-timed pronunciation sidecar never changes Apple's original word or line timestamps");
        String withUnmatched=wordApple.replace("</div></body>","<p begin=\"00:00:07.000\" end=\"00:00:08.000\" itunes:key=\"L4\">追加の声</p></div></body>");
        String paddedRoma=ContentLanguageExternalLyricsDocument.merge(withUnmatched,"",null,"ja-Latn",sourceP);
        check(!paddedRoma.contains("&#x200B;")&&paddedRoma.split("<text for=",-1).length-1==4
                &&!hasReadingFor(paddedRoma,"L4"),
            "unmatched native karaoke scopes have empty routing entries, never fake pronunciation text");
        DocumentBuilderFactory coverageFactory=DocumentBuilderFactory.newInstance();coverageFactory.setNamespaceAware(true);
        org.w3c.dom.Document covered=coverageFactory.newDocumentBuilder().parse(new InputSource(new StringReader(paddedRoma)));
        org.w3c.dom.NodeList nativeKeys=covered.getElementsByTagNameNS("*","p");
        org.w3c.dom.NodeList routing=covered.getElementsByTagNameNS("*","text");
        Set<String> routedKeys=new HashSet<>();int emptyRows=0;
        for(int i=0;i<routing.getLength();i++){
            org.w3c.dom.Element row=(org.w3c.dom.Element)routing.item(i);
            check(routedKeys.add(row.getAttribute("for")),"native pronunciation routing keys are unique");
            if(row.getTextContent().isEmpty()){
                emptyRows++;
                org.w3c.dom.NodeList spans=row.getElementsByTagNameNS("http://www.w3.org/ns/ttml","span");
                check(spans.getLength()==1,"an unmatched native word row has an empty timed span, not a rejected empty text node");
                org.w3c.dom.Element span=(org.w3c.dom.Element)spans.item(0);
                check("00:00:07.000".equals(span.getAttribute("begin"))
                        &&"00:00:08.000".equals(span.getAttribute("end")),
                    "empty routing uses exact native clocks without synthesizing a word duration");
            }
        }
        for(int i=0;i<nativeKeys.getLength();i++)
            check(routedKeys.contains(((org.w3c.dom.Element)nativeKeys.item(i)).getAttributeNS(
                ContentLanguageExternalLyricsDocument.ITUNES,"key")),
                "regression: the real native word parser requires a route for every body key");
        check(emptyRows==1&&receiptRows(withUnmatched,false,null,sourceP)==3
                &&body(paddedRoma).equals(body(withUnmatched))&&paddedRoma.indexOf((char)0x200b)<0,
            "empty native routes are not falsely counted as matched content and leave body bytes intact");
        String missingClock=withUnmatched.replace(" end=\"00:00:08.000\"","");
        check(ContentLanguageExternalLyricsDocument.merge(missingClock,"",null,"ja-Latn",sourceP).equals(missingClock),
            "missing real clocks cannot be replaced with invented empty-node times");

        check(!result.contains("<span xmlns=\"http://www.w3.org/ns/ttml\" begin="),
            "line-timed originals retain simple line pronunciation text rather than fabricated syllable timing");
        String implicitWord=wordApple.replace(" itunes:timing=\"Word\"", "");
        check(ContentLanguageExternalLyricsDocument.wordTimed(implicitWord),
            "native Apple karaoke can infer Word timing from original spans without the explicit hint");
        String implicitRoma=ContentLanguageExternalLyricsDocument.merge(implicitWord,"",null,"ja-Latn",sourceP);
        check(implicitRoma.contains("<span xmlns=\"http://www.w3.org/ns/ttml\" begin=\"00:00:01.100\""),
            "implicitly word-timed native originals require the same proved whole native-word scope");
        check(ContentLanguageExternalLyricsDocument.wordTimed(BASE.replace("itunes:timing=\"Line\"","itunes:timing = 'word'")),
            "namespace-aware timing detection handles XML attribute whitespace and lower-case values");
        String unknownWordShape=BASE.replace("itunes:timing=\"Line\"","itunes:timing=\"Word\"");
        check(ContentLanguageExternalLyricsDocument.merge(unknownWordShape,"",null,"ja-Latn",sourceP).equals(unknownWordShape),
            "a Word hint without observable original word boundaries cannot authorize a fabricated pronunciation token");
        String unknownEnd=wordApple.replace(" end=\"00:02.000\"","").replace(" end=\"00:04.000\"","").replace(" end=\"00:06.000\"","");
        String knownWordEnds=ContentLanguageExternalLyricsDocument.merge(unknownEnd,"",null,"ja-Latn",sourceP);
        check(knownWordEnds.contains("begin=\"00:00:01.100\" end=\"00:00:01.900\">konnichiwa")
                &&body(knownWordEnds).equals(body(unknownEnd)),
            "an omitted paragraph end may use proved native word clocks but never an invented four-second interval");
        String unknownWordEnds=unknownEnd.replace(" end=\"00:00:01.900\"","")
            .replace(" end=\"00:00:03.900\"","").replace(" end=\"00:00:05.900\"","");
        check(ContentLanguageExternalLyricsDocument.merge(unknownWordEnds,"",null,"ja-Latn",sourceP).equals(unknownWordEnds),
            "missing native word end fails closed instead of inventing a pronunciation interval");
        check(receiptRows(multiWordApple(),true,sourceT,sourceP)==3
                &&receiptRows(multiWordApple(),false,sourceT,sourceP)==0,
            "successful subtitle translation cannot fabricate a pronunciation-write receipt for skipped multi-word lines");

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
        String partialOriginal=ORIGINAL.replace("こんにちは","こんにちはね").replace("世界です","世界ですね")
            .replace("さようなら","さようならね");
        ContentLanguageExternalLyricsDocument.Material fuzzy=new ContentLanguageExternalLyricsDocument.Material(
            partialOriginal,TRANS,ROMA);
        String independentlyAligned=ContentLanguageExternalLyricsDocument.merge(BASE,"zh-Hans",fuzzy,"ja-Latn",fuzzy);
        check(independentlyAligned.contains("<translations>")&&!independentlyAligned.contains("<transliterations>"),
            "a subtitle-quality partial sentence match does not authorize whole-line pronunciation on that native fragment");
        String split=BASE
            .replace("<p begin=\"00:01.000\" end=\"00:02.000\" itunes:key=\"L1\">こんにちは</p>",
                "<p begin=\"00:01.000\" end=\"00:01.200\" itunes:key=\"L1a\">こ</p>"
                +"<p begin=\"00:01.200\" end=\"00:02.000\" itunes:key=\"L1b\">んにちは</p>")
            .replace("<p begin=\"00:03.000\" end=\"00:04.000\" itunes:key=\"L2\">世界です</p>",
                "<p begin=\"00:03.000\" end=\"00:03.200\" itunes:key=\"L2a\">世</p>"
                +"<p begin=\"00:03.200\" end=\"00:04.000\" itunes:key=\"L2b\">界です</p>")
            .replace("<p begin=\"00:05.000\" end=\"00:06.000\" itunes:key=\"L3\">さようなら</p>",
                "<p begin=\"00:05.000\" end=\"00:05.200\" itunes:key=\"L3a\">さ</p>"
                +"<p begin=\"00:05.200\" end=\"00:06.000\" itunes:key=\"L3b\">ようなら</p>");
        check(ContentLanguageExternalLyricsDocument.merge(split,"",null,"ja-Latn",sourceP).equals(split),
            "a sentence spanning adjacent native p keys never lends its entire reading to any constituent key");
        String background=BASE.replace("<tt xmlns=",
            "<tt xmlns:ttm=\"http://www.w3.org/ns/ttml#metadata\" xmlns=")
            .replace("<div>","<div><p begin=\"00:00.500\" end=\"00:00.900\" itunes:key=\"B1\" ttm:role=\"x-bg\">こんにちは</p>");
        String foreground=ContentLanguageExternalLyricsDocument.merge(background,"",null,"ja-Latn",sourceP);
        check(foreground.contains("<text for=\"L1\">")&&!hasReadingFor(foreground,"B1")
                &&body(foreground).equals(body(background)),
            "a standalone background-vocal p cannot inherit a same-text lead sentence reading");
        String mixedBackground=background.replace(">世界です</p>",
            ">世界です<span ttm:role=\"x-bg\">声</span></p>");
        String mixed=ContentLanguageExternalLyricsDocument.merge(mixedBackground,"",null,"ja-Latn",sourceP);
        check(!hasReadingFor(mixed,"L2")&&body(mixed).equals(body(mixedBackground)),
            "mixed lead/background word scopes are skipped without changing either vocal structure");
        String repeat=BASE.replace("</div></body>",
            "<p begin=\"00:07.000\" end=\"00:08.000\" itunes:key=\"R4\">こんにちは</p></div></body>");
        ContentLanguageExternalLyricsDocument.Material repeatedSource=new ContentLanguageExternalLyricsDocument.Material(
            ORIGINAL+"\n[00:07.00]こんにちは","",ROMA+"\n[00:07.00]konnichi wa");
        String repeatedPronunciation=ContentLanguageExternalLyricsDocument.merge(repeat,"",null,"ja-Latn",repeatedSource);
        check(repeatedPronunciation.contains("<text for=\"L1\">konnichiwa</text>")
                &&repeatedPronunciation.contains("<text for=\"R4\">konnichi wa</text>"),
            "repeated chorus occurrences use their own source row instead of copying the first identical phrase");
        ContentLanguageExternalLyricsDocument.Material shifted=new ContentLanguageExternalLyricsDocument.Material(
            "[00:31.00]こんにちは\n[00:33.00]世界です\n[00:35.00]さようなら","",
            "[00:41.00]konnichiwa\n[00:43.00]sekai desu\n[00:45.00]sayounara");
        String shiftedPronunciation=ContentLanguageExternalLyricsDocument.merge(wordApple,"",null,"ja-Latn",shifted);
        check(shiftedPronunciation.contains("begin=\"00:00:01.100\" end=\"00:00:01.900\">konnichiwa")
                &&body(shiftedPronunciation).equals(body(wordApple)),
            "independent recording-intro and source-auxiliary offsets preserve exact native word clocks");
        String dense=BASE.replace("begin=\"00:03.000\"","begin=\"00:01.200\"").replace("end=\"00:04.000\"","end=\"00:01.400\"");
        ContentLanguageExternalLyricsDocument.Material ambiguous=new ContentLanguageExternalLyricsDocument.Material(
            "[00:01.00]こんにちは\n[00:01.20]世界です\n[00:05.00]さようなら","",
            "[00:01.10]konnichiwa\n[00:01.10]sekai desu\n[00:05.00]sayounara");
        check(ContentLanguageExternalLyricsDocument.merge(dense,"",null,"ja-Latn",ambiguous).equals(dense),
            "ambiguous neighbouring pronunciation timestamps fail closed rather than binding the nearest row");
        String sameLanguageHead="<head><metadata><iTunesMetadata xmlns=\""+ContentLanguageExternalLyricsDocument.ITUNES
            +"\"><translations><translation xml:lang=\"zh-Hans\"><text for=\"L1\">旧翻译一</text></translation>"
            +"<translation xml:lang=\"zh-Hans\"><text for=\"L1\">旧翻译二</text></translation>"
            +"<translation xml:lang=\"en\"><text for=\"L1\">Original English</text></translation></translations>"
            +"<transliterations><transliteration xml:lang=\"ja-Latn\"><text for=\"L1\">old reading one</text></transliteration>"
            +"<transliteration xml:lang=\"ja-Latn\"><text for=\"L1\">old reading two</text></transliteration>"
            +"<transliteration xml:lang=\"ko-Latn\"><text for=\"L1\">other reading</text></transliteration>"
            +"</transliterations></iTunesMetadata></metadata></head>";
        String duplicateLanguages=BASE.replace("<head></head>",sameLanguageHead);
        String replaced=ContentLanguageExternalLyricsDocument.merge(duplicateLanguages,"zh-Hans",sourceT,"ja-Latn",sourceP);
        check(trackCount(replaced,"translation","zh-Hans")==1&&trackCount(replaced,"transliteration","ja-Latn")==1
                &&!replaced.contains("旧翻译")&&!replaced.contains("old reading"),
            "selecting an external source replaces every conflicting same-language sidecar instead of appending an ambiguous duplicate");
        check(trackCount(replaced,"translation","en")==1&&trackCount(replaced,"transliteration","ko-Latn")==1
                &&body(replaced).equals(body(duplicateLanguages)),
            "same-language source replacement preserves other languages and the exact original timeline/body");
        String officialWord=multiWordApple().replace("<head></head>",sameLanguageHead);
        String rejectedExternal=ContentLanguageExternalLyricsDocument.merge(officialWord,"zh-Hans",sourceT,"ja-Latn",sourceP);
        check(trackCount(rejectedExternal,"transliteration","ja-Latn")==2
                &&rejectedExternal.contains("old reading one")&&receiptRows(officialWord,false,sourceT,sourceP)==0,
            "a rejected external pronunciation neither deletes an existing official track nor reports external rows as written");
        String highPrecision=wordApple.replace("00:00:01.100","1.123456s").replace("00:00:01.900","1.987654s");
        String precise=ContentLanguageExternalLyricsDocument.merge(highPrecision,"",null,"ja-Latn",sourceP);
        check(precise.contains("begin=\"1.123456s\" end=\"1.987654s\">konnichiwa")
                &&body(precise).equals(body(highPrecision)),
            "native begin/end lexical precision is retained for the renderer's exact begin-clock lookup");
        ContentLanguageExternalLyricsDocument.Material shiftedOrdinal=new ContentLanguageExternalLyricsDocument.Material(
            ORIGINAL,"","[00:03.00]sekai desu\n[00:05.00]sayounara\n[00:07.00]extra reading");
        check(ContentLanguageExternalLyricsDocument.merge(BASE,"",null,"ja-Latn",shiftedOrdinal).equals(BASE),
            "a missing-first/additional-last auxiliary track cannot masquerade as an equally plausible ordinal clock offset");
        String qrcOriginal="[31000,1000]こ(31000,200)んにちは(31200,800)\n"
            +"[33000,1000]世界(33000,400)です(33400,600)\n"
            +"[35000,1000]さ(35000,200)ようなら(35200,800)";
        String qrcReading="[31000,1000]ko(31000,200)nni(31200,300)chiwa(31500,500)\n"
            +"[33000,1000]se(33000,200)kai(33200,200)desu(33400,600)\n"
            +"[35000,1000]sa(35000,200)you(35200,300)nara(35500,500)";
        ContentLanguageExternalLyricsDocument.Material qrcWords=new ContentLanguageExternalLyricsDocument.Material(
            qrcOriginal,"",qrcReading);
        String mappedWords=ContentLanguageExternalLyricsDocument.merge(multiWordApple(),"",null,"ja-Latn",qrcWords);
        check(mappedWords.contains("<text for=\"L1\"><span xmlns=\"http://www.w3.org/ns/ttml\" begin=\"00:00:01.000\" end=\"00:00:01.200\">ko</span>")
                &&mappedWords.contains("begin=\"00:00:01.200\" end=\"00:00:02.000\">nnichiwa</span>")
                &&receiptRows(multiWordApple(),false,null,qrcWords)==3,
            "proved QRC original character boundaries and exact romanization interval unions map each reading onto its native word");
        check(body(mappedWords).equals(body(multiWordApple()))&&!mappedWords.contains(">konnichiwa</span>"),
            "safe word pronunciation never places a whole sentence on the first word or changes original token boundaries");
        ContentLanguageExternalLyricsDocument.Material crossesCharacterBoundary=new ContentLanguageExternalLyricsDocument.Material(
            qrcOriginal.replace("こ(31000,200)んにちは(31200,800)","こんにちは(31000,1000)"),"",qrcReading);
        String blockedCharacter=ContentLanguageExternalLyricsDocument.merge(multiWordApple(),"",null,"ja-Latn",crossesCharacterBoundary);
        check(!hasReadingFor(blockedCharacter,"L1")&&receiptRows(multiWordApple(),false,null,crossesCharacterBoundary)==2,
            "a source original word spanning multiple native words cannot be split by character count to guess readings");
        ContentLanguageExternalLyricsDocument.Material crossesTimeBoundary=new ContentLanguageExternalLyricsDocument.Material(
            qrcOriginal,"",qrcReading.replace("ko(31000,200)nni(31200,300)chiwa(31500,500)","konnichiwa(31000,1000)"));
        String blockedInterval=ContentLanguageExternalLyricsDocument.merge(multiWordApple(),"",null,"ja-Latn",crossesTimeBoundary);
        check(!hasReadingFor(blockedInterval,"L1")&&receiptRows(multiWordApple(),false,null,crossesTimeBoundary)==2,
            "a phonetic source word spanning native-bound original intervals is skipped instead of sliced or attached to the first word");
        String repeatedNativeWords=multiWordApple().replace("</div></body>",
            "<p begin=\"00:07.000\" end=\"00:08.000\" itunes:key=\"R4\"><span begin=\"00:00:07.000\" end=\"00:00:07.200\">こ</span>"
            +"<span begin=\"00:00:07.200\" end=\"00:00:08.000\">んにちは</span></p></div></body>");
        ContentLanguageExternalLyricsDocument.Material repeatedQrc=new ContentLanguageExternalLyricsDocument.Material(
            qrcOriginal+"\n[37000,1000]こ(37000,200)んにちは(37200,800)","",
            qrcReading+"\n[37000,1000]ko(37000,200)nni(37200,300)chiwa(37500,500)");
        String repeatedMapped=ContentLanguageExternalLyricsDocument.merge(repeatedNativeWords,"",null,"ja-Latn",repeatedQrc);
        check(repeatedMapped.contains("<text for=\"R4\"><span xmlns=\"http://www.w3.org/ns/ttml\" begin=\"00:00:07.000\" end=\"00:00:07.200\">ko</span>")
                &&receiptRows(repeatedNativeWords,false,null,repeatedQrc)==4&&body(repeatedMapped).equals(body(repeatedNativeWords)),
            "repeated word-timed choruses are independently bound to their own source occurrence and native clocks");
        check(receiptRows(withUnmatched,false,null,sourceP)==3,
            "merge receipt counts real pronunciation content and excludes unmatched native keys");
        System.out.println("External lyric document normalization: "+checks+" assertions passed (synthetic XML, not native device parser)");
    }
}
