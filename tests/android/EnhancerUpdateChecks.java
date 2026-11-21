package cn.cxits.amenhancer.tests;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.*;
import android.util.Base64;
import java.io.*;
import java.lang.reflect.*;
import java.security.*;
import java.security.cert.*;
import java.util.*;
import org.json.*;

/** Actual signed update channel trust, downloaded package identity and user-only install eligibility. */
public final class EnhancerUpdateChecks extends Instrumentation {
 private Context target;private int passed;private final StringBuilder history=new StringBuilder();
 public void onCreate(Bundle options){super.onCreate(options);start();}
 private void ok(boolean condition,String text){passed++;if(!condition)throw new AssertionError(text);history.append("PASS ").append(text).append('\n');}
 private Object call(Class<?> type,String name,Class<?>[] parameters,Object...args)throws Throwable {
  Method method=type.getDeclaredMethod(name,parameters);method.setAccessible(true);
  try{return method.invoke(null,args);}catch(InvocationTargetException e){throw e.getCause();}
 }
 private byte[] command(String script)throws Exception {
  try(InputStream in=new ParcelFileDescriptor.AutoCloseInputStream(getUiAutomation().executeShellCommand(script));ByteArrayOutputStream out=new ByteArrayOutputStream()){
   byte[] bytes=new byte[8192];int n;while((n=in.read(bytes))!=-1)out.write(bytes,0,n);return out.toByteArray();
  }
 }
 private boolean rejects(Class<?> type,String method,Class<?>[] parameters,Class<?> expected,Object...args){
  try{call(type,method,parameters,args);return false;}catch(Throwable failure){return expected.isInstance(failure);}
 }
 private File copyApkFixture(String name)throws Exception {
  File file=new File(target.getCodeCacheDir(),name);
  try(FileOutputStream out=new FileOutputStream(file)){
   out.write(command("cat /data/local/tmp/"+name));
  }
  return file;
 }
 public void onStart(){Bundle result=new Bundle();try{
  target=getTargetContext();ClassLoader loader=target.getClassLoader();String pkg=target.getPackageName();
  ok("cn.cxits.amenhancer".equals(pkg),"new internal Android package ID is cn.cxits.amenhancer");
  PackageInfo installed=target.getPackageManager().getPackageInfo(pkg,PackageManager.GET_PERMISSIONS|PackageManager.GET_ACTIVITIES|PackageManager.GET_SIGNING_CERTIFICATES);
  ok("0.1.0".equals(installed.versionName)&&installed.getLongVersionCode()==4008,"version remains 0.1.0 / 4008 after complete package migration");
  ok("AM Enhancer".contentEquals(target.getApplicationInfo().loadLabel(target.getPackageManager())),"installed module app label is AM Enhancer");
  ok(installed.signingInfo!=null&&installed.signingInfo.getApkContentsSigners().length==1,"Android package signing chain resolves exactly one signature");
  boolean network=false,installerPermission=false;
  for(String perm:installed.requestedPermissions){network|="android.permission.INTERNET".equals(perm);installerPermission|="android.permission.REQUEST_INSTALL_PACKAGES".equals(perm);}
  ok(network&&installerPermission,"internet and user-consented APK installation permissions are declared");
  ActivityInfo updater=target.getPackageManager().getActivityInfo(new ComponentName(pkg,pkg+".EnhancerUpdateInstaller"),0);
  ok(!updater.exported,"update Activity is not accessible to arbitrary external apps");
  String entry;try(InputStream in=target.getAssets().open("xposed_init")){byte[] data=new byte[256];int size=in.read(data);entry=new String(data,0,size).trim();}
  ok("cn.cxits.amenhancer.HookEntry".equals(entry),"LSPosed entrypoint migrated to new package with no stale old handler");
  Class<?> channel=Class.forName(pkg+".EnhancerUpdateChannel",true,loader);
  Field certificateField=channel.getDeclaredField("TRUSTED_CERT");certificateField.setAccessible(true);
  String certText=(String)certificateField.get(null);
  try(InputStream asset=target.getAssets().open("update-certificate.der")){
   java.security.cert.X509Certificate cert=(java.security.cert.X509Certificate)CertificateFactory.getInstance("X.509").generateCertificate(asset);
   byte[] actual=MessageDigest.getInstance("SHA-256").digest(cert.getEncoded());StringBuilder sha=new StringBuilder();for(byte b:actual)sha.append(String.format(Locale.ROOT,"%02x",b&255));
   ok(certText.equals(sha.toString()),"bundled public update signing certificate matches the pinned trust root");
  }
  byte[] feed=command("cat /data/local/tmp/ame-signed-update.json");ok(feed.length>60&&feed.length<32768,"retained public update-feed fixture is bounded");
  Bundle verified=(Bundle)call(channel,"verifyEnvelope",new Class<?>[]{Context.class,byte[].class},target,feed);
  ok("held".equals(verified.getString("status"))&&!verified.getBoolean("available"),"real public signed feed correctly reports no published update, not a private draft");
  JSONObject envelope=new JSONObject(new String(feed,java.nio.charset.StandardCharsets.UTF_8));
  byte[] tampered=Base64.decode(envelope.getString("payload"),Base64.DEFAULT);tampered[tampered.length-1]^=1;
  envelope.put("payload",Base64.encodeToString(tampered,Base64.NO_WRAP));
  ok(rejects(channel,"verifyEnvelope",new Class<?>[]{Context.class,byte[].class},SecurityException.class,target,envelope.toString().getBytes("UTF-8")),"tampered signed update payload is rejected before any release claims");
  ok(rejects(channel,"verifyEnvelope",new Class<?>[]{Context.class,byte[].class},SecurityException.class,target,new byte[40000]),"oversized update feed is rejected before parsing");
  for(String untrusted:new String[]{"http://github.com/canxin121/am-enhancer-releases/releases/download/v0.1.0/x.apk","https://github.com.attacker.test/canxin121/am-enhancer-releases/releases/download/v0.1.0/x.apk","https://github.com/attacker/amhifi-releases/releases/download/v0.1.0/x.apk","https://github.com/canxin121/am-enhancer-releases/releases/download/v0.1.0/x.apk?token=1"})
   ok(rejects(channel,"validateApkUrl",new Class<?>[]{String.class},SecurityException.class,untrusted),"untrusted APK host/path/query URL is rejected");
  call(channel,"validateApkUrl",new Class<?>[]{String.class},"https://github.com/canxin121/am-enhancer-releases/releases/download/v0.1.0/AM-Enhancer-0.1.0.apk");
  ok(true,"exact public AM Enhancer release HTTPS host/path is allowed");
  Class<?> stamp=Class.forName(pkg+".BuildStamp",true,loader);Field epoch=stamp.getDeclaredField("EPOCH"),id=stamp.getDeclaredField("ID");epoch.setAccessible(true);id.setAccessible(true);
  long now=epoch.getLong(null);String activeId=(String)id.get(null);
  ok(!(Boolean)call(channel,"isNewer",new Class<?>[]{int.class,long.class,String.class},4008,now,activeId),"installed build does not update itself");
  ok(!(Boolean)call(channel,"isNewer",new Class<?>[]{int.class,long.class,String.class},4007,now+1,"abcdef"),"same/higher build timestamp cannot override a lower Android versionCode");
  ok((Boolean)call(channel,"isNewer",new Class<?>[]{int.class,long.class,String.class},4008,now+1,activeId+"new"),"same public versionName permits a strictly newer signed build epoch");
  Class<?> verifier=Class.forName(pkg+".UpdatePackageVerification",true,loader);
  File current=new File(target.getApplicationInfo().sourceDir);
  Object candidate=call(verifier,"inspect",new Class<?>[]{Context.class,File.class},target,current);
  Field newer=candidate.getClass().getDeclaredField("newer"),build=candidate.getClass().getDeclaredField("buildId");newer.setAccessible(true);build.setAccessible(true);
  ok(!newer.getBoolean(candidate)&&activeId.equals(build.get(candidate)),"same APK package/cert/build parses but cannot be treated as an update");
  File wrongSigner=copyApkFixture("ame-different-signer.apk");
  try {
   PackageInfo alternate=target.getPackageManager().getPackageArchiveInfo(wrongSigner.getAbsolutePath(),PackageManager.GET_SIGNING_CERTIFICATES);
   ok(wrongSigner.length()>102400&&alternate!=null&&pkg.equals(alternate.packageName)&&alternate.signingInfo!=null
      &&alternate.signingInfo.getApkContentsSigners().length==1
      &&!Arrays.equals(installed.signingInfo.getApkContentsSigners(),alternate.signingInfo.getApkContentsSigners()),
      "different-signer fixture is signed and uses the installed package name");
   ok(rejects(verifier,"inspect",new Class<?>[]{Context.class,File.class},SecurityException.class,target,wrongSigner),
      "APK with the installed package name and a different signer is refused");
  }finally{wrongSigner.delete();}
  File previous=copyApkFixture("ame-previous-package.apk");
  try {
   PackageInfo other=target.getPackageManager().getPackageArchiveInfo(previous.getAbsolutePath(),0);
   ok(previous.length()>102400&&other!=null&&!pkg.equals(other.packageName),
      "different-package fixture is a complete Android package");
   ok(rejects(verifier,"inspect",new Class<?>[]{Context.class,File.class},SecurityException.class,target,previous),
      "APK for another package is refused");
  }finally{previous.delete();}
  Class<?> settings=Class.forName(pkg+".HostSettingsService",true,loader),providerType=Class.forName(pkg+".ConfigProvider",true,loader);
  Object provider=null;try(ContentProviderClient client=target.getContentResolver().acquireContentProviderClient(Uri.parse("content://"+pkg+".config/control"))){
   ok(client!=null,"new renamed content provider authority is resolvable");
   provider=client.getLocalContentProvider();ok(provider!=null,"new provider instance is live inside module process");
   Method dispatch=settings.getDeclaredMethod("dispatch",providerType,Context.class,Bundle.class);dispatch.setAccessible(true);
   Bundle req=new Bundle();req.putString("op","openUpdater");req.putString("mode","local");
   Bundle out=(Bundle)dispatch.invoke(null,provider,target,req);PendingIntent intent=out.getParcelable("action");
   ok(intent!=null&&pkg.equals(intent.getCreatorPackage())&&intent.isImmutable(),"update installer is dispatched through module-owned immutable PendingIntent");
   req.putString("mode","remote");out=(Bundle)dispatch.invoke(null,provider,target,req);intent=out.getParcelable("action");
   ok(intent!=null&&pkg.equals(intent.getCreatorPackage()),"signed-public update download enters the same consent-controlled native installer");
  }
  // Android can recreate this non-exported Activity to deliver a package installation result.
   Intent callback=new Intent().setClassName(pkg,pkg+".EnhancerUpdateInstaller")
       .setAction(pkg+".UPDATE_INSTALL_STATUS")
       .putExtra(PackageInstaller.EXTRA_STATUS,PackageInstaller.STATUS_FAILURE_ABORTED)
       .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
   Activity restored=startActivitySync(callback);
   Field view=restored.getClass().getDeclaredField("status");view.setAccessible(true);
   android.widget.TextView message=(android.widget.TextView)view.get(restored);
   ok(message!=null&&message.getText().toString().contains("更新未安装"),"recreated installer handles Android result instead of opening a new file chooser");
   runOnMainSync(restored::finish);
   MessageDigest sha=MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(current)){byte[] buf=new byte[65536];int n;while((n=in.read(buf))!=-1)sha.update(buf,0,n);}
  StringBuilder hash=new StringBuilder();for(byte b:sha.digest())hash.append(String.format(Locale.ROOT,"%02x",b&255));
  result.putString("stream",history+"\nENHANCER_UPDATE_CHECKS_PASSED="+passed+"\nTESTED_APK_SHA256="+hash+"\nOffline real public signature, Android PackageManager and native module provider; no physical install or browser login was performed.\n");
  finish(Activity.RESULT_OK,result);
 }catch(Throwable failure){StringWriter stack=new StringWriter();failure.printStackTrace(new PrintWriter(stack));result.putString("stream",history+"\nFAILED\n"+stack);finish(1,result);}}
}
