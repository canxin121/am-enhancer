package cn.cxits.amenhancer;
import java.util.*;
/** Exact external letters + unique kana anchors; no device-rendering claims. */
public final class ContentLanguageExternalLyricsKanaTests {
    private static int checks;
    private static void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
    private static List<ContentLanguageExternalLyricsWords.Word> words(String...parts){
        List<ContentLanguageExternalLyricsWords.Word> out=new ArrayList<>();
        for(int i=0;i<parts.length;i++)out.add(new ContentLanguageExternalLyricsWords.Word(parts[i],1000+i*400,1400+i*400));
        return out;
    }
    private static List<ContentLanguageExternalLyricsWords.Word> align(String reading,String...parts){
        return ContentLanguageExternalLyricsKana.align(String.join("",parts),reading,words(parts),Collections.emptyList());
    }
    public static void main(String[] args){
        List<ContentLanguageExternalLyricsWords.Word> a=align("ne ko ga wa ra tte i ru","猫","が","笑","っ","て","い","る");
        check(a.size()==7,"unique kana anchors resolve external readings without source word clocks");
        check(a.get(0).text.equals("ne ko")&&a.get(2).text.equals("wa ra")&&a.get(3).text.equals("t")
            &&a.get(4).text.equals("te"),"kanji uses only the uniquely bounded external text, not generated readings");
        for(int i=0;i<a.size();i++)check(a.get(i).begin==1000+i*400&&a.get(i).end==1400+i*400,"native clocks are unchanged");
        a=align("ha ji me te no ru u bu ru wa","初","め","て","の","ル","ー","ブ","ル","は");
        check(a.size()==9&&a.get(0).text.equals("ha ji")&&a.get(8).text.equals("wa"),
            "a complete external sentence is split at proved kana boundaries rather than attached to its first character");
        check(a.stream().noneMatch(w->w.text.equals("ha ji me te no ru u bu ru wa")),"no word receives the complete sentence");
        a=align("ta i yo u ga no bo ru","太","陽","が","の","ぼ","る");
        check(a.size()==6&&a.get(0).text.isEmpty()&&a.get(1).text.isEmpty()&&a.get(2).text.equals("ga"),
            "an unresolved kanji run crossing native words stays unannotated instead of guessed by character count");
        check(align("konnichiwa","こ","んにちは").isEmpty(),"a lone whole-line token is not evidence for native word boundaries");
        check(align("ko n ni chi wa","さ","よ","う","な","ら").isEmpty(),"different kana text cannot borrow a plausible reading");
        check(align("ko n ni chi wa","こ","ん","に","ち","は").size()==5,"exact kana-only syllables map safely");
        check(align("a b c d","山","川","森").isEmpty(),"no phonetic anchors means no fabricated kanji segmentation");
        check(align("kya ku ga ki ta","き","ゃ","く","が","き","た").get(0).text.isEmpty(),
            "a contracted kana sound spanning native words cannot be sliced into fake sub-syllables");
        List<ContentLanguageExternalLyricsWords.Word> duplicate=words("こ","ん","に","ち","は");
        duplicate.set(1,new ContentLanguageExternalLyricsWords.Word("ん",1000,1800));
        check(ContentLanguageExternalLyricsKana.align("こんにちは","ko n ni chi wa",duplicate,Collections.emptyList()).isEmpty(),
            "overlapping original word clocks remain invalid");
        check(ContentLanguageExternalLyricsKana.align("ちがう","ko n ni chi wa",words("こ","ん","に","ち","は"),Collections.emptyList()).isEmpty(),
            "full original text must still match exactly before any phonetic alignment");
        check(align("ko n <bad> ni chi wa","こ","ん","に","ち","は").isEmpty(),"unexpected phonetic markup fails closed");
        // Two different unknown spans can consume the same anchor at different
        // positions. Never pick whichever partition happened to be visited first.
        check(align("a ka na ka na ka na ka na","山","か","な","川","か","な").isEmpty(),
            "multiple valid phonetic partitions are rejected, not greedily selected");
        System.out.println("External pronunciation kana proof: "+checks+" assertions passed (synthetic text/time boundaries only)");
    }
}
