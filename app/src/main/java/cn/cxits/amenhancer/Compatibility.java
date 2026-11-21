package cn.cxits.amenhancer;
/** Release metadata is evidence of prior testing, never a substitute for a runtime ABI probe. */
final class Compatibility {
    static final String VERSION="0.1.0";
    static final int MODULE_VERSION_CODE=4008;
    static boolean isKnown(String versionName,long versionCode){
        String name=versionName==null?"":versionName.trim();
        // Different distribution builds may use different versionCodes for the same release label.
        // A nonempty, unknown label must never pass just because its integer code happens to match.
        if(!name.isEmpty())return historicalLabel(name)||exactBuild(name,versionCode);
        return versionCode==1599L||versionCode==1586L||versionCode==1514L||versionCode==1464L;
    }
    private static boolean historicalLabel(String name){
        return name.equals("6.5.3")||name.equals("6.5.2")||name.equals("5.1.1")||name.equals("4.9.7");
    }
    private static boolean exactBuild(String name,long code){
        return AppleMusic7Release.match(name,code)!=null||legacyWordAdapter(name,code)!=null;
    }
    static String legacyWordAdapter(String version,long code){
        if(version==null)return null;
        switch(version){
            case "5.0.0":
                if(code==1490)return "x";
                return code==1494?"z":null;
            case "5.1.1": return code==1514?"x":null;
            case "5.2.0": return code==1541?"C":null;
            case "5.2.1": return code==1545?"z":null;
            case "6.5.0": return code==1580?"z":null;
            case "6.5.1": return code==1583?"A":null;
            case "6.5.2": return code==1586?"z":null;
            case "6.5.3": return code==1599?"A":null;
            default: return null;
        }
    }
    static String matchBasis(String versionName,long versionCode){
        if(!isKnown(versionName,versionCode))return "unverified_version";
        String name=versionName==null?"":versionName.trim();
        if(name.isEmpty())return "versionCode";
        return historicalLabel(name)?"versionName":"versionName+versionCode";
    }
    /** Unknown releases are eligible for a bounded, non-destructive structural probe.
     * A successful probe is NOT a claim that this release was physically validated. */
    static boolean shouldAutoProbe(String versionName,long versionCode){return true;}
    static String supportPolicy(String versionName,long versionCode){
        return isKnown(versionName,versionCode)?"known_release_abi_checked":"unverified_auto_probe";
    }
    private Compatibility(){}
}
