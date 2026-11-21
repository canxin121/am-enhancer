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
 static final String PUBLIC_REPO="https://github.com/canxin121/am-enhancer-releases";
 static final String RELEASES_PAGE=PUBLIC_REPO+"/releases";
 static final String AUTHOR="https://github.com/canxin121";
 static final String BLOG="https://blog.cxits.cn";
 static final String FEED="https://raw.githubusercontent.com/canxin121/am-enhancer-releases/main/update.json";
 static final String TRUSTED_CERT="e2cacbdede8e2c75899f132ca7232f1d38e86258cdc1a4121f0e7a5a399743c5";
 static final int MAX_FEED_BYTES=32768,MAX_PAYLOAD_BYTES=16384;
 static final long MAX_APK_BYTES=160L*1024L*1024L;
 private static final Object lock=new Object();
 private static Bundle last;private static long checkedAt;
 private static FutureTask<Bundle> inFlight;
 static Bundle check(Context context,boolean force)throws Exception {
  FutureTask<Bundle> task;
  boolean start=false;
  synchronized(lock){
   if(inFlight==null){
    if(!force&&last!=null&&android.os.SystemClock.elapsedRealtime()-checkedAt<30*60*1000L)return new Bundle(last);
    inFlight=new FutureTask<>(()->readVerifiedUpdate(context));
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
 private static Bundle readVerifiedUpdate(Context context)throws Exception {
  byte[] downloaded=fetch(FEED,MAX_FEED_BYTES);
  Bundle verified=verifyEnvelope(context,downloaded);
  verified.putString("installedVersion",Compatibility.VERSION);
  verified.putString("installedBuildId",BuildStamp.ID);
  verified.putLong("checkedAt",System.currentTimeMillis());
  synchronized(lock){last=new Bundle(verified);checkedAt=android.os.SystemClock.elapsedRealtime();}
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
  if(document.length>MAX_FEED_BYTES||document.length<20)throw new SecurityException("Malformed update manifest");
  JSONObject envelope=new JSONObject(new String(document,StandardCharsets.UTF_8));
  if(envelope.getInt("schema")!=1)throw new SecurityException("Unsupported signed channel envelope");
  byte[] payload=Base64.decode(envelope.getString("payload"),Base64.DEFAULT);
  byte[] signature=Base64.decode(envelope.getString("signature"),Base64.DEFAULT);
  if(payload.length==0||payload.length>MAX_PAYLOAD_BYTES||signature.length>1024)throw new SecurityException("Malformed signed channel payload");
  Signature validator=Signature.getInstance("SHA256withRSA");validator.initVerify(trustedCertificate(context).getPublicKey());validator.update(payload);
  if(!validator.verify(signature))throw new SecurityException("Update manifest signature verification failed");
  JSONObject signed=new JSONObject(new String(payload,StandardCharsets.UTF_8));
  return interpret(signed);
 }
 static Bundle interpret(JSONObject signed)throws Exception {
  if(signed.getInt("schema")!=1)throw new SecurityException("Unrecognized signed update schema");
  Bundle b=new Bundle();b.putBoolean("available",signed.getBoolean("available"));
  if(!signed.getBoolean("available")){
   b.putString("status","held");b.putString("reason",signed.optString("reason","not_published"));return b;
  }
  String url=signed.getString("apkUrl");validateApkUrl(url);
  String sha=signed.getString("sha256").toLowerCase(Locale.ROOT),build=signed.getString("buildId");
  if(!sha.matches("[0-9a-f]{64}")||!build.matches("[0-9a-f]{64}"))throw new SecurityException("Untrusted APK update digest/build ID");
  int versionCode=signed.getInt("versionCode");long epoch=signed.getLong("buildEpoch"),size=signed.getLong("sizeBytes");
  if(versionCode<1||epoch<1||size<102400||size>MAX_APK_BYTES)throw new SecurityException("Invalid signed update version/size");
  boolean newer=isNewer(versionCode,epoch,build);
  b.putString("status",newer?"new":"current");b.putBoolean("newer",newer);
  b.putString("version",signed.getString("versionName"));b.putInt("versionCode",versionCode);b.putLong("buildEpoch",epoch);
  b.putString("buildId",build);b.putString("apkUrl",url);b.putString("sha256",sha);b.putLong("sizeBytes",size);
  b.putString("notes",UiStyle.clean(signed.optString("notes",""),1300));
  return b;
 }
 static boolean isNewer(int code,long epoch,String id){return code>Compatibility.MODULE_VERSION_CODE||(code==Compatibility.MODULE_VERSION_CODE&&epoch>BuildStamp.EPOCH&&!BuildStamp.ID.equals(id));}
 static void validateApkUrl(String value)throws Exception {
  URI u=new URI(value);
  if(!"https".equals(u.getScheme())||u.getUserInfo()!=null||u.getPort()!=-1||u.getQuery()!=null||u.getFragment()!=null
   ||!"github.com".equals(u.getHost())||!u.getRawPath().startsWith("/canxin121/am-enhancer-releases/releases/download/")||!u.getRawPath().endsWith(".apk"))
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
