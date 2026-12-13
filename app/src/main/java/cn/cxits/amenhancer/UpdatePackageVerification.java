package cn.cxits.amenhancer;

import android.content.Context;
import android.content.pm.*;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

/** Enforces package identity, APK signer, build identity and Android version monotonicity. */
final class UpdatePackageVerification {
 static final String LSPATCH_CONFIG_ENTRY="assets/lspatch/config.json";
 static final String EMBEDDED_MODULE_ENTRY="assets/lspatch/modules/cn.cxits.amenhancer.apk";
 static final String BUILD_INFO_ENTRY="assets/build-info.json";
 static final class Apk {
  final String packageName,versionName,buildId,hostVersionName;
  final int versionCode;
  final long epoch,hostVersionCode;
  final boolean newer,patchedHost;
  Apk(String packageName,String versionName,int versionCode,String buildId,long epoch,boolean newer,
      String hostVersionName,long hostVersionCode,boolean patchedHost){
   this.packageName=packageName;this.versionName=versionName;this.versionCode=versionCode;
   this.buildId=buildId;this.epoch=epoch;this.newer=newer;
   this.hostVersionName=hostVersionName;this.hostVersionCode=hostVersionCode;this.patchedHost=patchedHost;
  }
 }
 static boolean hasLspatchMarker(File file){
  if(file==null||!file.isFile())return false;
  try(ZipFile zip=new ZipFile(file)){
   return zip.getEntry(LSPATCH_CONFIG_ENTRY)!=null&&zip.getEntry(EMBEDDED_MODULE_ENTRY)!=null;
  }catch(Exception ignored){return false;}
 }
 static JSONObject readPatchedHostBuildInfo(File file)throws Exception {
  try(ZipFile zip=new ZipFile(file)){
   if(zip.getEntry(LSPATCH_CONFIG_ENTRY)==null)throw new SecurityException("便携版 APK 缺少 LSPatch 配置");
   ZipEntry embedded=zip.getEntry(EMBEDDED_MODULE_ENTRY);
   if(embedded==null)throw new SecurityException("便携版 APK 缺少内嵌 AM Enhancer 模块");
   try(ZipInputStream inner=new ZipInputStream(zip.getInputStream(embedded))){
    ZipEntry entry;
    while((entry=inner.getNextEntry())!=null){
     if(BUILD_INFO_ENTRY.equals(entry.getName())){
      byte[] raw=EnhancerUpdateChannel.bounded(inner,8192);
      return new JSONObject(new String(raw,StandardCharsets.UTF_8));
     }
    }
   }
  }
  throw new SecurityException("便携版 APK 内嵌模块缺少可信构建标识");
 }
 static Apk inspectForTarget(Context context,File file,boolean expectPatchedHost)throws Exception {
  Apk info=inspect(context,file);
  if(info.patchedHost!=expectPatchedHost){
   throw new SecurityException(expectPatchedHost
    ?"当前处于 Apple Music 便携版模式，下载的安装包不是对应的便携版 Apple Music APK"
    :"下载的安装包不是对应的 AM Enhancer 模块 APK");
  }
  return info;
 }
 static Apk inspect(Context context,File file)throws Exception {
  if(!file.isFile()||file.length()<102400||file.length()>EnhancerUpdateChannel.MAX_APK_BYTES)throw new SecurityException("APK 长度无效");
  PackageManager pm=context.getPackageManager();
  PackageInfo current=pm.getPackageInfo(context.getPackageName(),PackageManager.GET_SIGNING_CERTIFICATES);
  PackageInfo candidate=pm.getPackageArchiveInfo(file.getAbsolutePath(),PackageManager.GET_SIGNING_CERTIFICATES);
  if(candidate==null||candidate.signingInfo==null||current.signingInfo==null)
   throw new SecurityException("这不是有效的 AM Enhancer 更新 APK");
  android.content.pm.Signature[] expected=current.signingInfo.getApkContentsSigners(),provided=candidate.signingInfo.getApkContentsSigners();
  if(expected.length!=1||provided.length!=1||!Arrays.equals(expected[0].toByteArray(),provided[0].toByteArray()))
   throw new SecurityException("APK 签名不匹配，已拒绝安装");
  if(context.getPackageName().equals(candidate.packageName)){
   return inspectModule(current,candidate,file);
  }
  if(HostApp.PACKAGE.equals(candidate.packageName)){
   HostApp.PatchedHostInfo installedHost=HostApp.inspectPatchedHost(context);
   if(installedHost==null)throw new SecurityException("当前 Apple Music 不是便携版，不能通过此入口覆盖安装 Apple Music");
   return inspectPatchedHost(installedHost,candidate,file);
  }
  throw new SecurityException("这不是对应的 AM Enhancer 模块 APK");
 }
 private static Apk inspectModule(PackageInfo current,PackageInfo candidate,File file)throws Exception {
  JSONObject build;
  try(ZipFile zip=new ZipFile(file)){
   ZipEntry entry=zip.getEntry(BUILD_INFO_ENTRY);if(entry==null||entry.getSize()>8192)throw new SecurityException("APK 缺少可信构建标识");
   try(InputStream in=zip.getInputStream(entry)){
    build=new JSONObject(new String(EnhancerUpdateChannel.bounded(in,8192),StandardCharsets.UTF_8));
   }
  }
  String id=build.getString("buildId");int code=build.getInt("versionCode");long epoch=build.getLong("buildEpoch");
  if(!id.matches("[a-f0-9]{64}")||code!=candidate.getLongVersionCode()||epoch<=0||!build.getString("versionName").equals(candidate.versionName))
   throw new SecurityException("APK 构建数据与系统解析结果不一致");
  if(code<current.getLongVersionCode())throw new SecurityException("不能通过更新入口安装旧版本");
  boolean newer=code>current.getLongVersionCode()||(code==current.getLongVersionCode()&&epoch>BuildStamp.EPOCH&&!BuildStamp.ID.equals(id));
  return new Apk(candidate.packageName,candidate.versionName,code,id,epoch,newer,"",0L,false);
 }
 private static Apk inspectPatchedHost(HostApp.PatchedHostInfo installedHost,PackageInfo candidate,File file)throws Exception {
  long hostCode=candidate.getLongVersionCode();
  if(hostCode<installedHost.hostVersionCode)throw new SecurityException("不能通过更新入口降级安装旧版 Apple Music");
  JSONObject build=readPatchedHostBuildInfo(file);
  String id=build.getString("buildId"),modVersion=build.getString("versionName");
  int modCode=build.getInt("versionCode");long epoch=build.getLong("buildEpoch");
  if(!id.matches("[a-f0-9]{64}")||modCode<1||epoch<=0||modVersion.isEmpty())
   throw new SecurityException("便携版 APK 内嵌模块构建数据无效");
  if(hostCode==installedHost.hostVersionCode&&modCode<installedHost.moduleVersionCode)
   throw new SecurityException("不能通过更新入口安装旧版 AM Enhancer 便携包");
  boolean newer=EnhancerUpdateChannel.isPatchedHostNewer(hostCode,modCode,epoch,id,installedHost);
  String hostVersion=candidate.versionName==null?"":candidate.versionName;
  return new Apk(candidate.packageName,modVersion,modCode,id,epoch,newer,hostVersion,hostCode,true);
 }
 private UpdatePackageVerification(){}
}
