package cn.cxits.amenhancer;

import java.nio.file.*;
import java.nio.charset.StandardCharsets;

/** Diagnostics report counts only; never print, log or commit lyric text. */
public final class ContentLanguageExternalLyricsLiveProbe {
    public static void main(String[] args)throws Exception {
        for(String file:args){
            String encoded=new String(Files.readAllBytes(Paths.get(file)),StandardCharsets.UTF_8).trim();
            String decoded=ContentLanguageExternalLyricsProvider.decodeQQ(encoded);
            int rows=ContentLanguageExternalLyricsDocument.lines(decoded).size();
            java.util.regex.Matcher tags=java.util.regex.Pattern.compile("<([A-Za-z][A-Za-z0-9_]*)\\b").matcher(decoded);
            java.util.List<String> tagNames=new java.util.ArrayList<>();
            while(tags.find()&&tagNames.size()<6)tagNames.add(tags.group(1));
            java.util.regex.Matcher qrc=java.util.regex.Pattern.compile("\\[\\d{1,9},\\d{1,9}\\]").matcher(decoded);
            java.util.regex.Matcher lrc=java.util.regex.Pattern.compile("\\[\\d{1,3}:\\d{2}").matcher(decoded);
            int qrcCount=0,lrcCount=0;while(qrc.find())qrcCount++;while(lrc.find())lrcCount++;
            System.out.println("QQ xml_tag_names="+tagNames+" qrc_time_tokens="+qrcCount+" lrc_time_tokens="+lrcCount);
            System.out.println("QQ decoded input_bytes="+encoded.length()+" output_chars="+decoded.length()
                +" timed_lines="+rows);
            if(rows<3)throw new AssertionError("Real QQ encrypted lyric material was not decoded into aligned lines");
        }
    }
}
