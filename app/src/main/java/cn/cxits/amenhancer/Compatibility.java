package cn.cxits.amenhancer;
/** Version labels identify the adapter; the live AudioSink ABI is still validated before takeover. */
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
    private Compatibility(){}
}
