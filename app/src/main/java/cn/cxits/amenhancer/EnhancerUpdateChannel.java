package cn.cxits.amenhancer;

import android.content.Context;
import android.os.Bundle;
import android.util.Base64;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.cert.*;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;

/** Signed public update feed. An unpublished draft is NEVER advertised as an available update. */
final class EnhancerUpdateChannel {
 static final String PUBLIC_REPO="https://github.com/canxin121/am-enhancer";
 static final String RELEASES_PAGE=PUBLIC_REPO+"/releases";
 static final String AUTHOR="https://github.com/canxin121";
 static final String BLOG="https://blog.cxits.cn";
 static final String FEED="https://raw.githubusercontent.com/canxin121/am-enhancer/main/update.json";
 static final String TRUSTED_CERT="22d5494471b34ea0a4b961c088da7b1af26cbf4c8e2b819aed8ece9b812cb8e9";
 static final String TARGET_MODULE="module",TARGET_PATCHED_HOST="patched_host";
 static final int MAX_FEED_BYTES=32768,MAX_PAYLOAD_BYTES=16384;
 static final long MAX_APK_BYTES=256L*1024L*1024L;
 private static final Object lock=new Object();
 private static Bundle last;private static long checkedAt;private static boolean lastPatchedHost;
 private static FutureTask<Bundle> inFlight;
 static Bundle check(Context context,boolean force)throws Exception {
  final HostApp.PatchedHostInfo hostInfo=HostApp.inspectPatchedHost(context);
  final boolean patchedHost=hostInfo!=null;
  FutureTask<Bundle> task;
  boolean start=false;
  synchronized(lock){
   if(inFlight==null){
    if(!force&&last!=null&&lastPatchedHost==patchedHost&&android.os.SystemClock.elapsedRealtime()-checkedAt<30*60*1000L)return new Bundle(last);
    inFlight=new FutureTask<>(()->readVerifiedUpdate(context,hostInfo));
    start=true;
   }
   task=inFlight;
  }
  if(start){
   try{task.run();}
   finally{synchronized(lock){inFlight=null;}}
  }
  try{return new Bundle(task.get());}
  catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw interrupted;}
  catch(ExecutionException failed){
   Throwable cause=failed.getCause();
   if(cause instanceof Exception)throw (Exception)cause;
   if(cause instanceof Error)throw (Error)cause;
   throw new IllegalStateException(cause);
  }
 }
 private static Bundle readVerifiedUpdate(Context context,HostApp.PatchedHostInfo hostInfo)throws Exception {
  byte[] downloaded=fetch(FEED,MAX_FEED_BYTES);
  boolean patchedHost=hostInfo!=null;
  Bundle verified=verifyEnvelope(context,downloaded,patchedHost,hostInfo);
  verified.putString("installedModuleVersion",Compatibility.VERSION);
  verified.putString("installedModuleBuildId",BuildStamp.ID);
  if(patchedHost){
   verified.putString("installedHostVersion",hostInfo.hostVersionName);
   verified.putLong("installedHostVersionCode",hostInfo.hostVersionCode);
   verified.putString("installedHostModuleVersion",hostInfo.moduleVersionName);
   verified.putString("installedHostBuildId",hostInfo.buildId);
   verified.putString("installedVersion",hostInfo.moduleVersionName);
   verified.putString("installedBuildId",hostInfo.buildId);
  }else{
   verified.putString("installedVersion",Compatibility.VERSION);
   verified.putString("installedBuildId",BuildStamp.ID);
  }
  verified.putLong("checkedAt",System.currentTimeMillis());
  synchronized(lock){last=new Bundle(verified);lastPatchedHost=patchedHost;checkedAt=android.os.SystemClock.elapsedRealtime();}
  return verified;
 }
 static byte[] fetch(String address,int max)throws Exception {
  if(!FEED.equals(address))throw new SecurityException("Update feed host/path is not trusted");
  HttpURLConnection connection=null;
  try {
   connection=(HttpURLConnection)new URL(address).openConnection();
   connection.setInstanceFollowRedirects(false);
   connection.setConnectTimeout(9000);connection.setReadTimeout(9000);
   connection.setRequestProperty("Accept","application/json");
   int code=connection.getResponseCode();if(code!=200)throw new IOException("Update channel returned HTTP "+code);
   int length=connection.getContentLength();if(length>max)throw new IOException("Update channel response too large");
   try(InputStream input=connection.getInputStream()){return bounded(input,max);}
  }finally{if(connection!=null)connection.disconnect();}
 }
 static byte[] bounded(InputStream input,int limit)throws IOException {
  try(ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] buffer=new byte[4096];int n;while((n=input.read(buffer))!=-1){if(out.size()+n>limit)throw new IOException("Response exceeds size limit");out.write(buffer,0,n);}return out.toByteArray();}
 }
 static byte[] digest(byte[] input)throws Exception{return MessageDigest.getInstance("SHA-256").digest(input);}
 static String hex(byte[] input){StringBuilder s=new StringBuilder(input.length*2);for(byte b:input)s.append(String.format(Locale.ROOT,"%02x",b&255));return s.toString();}
 static X509Certificate trustedCertificate(Context context)throws Exception {
  try(InputStream in=context.getAssets().open("update-certificate.der")){
   X509Certificate cert=(X509Certificate)CertificateFactory.getInstance("X.509").generateCertificate(in);
   if(!TRUSTED_CERT.equals(hex(digest(cert.getEncoded()))))throw new SecurityException("Update trust certificate mismatch");
   return cert;
  }
 }
 static Bundle verifyEnvelope(Context context,byte[] document)throws Exception {
  HostApp.PatchedHostInfo hostInfo=HostApp.inspectPatchedHost(context);
  return verifyEnvelope(context,document,hostInfo!=null,hostInfo);
 }
 static Bundle verifyEnvelope(Context context,byte[] document,boolean patchedHost,HostApp.PatchedHostInfo hostInfo)throws Exception {
  if(document.length>MAX_FEED_BYTES||document.length<20)throw new SecurityException("Malformed update manifest");
  JSONObject envelope=new JSONObject(new String(document,StandardCharsets.UTF_8));
  if(envelope.getInt("schema")!=1)throw new SecurityException("Unsupported signed channel envelope");
  byte[] payload=Base64.decode(envelope.getString("payload"),Base64.DEFAULT);
  byte[] signature=Base64.decode(envelope.getString("signature"),Base64.DEFAULT);
  if(payload.length==0||payload.length>MAX_PAYLOAD_BYTES||signature.length>1024)throw new SecurityException("Malformed signed channel payload");
  Signature validator=Signature.getInstance("SHA256withRSA");validator.initVerify(trustedCertificate(context).getPublicKey());validator.update(payload);
  if(!validator.verify(signature))throw new SecurityException("Update manifest signature verification failed");
  JSONObject signed=new JSONObject(new String(payload,StandardCharsets.UTF_8));
  return interpret(signed,patchedHost,hostInfo);
 }
 static Bundle interpret(JSONObject signed)throws Exception {
  return interpret(signed,false,null);
 }
 static Bundle interpret(JSONObject signed,boolean patchedHost,HostApp.PatchedHostInfo hostInfo)throws Exception {
  if(signed.getInt("schema")!=1)throw new SecurityException("Unrecognized signed update schema");
  Bundle b=new Bundle();
  b.putString("target",patchedHost?TARGET_PATCHED_HOST:TARGET_MODULE);
  b.putBoolean("available",signed.getBoolean("available"));
  if(!signed.getBoolean("available")){
   b.putString("status","held");b.putString("reason",signed.optString("reason","not_published"));return b;
  }
  String url=signed.getString("apkUrl");validateApkUrl(url);
  String sha=signed.getString("sha256").toLowerCase(Locale.ROOT),build=signed.getString("buildId");
  if(!sha.matches("[0-9a-f]{64}")||!build.matches("[0-9a-f]{64}"))throw new SecurityException("Untrusted APK update digest/build ID");
  int versionCode=signed.getInt("versionCode");long epoch=signed.getLong("buildEpoch"),size=signed.getLong("sizeBytes");
  if(versionCode<1||epoch<1||size<102400||size>MAX_APK_BYTES)throw new SecurityException("Invalid signed update version/size");
  String versionName=signed.getString("versionName");
  String notes=UiStyle.clean(signed.optString("notes",""),1300);
  boolean moduleNewer=isNewer(versionCode,epoch,build);
  b.putBoolean("moduleNewer",moduleNewer);
  b.putString("moduleVersion",versionName);b.putInt("moduleVersionCode",versionCode);b.putLong("moduleBuildEpoch",epoch);
  b.putString("moduleBuildId",build);b.putString("moduleApkUrl",url);b.putString("moduleSha256",sha);b.putLong("moduleSizeBytes",size);
  b.putString("moduleNotes",notes);
  if(patchedHost)return interpretPatchedHost(signed,b,hostInfo,moduleNewer);
  b.putString("targetPackage",ModuleAccess.MODULE);
  b.putString("status",moduleNewer?"new":"current");b.putBoolean("newer",moduleNewer);
  b.putString("version",versionName);b.putInt("versionCode",versionCode);b.putLong("buildEpoch",epoch);
  b.putString("buildId",build);b.putString("apkUrl",url);b.putString("sha256",sha);b.putLong("sizeBytes",size);
  b.putString("notes",notes);
  return b;
 }
 private static Bundle interpretPatchedHost(JSONObject signed,Bundle b,HostApp.PatchedHostInfo hostInfo,boolean moduleNewer)throws Exception {
  JSONObject host=signed.optJSONObject("patchedHost");
  if(host==null||!host.optBoolean("available",true)){
   b.putBoolean("available",false);b.putString("status","held");b.putString("reason","patched_host_not_published");return b;
  }
  if(!HostApp.PACKAGE.equals(host.optString("packageName","")))throw new SecurityException("Untrusted patched host package name");
  String url=host.getString("apkUrl");validateApkUrl(url);
  String sha=host.getString("sha256").toLowerCase(Locale.ROOT),build=host.getString("buildId");
  if(!sha.matches("[0-9a-f]{64}")||!build.matches("[0-9a-f]{64}"))throw new SecurityException("Untrusted patched host digest/build ID");
  String hostVersionName=host.getString("hostVersionName"),moduleVersionName=host.getString("moduleVersionName");
  long hostVersionCode=host.getLong("hostVersionCode"),epoch=host.getLong("buildEpoch"),size=host.getLong("sizeBytes");
  int moduleVersionCode=host.getInt("moduleVersionCode");
  if(hostVersionName.isEmpty()||moduleVersionName.isEmpty()||hostVersionCode<1||moduleVersionCode<1||epoch<1||size<102400||size>MAX_APK_BYTES)
   throw new SecurityException("Invalid signed patched host version/size");
  boolean hostNewer=isPatchedHostNewer(hostVersionCode,moduleVersionCode,epoch,build,hostInfo);
  boolean pairMismatch=hostInfo!=null&&(!BuildStamp.ID.equals(hostInfo.buildId)||Compatibility.MODULE_VERSION_CODE!=hostInfo.moduleVersionCode);
  boolean anyNewer=hostNewer||moduleNewer;
  String hostNotes=UiStyle.clean(host.optString("notes",signed.optString("notes","")),1300);
  b.putBoolean("hostNewer",hostNewer);
  b.putBoolean("pairMismatch",pairMismatch);
  b.putString("hostVersion",hostVersionName);b.putLong("hostVersionCode",hostVersionCode);
  b.putString("hostModuleVersion",moduleVersionName);b.putInt("hostModuleVersionCode",moduleVersionCode);
  b.putLong("hostBuildEpoch",epoch);b.putString("hostBuildId",build);
  b.putString("hostApkUrl",url);b.putString("hostSha256",sha);b.putLong("hostSizeBytes",size);
  b.putString("hostNotes",hostNotes);
  b.putString("targetPackage",hostNewer||!moduleNewer?HostApp.PACKAGE:ModuleAccess.MODULE);
  b.putString("status",anyNewer?"new":(pairMismatch?"mismatch":"current"));
  b.putBoolean("newer",anyNewer);
  if(hostNewer||!moduleNewer){
   b.putString("version",moduleVersionName);b.putInt("versionCode",moduleVersionCode);b.putLong("buildEpoch",epoch);
   b.putString("buildId",build);b.putString("apkUrl",url);b.putString("sha256",sha);b.putLong("sizeBytes",size);
   b.putString("notes",hostNotes);
  }else{
   b.putString("version",b.getString("moduleVersion",""));b.putInt("versionCode",b.getInt("moduleVersionCode",0));
   b.putLong("buildEpoch",b.getLong("moduleBuildEpoch",0));b.putString("buildId",b.getString("moduleBuildId",""));
   b.putString("apkUrl",b.getString("moduleApkUrl",""));b.putString("sha256",b.getString("moduleSha256",""));
   b.putLong("sizeBytes",b.getLong("moduleSizeBytes",0));b.putString("notes",b.getString("moduleNotes",""));
  }
  return b;
 }
 static boolean isNewer(int code,long epoch,String id){return isNewer(code,epoch,id,Compatibility.MODULE_VERSION_CODE,BuildStamp.EPOCH,BuildStamp.ID);}
 static boolean isNewer(int code,long epoch,String id,int currentCode,long currentEpoch,String currentId){
  return code>currentCode||(code==currentCode&&epoch>currentEpoch&&!currentId.equals(id));
 }
 static boolean isPatchedHostNewer(long hostCode,int moduleCode,long epoch,String id,HostApp.PatchedHostInfo installed){
  if(installed==null)return isNewer(moduleCode,epoch,id);
  if(hostCode<installed.hostVersionCode)return false;
  if(hostCode>installed.hostVersionCode)return true;
  return isNewer(moduleCode,epoch,id,installed.moduleVersionCode,installed.buildEpoch,installed.buildId);
 }
 static void validateApkUrl(String value)throws Exception {
  URI u=new URI(value);
  if(!"https".equals(u.getScheme())||u.getUserInfo()!=null||u.getPort()!=-1||u.getQuery()!=null||u.getFragment()!=null
   ||!"github.com".equals(u.getHost())||!u.getRawPath().startsWith("/canxin121/am-enhancer/releases/download/")||!u.getRawPath().endsWith(".apk"))
   throw new SecurityException("Update APK must come from the public AM Enhancer release channel");
 }
 static void validateRedirect(String value)throws Exception {
  URI uri=new URI(value);
  if(!"https".equals(uri.getScheme())||uri.getUserInfo()!=null||uri.getPort()!=-1||uri.getHost()==null||uri.getFragment()!=null)throw new SecurityException("Unsafe update redirect");
  String host=uri.getHost();if(!("release-assets.githubusercontent.com".equals(host)||"objects.githubusercontent.com".equals(host)))throw new SecurityException("Untrusted update download redirect");
 }
 interface DownloadProgress {void transferred(long received,long total);}
 static void downloadTo(String url,long expectedSize,String expectedSha,File file,DownloadProgress progress)throws Exception {
  validateApkUrl(url);if(expectedSize<102400||expectedSize>MAX_APK_BYTES||!expectedSha.matches("[0-9a-f]{64}"))throw new SecurityException("Invalid signed update description");
  String next=url;HttpURLConnection conn=null;long received=0;boolean verified=false;MessageDigest dig=MessageDigest.getInstance("SHA-256");
  try {
   for(int hop=0;hop<5;hop++){
    if(hop>0)validateRedirect(next);
    conn=(HttpURLConnection)new URL(next).openConnection();conn.setInstanceFollowRedirects(false);conn.setConnectTimeout(12000);conn.setReadTimeout(15000);
    int status=conn.getResponseCode();
    if(status==301||status==302||status==303||status==307||status==308){String location=conn.getHeaderField("Location");if(location==null)throw new IOException("Redirect has no target");conn.disconnect();conn=null;next=new URL(new URL(next),location).toString();continue;}
    if(status!=200)throw new IOException("Update download returned HTTP "+status);
    if(conn.getContentLengthLong()>expectedSize)throw new SecurityException("APK exceeds signed size");
    try(InputStream in=conn.getInputStream();FileOutputStream out=new FileOutputStream(file)){
     long lastReport=android.os.SystemClock.elapsedRealtime();
     progress.transferred(0,expectedSize);
     byte[] buffer=new byte[65536];int n;
     while((n=in.read(buffer))!=-1){
      received+=n;
      if(received>expectedSize)throw new IOException("Download exceeds signed APK size");
      out.write(buffer,0,n);
      dig.update(buffer,0,n);
      long now=android.os.SystemClock.elapsedRealtime();
      if(received==expectedSize||now-lastReport>=125){
       progress.transferred(received,expectedSize);
       lastReport=now;
      }
     }
     out.getFD().sync();
    }
    if(received!=expectedSize||!expectedSha.equals(hex(dig.digest())))throw new SecurityException("Downloaded APK size or SHA-256 differs from signed update");
    verified=true;
    return;
   }
   throw new IOException("Too many redirects");
  }finally{if(conn!=null)conn.disconnect();if(!verified)file.delete();}
 }
 private EnhancerUpdateChannel(){}
}
