package cn.cxits.amenhancer;

import java.util.regex.Pattern;

/** Host version scope and the availability of an audited build profile. */
final class Compatibility {
    static final String VERSION="0.1.0";
    static final int MODULE_VERSION_CODE=4008;
    static final String LAST_SIX = "6.5.3";
    static final long LAST_SIX_CODE = 1599;
    static final String OUTSIDE_RANGE = "outside_maintenance_range";
    static final String PROFILE = "known_abi_profile";
    static final String PROBE = "unverified_auto_probe";

    private static final Pattern MODERN_RELEASE =
        Pattern.compile("(?:[7-9]|[1-9][0-9]+)\\.[0-9]+\\.[0-9]+");

    private Compatibility() {}

    static boolean isLegacy(String version) {
        return version != null && LAST_SIX.equals(version.trim());
    }

    static boolean isSupported(String version) {
        return isLegacy(version) || (version != null && MODERN_RELEASE.matcher(version.trim()).matches());
    }

    static String legacyWordAdapter(String version, long code) {
        return isLegacy(version) && code == LAST_SIX_CODE ? "A" : null;
    }

    private static boolean hasProfile(String version, long code) {
        return (isLegacy(version) && code == LAST_SIX_CODE) || AppleMusic7Release.match(version, code) != null;
    }

    static String matchBasis(String version, long code) {
        if (!isSupported(version)) return "unsupported_version";
        return hasProfile(version, code) ? "versionName+versionCode" : "versionName";
    }

    static String supportPolicy(String version, long code) {
        if (!isSupported(version)) return OUTSIDE_RANGE;
        return hasProfile(version, code) ? PROFILE : PROBE;
    }
}
