package org.research.amhifi;
import java.util.regex.Pattern;
/** Bounded text scrubbing. Logs never intentionally include audio, song titles, accounts or credentials. */
final class LogPrivacy {
    private static final Pattern URL=Pattern.compile("(?i)https?://[^\\s\\\"<>]+|content://[^\\s\\\"<>]+");
    private static final Pattern EMAIL=Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern SECRET=Pattern.compile("(?i)((?:authorization|cookie|set-cookie|access[_-]?token|refresh[_-]?token|id[_-]?token|password|passwd|secret|api[_-]?key|serial(?:number)?|android[_-]?id|imei)\\s*[=:]\\s*)(?:Bearer\\s+)?[^\\s,;\\\"}]+");
    private static final Pattern QUOTED_SECRET=Pattern.compile("(?i)([\"']?(?:authorization|cookie|set-cookie|access[_-]?token|refresh[_-]?token|id[_-]?token|password|passwd|secret|api[_-]?key|serial(?:number)?|android[_-]?id|imei)[\"']?\\s*[:=]\\s*)([\"'])([^\"'\\r\\n]{0,4096})\\2");
    private static final Pattern HEADER_SECRET=Pattern.compile("(?i)((?:authorization|cookie|set-cookie)\\s*[:=]\\s*)[^\\r\\n]+");
    private static final Pattern BEARER=Pattern.compile("(?i)Bearer\\s+[A-Za-z0-9._~+/=-]+");
    private static final Pattern PATH=Pattern.compile("/(?:data/(?:user|data|app)|storage/emulated|sdcard)/[^\\s\\\"<>]+");
    private static final Pattern CONTROLS=Pattern.compile("[\\x00-\\x08\\x0b\\x0c\\x0e-\\x1f]");
    private LogPrivacy(){}
    static String clean(String raw,int maximum){
        if(raw==null)return "";
        String text=raw.substring(0,Math.min(raw.length(),16384));
        text=URL.matcher(text).replaceAll("[url]");text=EMAIL.matcher(text).replaceAll("[account]");
        text=QUOTED_SECRET.matcher(text).replaceAll("$1$2[redacted]$2");text=HEADER_SECRET.matcher(text).replaceAll("$1[redacted]");text=SECRET.matcher(text).replaceAll("$1[redacted]");text=BEARER.matcher(text).replaceAll("Bearer [redacted]");
        text=PATH.matcher(text).replaceAll("[private-path]");text=CONTROLS.matcher(text).replaceAll("?");
        return text.length()>maximum?text.substring(0,maximum)+" [truncated]":text;
    }
    static String event(String value){String s=value==null?"UNKNOWN":value.replaceAll("[^A-Za-z0-9_.-]","_");return s.substring(0,Math.min(s.length(),64));}
}
