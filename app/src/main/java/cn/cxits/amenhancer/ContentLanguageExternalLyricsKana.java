package cn.cxits.amenhancer;

import java.text.Normalizer;
import java.util.*;

/** Conservative Japanese reading boundary proof. It never generates readings
 * for kanji: external letters are consumed exactly once, and only a unique
 * kana-anchored partition can be projected to the unchanged native word clocks.
 * An unresolved kanji run spanning native words is left unannotated. */
final class ContentLanguageExternalLyricsKana {
    private ContentLanguageExternalLyricsKana(){}
    private static final Map<String,String[]> KANA=new HashMap<>();
    static {
        row("あいうえお","a i u e o");row("かきくけこ","ka ki ku ke ko");row("がぎぐげご","ga gi gu ge go");
        row("さしすせそ","sa shi su se so");row("ざじずぜぞ","za ji zu ze zo");row("たちつてと","ta chi tsu te to");
        row("だぢづでど","da ji zu de do");row("なにぬねの","na ni nu ne no");row("はひふへほ","ha hi fu he ho");
        row("ばびぶべぼ","ba bi bu be bo");row("ぱぴぷぺぽ","pa pi pu pe po");row("まみむめも","ma mi mu me mo");
        row("やゆよ","ya yu yo");row("らりるれろ","ra ri ru re ro");row("わをん","wa wo n");
        row("ぁぃぅぇぉゃゅょゎゐゑゔ","a i u e o ya yu yo wa wi we vu");
        put("し","shi","si");put("ち","chi","ti");put("つ","tsu","tu");put("ふ","fu","hu");
        put("じ","ji","zi");put("ぢ","ji","di");put("づ","zu","du");put("を","wo","o");
        put("は","ha","wa");put("へ","he","e");put("ん","n","m");
        String[] stems={"き:k","ぎ:g","し:sh","じ:j","ち:ch","に:n","ひ:h","び:b","ぴ:p","み:m","り:r"};
        for(String stem:stems){String[] p=stem.split(":");
            for(String tail:new String[]{"ゃ:a","ゅ:u","ょ:o"}){String[] t=tail.split(":");
                String consonant=p[1],normal=consonant+(consonant.length()==1&&!consonant.equals("j")?"y":"")+t[1];
                put(p[0]+t[0],normal);
            }
        }
        put("しゃ","sha","sya");put("しゅ","shu","syu");put("しょ","sho","syo");
        put("ちゃ","cha","tya","cya");put("ちゅ","chu","tyu","cyu");put("ちょ","cho","tyo","cyo");
        put("じゃ","ja","jya","zya");put("じゅ","ju","jyu","zyu");put("じょ","jo","jyo","zyo");
        String[] foreign={"ふぁ:fa","ふぃ:fi","ふぇ:fe","ふぉ:fo","ゔぁ:va","ゔぃ:vi","ゔぇ:ve","ゔぉ:vo",
            "てぃ:ti","でぃ:di","とぅ:tu","どぅ:du","しぇ:she","じぇ:je","ちぇ:che","いぇ:ye",
            "うぃ:wi","うぇ:we","うぉ:wo","つぁ:tsa","つぃ:tsi","つぇ:tse","つぉ:tso"};
        for(String value:foreign){String[] p=value.split(":");put(p[0],p[1]);}
    }
    private static void row(String kana,String values){String[] all=values.split(" ");
        if(kana.length()!=all.length)throw new AssertionError("Kana table shape");
        for(int i=0;i<all.length;i++)put(kana.substring(i,i+1),all[i]);
    }
    private static void put(String kana,String...readings){KANA.put(kana,readings);}
    private static String hiragana(String value){StringBuilder b=new StringBuilder();
        for(int i=0;i<value.length();i++){char c=value.charAt(i);b.append(c>=0x30a1&&c<=0x30f6?(char)(c-0x60):c);}return b.toString();}
    private static boolean han(int point){return Character.UnicodeScript.of(point)==Character.UnicodeScript.HAN;}
    private static final class Unit {
        final int first,last;final String[] readings;
        Unit(int first,int last,String[] readings){this.first=first;this.last=last;this.readings=readings;}
    }
    private static final class Reading {
        final String text,letters;final int[] offsets;final boolean[] boundaries;final int tokenCount;
        Reading(String input,List<ContentLanguageExternalLyricsWords.Word> timed){
            text=Normalizer.normalize(input,Normalizer.Form.NFKC);
            StringBuilder value=new StringBuilder();List<Integer> positions=new ArrayList<>();
            List<Integer> ends=new ArrayList<>();int tokens=0;boolean inToken=false;
            for(int i=0;i<text.length();i++){
                char c=Character.toLowerCase(text.charAt(i));
                if(c>='a'&&c<='z'){if(!inToken)tokens++;inToken=true;value.append(c);positions.add(i);}
                else if(Character.isWhitespace(c)||Character.isSpaceChar(c)||c=='\''||c=='-'||".,!?".indexOf(c)>=0){
                    if(inToken)ends.add(value.length());inToken=false;
                }else throw new IllegalArgumentException("Unsupported external phonetic alphabet");
            }
            letters=value.toString();offsets=new int[positions.size()];
            for(int i=0;i<offsets.length;i++)offsets[i]=positions.get(i);
            boundaries=new boolean[letters.length()+1];boundaries[0]=boundaries[letters.length()]=true;
            for(int end:ends)boundaries[end]=true;
            if(timed!=null&&!timed.isEmpty()){
                int length=0;StringBuilder joined=new StringBuilder();
                for(ContentLanguageExternalLyricsWords.Word word:timed){
                    String clean=word.text.toLowerCase(Locale.ROOT).replaceAll("[^a-z]","");
                    joined.append(clean);length+=clean.length();if(length<=letters.length())boundaries[length]=true;
                }
                if(!letters.equals(joined.toString()))throw new IllegalArgumentException("Reading evidence mismatch");
                tokens=Math.max(tokens,timed.size());
            }
            tokenCount=tokens;
        }
        String slice(int begin,int end){return text.substring(offsets[begin],offsets[end-1]+1).trim();}
    }
    private static List<Unit> units(List<ContentLanguageExternalLyricsWords.Word> words){
        StringBuilder joined=new StringBuilder();List<Integer> owners=new ArrayList<>();
        for(int w=0;w<words.size();w++){
            String text=hiragana(ContentLanguageExternalLyricsDocument.normalized(words.get(w).text));
            if(text.isEmpty())return Collections.emptyList();joined.append(text);
            for(int i=0;i<text.length();i++)owners.add(w);
        }
        String text=joined.toString();List<Unit> result=new ArrayList<>();
        for(int i=0;i<text.length();){
            int point=text.codePointAt(i),end=i+Character.charCount(point);String[] readings;
            if(han(point)){
                while(end<text.length()&&han(text.codePointAt(end)))end+=Character.charCount(text.codePointAt(end));
                readings=null;
            }else if(point=='っ'){
                if(end>=text.length())return Collections.emptyList();
                String[] next=KANA.get(text.substring(end,end+1));if(next==null)return Collections.emptyList();
                Set<String> initial=new LinkedHashSet<>();
                for(String r:next){char c=r.charAt(0);if("aeioun".indexOf(c)>=0)return Collections.emptyList();
                    initial.add(String.valueOf(c));if(r.startsWith("ch"))initial.add("t");}
                readings=initial.toArray(new String[0]);
            }else if(point=='ー'){
                if(result.isEmpty()||result.get(result.size()-1).readings==null)return Collections.emptyList();
                Set<String> vowels=new LinkedHashSet<>();
                for(String r:result.get(result.size()-1).readings){char c=r.charAt(r.length()-1);
                    if("aeiou".indexOf(c)<0)return Collections.emptyList();vowels.add(String.valueOf(c));
                    if(c=='o')vowels.add("u");}
                readings=vowels.toArray(new String[0]);
            }else if(point>='a'&&point<='z')readings=new String[]{String.valueOf((char)point)};
            else{
                String pair=end<text.length()?text.substring(i,end+1):"";
                readings=KANA.get(pair);
                if(readings!=null)end++;else readings=KANA.get(text.substring(i,end));
                if(readings==null)return Collections.emptyList();
            }
            result.add(new Unit(owners.get(i),owners.get(end-1),readings));i=end;
            if(result.size()>256)return Collections.emptyList();
        }
        return result;
    }
    static List<ContentLanguageExternalLyricsWords.Word> align(String original,String pronunciation,
            List<ContentLanguageExternalLyricsWords.Word> nativeWords,
            List<ContentLanguageExternalLyricsWords.Word> timedReadings){
        if(nativeWords==null||nativeWords.size()<2||nativeWords.size()>256||pronunciation==null)return Collections.emptyList();
        StringBuilder joined=new StringBuilder();long last=-1;
        for(ContentLanguageExternalLyricsWords.Word word:nativeWords){
            if(word.begin<last||word.end<=word.begin)return Collections.emptyList();last=word.end;joined.append(word.text);}
        if(!ContentLanguageExternalLyricsDocument.normalized(original).equals(
                ContentLanguageExternalLyricsDocument.normalized(joined.toString())))return Collections.emptyList();
        final Reading reading;try{reading=new Reading(pronunciation,timedReadings);}catch(IllegalArgumentException invalid){return Collections.emptyList();}
        if(reading.tokenCount<3||reading.letters.length()>1024||reading.letters.isEmpty())return Collections.emptyList();
        List<Unit> units=units(nativeWords);int anchors=0;
        for(Unit unit:units)if(unit.readings!=null)anchors++;
        if(units.isEmpty()||anchors<3)return Collections.emptyList();
        int n=units.size(),m=reading.letters.length();byte[][] ways=new byte[n+1][m+1];
        int[][] previous=new int[n+1][m+1];for(int[] row:previous)Arrays.fill(row,-1);ways[0][0]=1;
        for(int i=0;i<n;i++)for(int at=0;at<m;at++)if(ways[i][at]>0){
            Unit unit=units.get(i);Set<Integer> ends=new LinkedHashSet<>();
            if(unit.readings==null){
                if(!reading.boundaries[at])continue;
                for(int end=at+1;end<=Math.min(m,at+128);end++)if(reading.boundaries[end])ends.add(end);
            }else for(String value:unit.readings)if(reading.letters.startsWith(value,at))ends.add(at+value.length());
            for(int end:ends){int count=ways[i+1][end]+ways[i][at];
                previous[i+1][end]=count==1?at:-1;ways[i+1][end]=(byte)Math.min(2,count);}
        }
        if(ways[n][m]!=1)return Collections.emptyList();
        int[] starts=new int[nativeWords.size()],ends=new int[nativeWords.size()];boolean[] unresolved=new boolean[nativeWords.size()];
        Arrays.fill(starts,-1);int end=m;
        for(int i=n;i>0;i--){int begin=previous[i][end];if(begin<0)return Collections.emptyList();Unit unit=units.get(i-1);
            if(unit.first!=unit.last){for(int j=unit.first;j<=unit.last;j++)unresolved[j]=true;}
            else {int w=unit.first;starts[w]=begin;ends[w]=Math.max(ends[w],end);}end=begin;}
        List<ContentLanguageExternalLyricsWords.Word> result=new ArrayList<>();int mapped=0;
        for(int w=0;w<nativeWords.size();w++){
            String value=!unresolved[w]&&starts[w]>=0&&ends[w]>starts[w]?reading.slice(starts[w],ends[w]):"";
            if(!value.isEmpty())mapped++;
            ContentLanguageExternalLyricsWords.Word word=nativeWords.get(w);
            result.add(new ContentLanguageExternalLyricsWords.Word(value,word.begin,word.end));
        }
        return mapped>=2?Collections.unmodifiableList(result):Collections.emptyList();
    }
}
