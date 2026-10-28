package cn.cxits.amenhancer;

import java.util.*;

/** Pure, deliberately conservative decisions shared by the host adapter and regression tests. */
final class ContentLanguageSourcePolicy {
    private ContentLanguageSourcePolicy() {}

    static String negotiate(String requested, Collection<String> supported) {
        String desired = tag(requested);
        if (desired.isEmpty() || supported == null) return "";
        LinkedHashSet<String> tags = new LinkedHashSet<>();
        for (String candidate : supported) { String normalized = tag(candidate); if (!normalized.isEmpty()) tags.add(normalized); }
        if (tags.contains(desired)) return desired;
        Locale wanted = Locale.forLanguageTag(desired);
        // A storefront's bare language is a valid reduction (ja-JP -> ja). Do not choose
        // another region, and never drop a requested script (Hans versus Hant).
        for (String candidate : tags) {
            Locale available = Locale.forLanguageTag(candidate);
            if (wanted.getLanguage().equals(available.getLanguage())
                && wanted.getScript().equals(available.getScript())
                && available.getCountry().isEmpty() && available.getVariant().isEmpty()) return candidate;
        }
        // Script-specific preference can use a region-specific declaration only when it
        // retains the same script, the preference itself has no region, and it is unique.
        String found = "";
        if (!wanted.getScript().isEmpty() && wanted.getCountry().isEmpty()) {
            for (String candidate : tags) {
                Locale available = Locale.forLanguageTag(candidate);
                if (wanted.getLanguage().equals(available.getLanguage()) && wanted.getScript().equals(available.getScript())) {
                    if (!found.isEmpty()) return "";
                    found = candidate;
                }
            }
        }
        return found;
    }

    static String tag(String raw) {
        if (raw == null || !raw.matches("[A-Za-z]{2,3}(?:-[A-Za-z0-9]{2,8}){0,3}")) return "";
        String tag = Locale.forLanguageTag(raw).toLanguageTag();
        return "und".equals(tag) ? "" : tag;
    }

    static boolean baselineMatches(String title, String artist, String album, String officialTitle, String officialArtist, String officialAlbum) {
        return title != null && !title.isEmpty() && title.equals(officialTitle)
            && (artist == null || artist.isEmpty() || artist.equals(officialArtist))
            && (album == null || album.isEmpty() || album.equals(officialAlbum));
    }

    static boolean catalogId(String value) { return value != null && value.matches("[1-9][0-9]{0,19}"); }

    static boolean explicitSubscription(int nativeEndpoint,long nativeCatalogId,String modelCatalogId) {
        // PlaybackEndpointType.SUBSCRIPTION is 3. The native converter also falls back
        // from UNKNOWN to 3, so callers must supply the raw native endpoint selector.
        return nativeEndpoint==3 && nativeCatalogId>0 && Long.toString(nativeCatalogId).equals(modelCatalogId);
    }

    static final class Cursor {
        final int offset, cloud, downloads;
        final boolean fresh;
        Cursor(String encoded) {
            fresh = encoded == null || encoded.isEmpty();
            if (fresh) { offset=0; cloud=0; downloads=0; return; }
            String[] parts=encoded.split(":",-1);
            if(parts.length!=3) throw new IllegalArgumentException("Invalid inventory checkpoint");
            offset=Integer.parseInt(parts[0]); cloud=Integer.parseInt(parts[1]); downloads=Integer.parseInt(parts[2]);
            if(offset<0 || offset>10000000) throw new IllegalArgumentException("Invalid inventory offset");
        }
        boolean matches(int currentCloud, int currentDownloads) { return fresh || (cloud==currentCloud && downloads==currentDownloads); }
        static String next(int offset, int cloud, int downloads) {
            if(offset<0 || offset>10000000) throw new IllegalArgumentException("Inventory limit exceeded");
            return offset+":"+cloud+":"+downloads;
        }
    }
}
