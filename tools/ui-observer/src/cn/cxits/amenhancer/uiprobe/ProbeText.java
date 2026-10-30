package cn.cxits.amenhancer.uiprobe;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;

/** No raw text, salt or identifiers leave this process. */
final class ProbeText {
    static final int MAX_TEXT_UNITS = 4096;
    private final byte[] salt = new byte[32];
    ProbeText() { new SecureRandom().nextBytes(salt); }
    static final class Value {
        final int chars, cjk;
        final boolean truncated;
        final String hash;
        Value(int chars, int cjk, boolean truncated, String hash) {
            this.chars=chars; this.cjk=cjk; this.truncated=truncated; this.hash=hash;
        }
    }
    Value measure(CharSequence raw) {
        if(raw==null) raw="";
        int full=raw.length(), limit=Math.min(full, MAX_TEXT_UNITS);
        if(limit<full && limit>0 && Character.isHighSurrogate(raw.charAt(limit-1))) limit--;
        String bounded=raw.subSequence(0,limit).toString();
        int chars=0,cjk=0;
        for(int i=0;i<bounded.length();) {
            int point=bounded.codePointAt(i); i+=Character.charCount(point); chars++;
            if(Character.UnicodeScript.of(point)==Character.UnicodeScript.HAN) cjk++;
        }
        return new Value(chars,cjk,limit<full,hash("text:"+full,bounded));
    }
    String hash(String domain, String value) {
        try {
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            digest.update(salt); digest.update((byte)0);
            digest.update(domain.getBytes(StandardCharsets.UTF_8)); digest.update((byte)0);
            byte[] result=digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder out=new StringBuilder(24);
            for(int i=0;i<12;i++) out.append(Character.forDigit((result[i]>>>4)&15,16)).append(Character.forDigit(result[i]&15,16));
            return out.toString();
        } catch(Exception failure) { throw new IllegalStateException("Hash unavailable"); }
    }
    static boolean validId(String id) {
        return id!=null && id.matches("com\\.apple\\.android\\.music:id/[a-z][a-z0-9_]{0,95}");
    }
    static boolean excluded(String id) {
        if(id==null) return false;
        String name=id.substring(id.lastIndexOf('/')+1);
        return name.contains("player") || name.contains("now_playing") || name.contains("nowplaying")
            || name.contains("current_song") || name.contains("current_track");
    }
    // Discovery reads no text: a named queue/history list may sit below a player
    // sheet. Within an explicitly allowed list, player subtrees stay excluded.
    static boolean canTraverse(String id, boolean discovering) {
        return discovering || !excluded(id);
    }
    static String safeId(String id) {
        if(id==null || id.isEmpty()) return "";
        if(!validId(id)) return "redacted_resource";
        String name=id.substring(id.lastIndexOf('/')+1);
        if(name.startsWith("recently_added_")) return "com.apple.android.music:id/recently_added";
        if(name.matches(".*[0-9]{5,}.*")) return "redacted_resource";
        return id;
    }
}
