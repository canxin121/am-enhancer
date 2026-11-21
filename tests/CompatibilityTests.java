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
        for(String version:new String[]{"4.9.8","5.0.0","5.2.0","6.0.0","6.5.4","6.6.0","7.0.0","7.1.1","8.0.0","9.9.9","6.5.2-mod",""}){
            check(Compatibility.shouldAutoProbe(version,0),"New release may safely attempt a structural probe");
            check("unverified_auto_probe".equals(Compatibility.supportPolicy(version,0)),"Unknown release is never reported as validated");
        }
        for(String version:new String[]{"4.9.7","5.1.1","6.5.2","6.5.3"}){
            check("known_release_abi_checked".equals(Compatibility.supportPolicy(version,777777)),"Known release still needs a runtime ABI check");
        }
        String[] exactNames={"5.0.0","5.0.0","5.2.0","5.2.1","6.5.0","6.5.1","7.0.0","7.0.1"};
        long[] exactCodes={1490,1494,1541,1545,1580,1583,1614,1622};
        for(int i=0;i<exactNames.length;i++){
            String name=exactNames[i];long code=exactCodes[i];
            check("known_release_abi_checked".equals(Compatibility.supportPolicy(name,code)),"Audited build has release metadata evidence");
            check("versionName+versionCode".equals(Compatibility.matchBasis(name,code)),"Exact version and code basis is visible");
            check(!Compatibility.isKnown(name,999999),"An alternate code still needs its own version evidence");
            check(Compatibility.shouldAutoProbe(name,999999),"An alternate code remains eligible for the runtime probe");
        }
        check(Compatibility.shouldAutoProbe(null,0),"Absent version metadata is not an automatic hard rejection");
        check(!Compatibility.isKnown(null,777777),"Unknown nameless build not assumed compatible");
        check(!Compatibility.isKnown("",0),"No metadata is not compatibility");
        System.out.println("Compatibility policy: "+n+" assertions passed");
    }
}
