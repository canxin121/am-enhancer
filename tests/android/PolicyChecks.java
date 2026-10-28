package cn.cxits.amenhancer.tests;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.os.*;
import java.io.*;
import java.lang.reflect.*;
import java.security.MessageDigest;

/** Emulator-only checks. Synthetic packages are intentionally not Apple and do not play media. */
public final class PolicyChecks extends Instrumentation {
    Bundle args;int n;StringBuilder report=new StringBuilder();
    public void onCreate(Bundle b){super.onCreate(b);args=b;start();}
    void check(boolean b,String s){if(!b)throw new AssertionError(s);n++;report.append("PASS ").append(s).append('\n');}
    Object invoke(String clazz,String method,Class<?>[] signature,Object... values)throws Throwable{
        Class<?> c=Class.forName("cn.cxits.amenhancer."+clazz,false,getTargetContext().getClassLoader());
        Method m=c.getDeclaredMethod(method,signature);m.setAccessible(true);
        try{return m.invoke(null,values);}catch(InvocationTargetException e){throw e.getCause();}
    }
    public void onStart(){
        Bundle result=new Bundle();Context c=getTargetContext();SharedPreferences prefs=c.getSharedPreferences("hifi_v2",Context.MODE_PRIVATE);
        boolean previous=prefs.getBoolean("compatibleOptIn",false);
        try{
            String scenario=args.getString("scenario","absent");
            Bundle state=c.getContentResolver().call(android.net.Uri.parse("content://cn.cxits.amenhancer.config/control"),"read",null,null);
            check(state!=null,"module provider responds");
            check("not_pinned".equals(state.getString("hostSignaturePolicy")),"runtime reports no host certificate pinning");
            check(!state.containsKey("appleSignerValid"),"no misleading signature-valid status remains");
            check(!state.getBoolean("armed"),"policy tests do not arm audio output");
            check(!((Boolean)invoke("HostApp","ownsCallingUid",new Class<?>[]{Context.class,int.class},c,2000)),"shell UID never becomes the installed host");
            prefs.edit().putBoolean("compatibleOptIn",false).commit();
            if(scenario.equals("absent")){
                check(!state.getBoolean("appleInstalled"),"uninstalled host reported as absent");
                Throwable error=null;try{invoke("ConnectionActions","validateApple",new Class<?>[]{Context.class},c);}catch(Throwable t){error=t;}
                check(error instanceof IllegalStateException,"absence returns an explicit installation error");
                check(error.getMessage().contains("未检测到 Apple Music")&&!error.getMessage().contains("签名"),"absence is not misreported as certificate mismatch");
            }else{
                PackageInfo app=(PackageInfo)invoke("HostApp","requireInstalled",new Class<?>[]{Context.class},c);
                check(app.packageName.equals("com.apple.android.music"),"exact host package required");
                check(state.getBoolean("appleInstalled"),"installed host is visible");
                int uid=c.getPackageManager().getPackageUid(app.packageName,0);
                check((Boolean)invoke("HostApp","ownsCallingUid",new Class<?>[]{Context.class,int.class},c,uid),"actual installed UID accepted");
                // The fixture has a deliberately independent certificate, checked only by the test.
                PackageInfo signed=c.getPackageManager().getPackageInfo(app.packageName,PackageManager.GET_SIGNING_CERTIFICATES);
                byte[] digest=MessageDigest.getInstance("SHA-256").digest(signed.signingInfo.getApkContentsSigners()[0].toByteArray());
                StringBuilder h=new StringBuilder();for(byte b:digest)h.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
                check(!h.toString().equals("88ba590ec2e1ea33c4458daf59489faee2cef297a9b4071e18cf82ef531100aa"),"fixture is not signed by the previous Apple certificate");
                check(!h.toString().equals("e2cacbdede8e2c75899f132ca7232f1d38e86258cdc1a4121f0e7a5a399743c5"),"fixture is not signed with the module certificate");
                if(scenario.equals("known")){
                    check(app.versionName.equals("6.5.2")&&app.getLongVersionCode()==777777,"same release label with alternate build code installed");
                    invoke("ConnectionActions","validateApple",new Class<?>[]{Context.class},c);check(true,"setup accepts different certificate and alternate build code");
                    invoke("HostApp","requireCompatible",new Class<?>[]{Context.class,boolean.class},c,false);check(true,"shared hook/broker compatibility gate accepts same fixture");
                    check("versionName".equals(state.getString("versionMatchBasis")),"diagnostics disclose release-label matching");
                }else if(scenario.equals("unknown")){
                    check(app.versionName.equals("9.9.9"),"unknown release fixture installed");
                    Throwable error=null;try{invoke("ConnectionActions","validateApple",new Class<?>[]{Context.class},c);}catch(Throwable t){error=t;}
                    check(error instanceof IllegalStateException&&error.getMessage().contains("9.9.9")&&!error.getMessage().contains("签名"),"unknown version has a version-specific error, never signature mismatch");
                    prefs.edit().putBoolean("compatibleOptIn",true).commit();
                    invoke("ConnectionActions","validateApple",new Class<?>[]{Context.class},c);check(true,"explicit compatible-version opt-in permits interface testing");
                    check("unverified_version".equals(state.getString("versionMatchBasis")),"unknown version is not advertised as validated");
                }else throw new IllegalArgumentException("Unknown test scenario");
            }
            MessageDigest sha=MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(c.getApplicationInfo().sourceDir)){byte[] b=new byte[65536];int len;while((len=in.read(b))!=-1)sha.update(b,0,len);}StringBuilder hex=new StringBuilder();for(byte b:sha.digest())hex.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
            result.putString("stream",report+"\nPOLICY_CHECKS_PASSED="+n+"\nSCENARIO="+scenario+"\nTESTED_APK_SHA256="+hex+"\nNo USB device or audio was used.\n");finish(Activity.RESULT_OK,result);
        }catch(Throwable t){StringWriter sw=new StringWriter();t.printStackTrace(new PrintWriter(sw));result.putString("stream",report+"\nFAILED\n"+sw);finish(1,result);}
        finally{prefs.edit().putBoolean("compatibleOptIn",previous).commit();}
    }
}
