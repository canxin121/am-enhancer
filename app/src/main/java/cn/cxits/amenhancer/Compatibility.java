package cn.cxits.amenhancer;
/** Release metadata is evidence of prior testing, never a substitute for a runtime ABI probe. */
final class Compatibility {
    static final String VERSION="0.1.0";
    static final int MODULE_VERSION_CODE=4008;
    static boolean isKnown(String versionName,long versionCode){
        String name=versionName==null?"":versionName.trim();
        // Different distribution builds may use different versionCodes for the same release label.
        // A nonempty, unknown label must never pass just because its integer code happens to match.
        if(!name.isEmpty())return name.equals("6.5.3")||name.equals("6.5.2")||name.equals("5.1.1")||name.equals("4.9.7");
        return versionCode==1599L||versionCode==1586L||versionCode==1514L||versionCode==1464L;
    }
    static String matchBasis(String versionName,long versionCode){
        if(!isKnown(versionName,versionCode))return "unverified_version";
        return versionName==null||versionName.trim().isEmpty()?"versionCode":"versionName";
    }
    /** Unknown releases are eligible for a bounded, non-destructive structural probe.
     * A successful probe is NOT a claim that this release was physically validated. */
    static boolean shouldAutoProbe(String versionName,long versionCode){return true;}
    static String supportPolicy(String versionName,long versionCode){
        return isKnown(versionName,versionCode)?"known_release_abi_checked":"unverified_auto_probe";
    }
    private Compatibility(){}
}
