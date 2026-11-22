package cn.cxits.amenhancer;

public final class CompatibilityTests {
    private static int assertions;

    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        String[] retired = {"4.0.0", "4.9.7", "5.0.0", "5.1.1", "5.2.1", "6.5.0", "6.5.2", "6.5.4", "6.6.0"};
        long[] historicalCodes = {1239, 1464, 1490, 1514, 1545, 1580, 1586, 1599, 1614};
        for (int i = 0; i < retired.length; i++) {
            String version = retired[i];
            long code = historicalCodes[i];
            check(!Compatibility.isSupported(version), "Retired host skipped " + version);
            check(Compatibility.legacyWordAdapter(version, code) == null, "Retired binder removed " + version);
            check(Compatibility.OUTSIDE_RANGE.equals(Compatibility.supportPolicy(version, code)),
                "Retired host has a distinct diagnostic " + version);
        }
        for (String version : new String[] {null, "", "Apple Music", "7", "7.0", "7.0.0-beta", "v7.0.0"}) {
            check(!Compatibility.isSupported(version), "Unknown or earlier version skipped " + version);
            check("unsupported_version".equals(Compatibility.matchBasis(version, 1614)),
                "Code alone cannot grant compatibility " + version);
        }
        for (String version : new String[] {"6.5.3", "7.0.0", "7.0.1", "7.0.3", "7.12.0", "8.0.0", "10.0.0", " 7.0.0 "}) {
            check(Compatibility.isSupported(version), "Version within maintenance range " + version);
            check(Compatibility.PROBE.equals(Compatibility.supportPolicy(version, 999999)),
                "Alternate or new build remains eligible for probing " + version);
            check("versionName".equals(Compatibility.matchBasis(version, 999999)),
                "An unaudited build is identified by version name only " + version);
        }
        check("A".equals(Compatibility.legacyWordAdapter("6.5.3", 1599)), "Last 6.x word adapter");
        check(Compatibility.legacyWordAdapter("6.5.3", 1586) == null, "Alternate 6.5.3 build cannot borrow a binder");
        check(Compatibility.PROFILE.equals(Compatibility.supportPolicy("6.5.3", 1599)), "Last 6.x profile");
        for (AppleMusic7Release profile : AppleMusic7Release.values()) {
            check(Compatibility.isSupported(profile.version), "Every audited modern profile is in range " + profile);
            check(Compatibility.PROFILE.equals(Compatibility.supportPolicy(profile.version, profile.code)),
                "Exact profile available " + profile);
            check("versionName+versionCode".equals(Compatibility.matchBasis(profile.version, profile.code)),
                "Exact profile evidence recorded " + profile);
            check(Compatibility.PROBE.equals(Compatibility.supportPolicy("9.9.9", profile.code)),
                "Future version cannot borrow a profile by code " + profile);
        }
        System.out.println("Compatibility policy: " + assertions + " assertions passed");
    }
}
