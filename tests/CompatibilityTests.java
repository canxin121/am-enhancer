package cn.cxits.amenhancer;
public final class CompatibilityTests {
    private static int n;
    private static void check(boolean b,String why){n++;if(!b)throw new AssertionError(why);}
    public static void main(String[] args){
        for(String name:new String[]{"4.9.7","5.1.1","6.5.2","6.5.3"}){
            for(long code:new long[]{1464,1514,1586,777777,99999999})check(Compatibility.isKnown(name,code),"Known release label must not depend on distribution code");
            check(Compatibility.isKnown("  "+name+"  ",1),"Whitespace-normalized version label");
            check("versionName".equals(Compatibility.matchBasis(name,1)),"Explicit version-name basis");
        }
        for(String name:new String[]{"7.0.0-beta","9.9.9","6.5.2-mod","6.5.20"}){
            check(!Compatibility.isKnown(name,1586),"Unknown nonempty name cannot borrow a trusted code");
            check("unverified_version".equals(Compatibility.matchBasis(name,1586)),"Unknown label basis");
        }
        for(long code:new long[]{1464,1514,1586,1599}){
            check(Compatibility.isKnown(null,code),"Missing version-name code fallback");
            check(Compatibility.isKnown("",code),"Empty version-name code fallback");
            check("versionCode".equals(Compatibility.matchBasis(null,code)),"Code fallback is visible");
        }
        check(!Compatibility.isKnown(null,777777),"Unknown nameless build not assumed compatible");
        check(!Compatibility.isKnown("",0),"No metadata is not compatibility");
        System.out.println("Compatibility policy: "+n+" assertions passed");
    }
}
