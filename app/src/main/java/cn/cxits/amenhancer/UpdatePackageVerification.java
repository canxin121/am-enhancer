package cn.cxits.amenhancer;

import android.content.Context;
import android.content.pm.*;
import org.json.JSONObject;
import java.io.*;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Enforces package identity, APK signer, build identity and Android version monotonicity. */
final class UpdatePackageVerification {
 static final class Apk {
  final String versionName,buildId;final int versionCode;final long epoch;final boolean newer;
  Apk(String versionName,int versionCode,String buildId,long epoch,boolean newer){this.versionName=versionName;this.versionCode=versionCode;this.buildId=buildId;this.epoch=epoch;this.newer=newer;}
 }
 static Apk inspect(Context context,File file)throws Exception {
  if(!file.isFile()||file.length()<102400||file.length()>EnhancerUpdateChannel.MAX_APK_BYTES)throw new SecurityException("APK 长度无效");
  PackageManager pm=context.getPackageManager();
  PackageInfo current=pm.getPackageInfo(context.getPackageName(),PackageManager.GET_SIGNING_CERTIFICATES);
  PackageInfo candidate=pm.getPackageArchiveInfo(file.getAbsolutePath(),PackageManager.GET_SIGNING_CERTIFICATES);
  if(candidate==null||!context.getPackageName().equals(candidate.packageName)||candidate.signingInfo==null||current.signingInfo==null)
   throw new SecurityException("这不是对应的 AM Enhancer 模块 APK");
  android.content.pm.Signature[] expected=current.signingInfo.getApkContentsSigners(),provided=candidate.signingInfo.getApkContentsSigners();
  if(expected.length!=1||provided.length!=1||!Arrays.equals(expected[0].toByteArray(),provided[0].toByteArray()))
   throw new SecurityException("APK 签名不匹配，已拒绝安装");
  String cert=EnhancerUpdateChannel.hex(MessageDigest.getInstance("SHA-256").digest(provided[0].toByteArray()));
  if(!EnhancerUpdateChannel.TRUSTED_CERT.equals(cert))throw new SecurityException("APK 签名证书与受信任的发布证书不同");
  JSONObject build;
  try(ZipFile zip=new ZipFile(file)){
   ZipEntry entry=zip.getEntry("assets/build-info.json");if(entry==null||entry.getSize()>8192)throw new SecurityException("APK 缺少可信构建标识");
   try(InputStream in=zip.getInputStream(entry)){
    build=new JSONObject(new String(EnhancerUpdateChannel.bounded(in,8192),java.nio.charset.StandardCharsets.UTF_8));
   }
  }
  String id=build.getString("buildId");int code=build.getInt("versionCode");long epoch=build.getLong("buildEpoch");
  if(!id.matches("[a-f0-9]{64}")||code!=candidate.getLongVersionCode()||epoch<=0||!build.getString("versionName").equals(candidate.versionName))
   throw new SecurityException("APK 构建数据与系统解析结果不一致");
  if(code<current.getLongVersionCode())throw new SecurityException("不能通过更新入口安装旧版本");
  boolean newer=code>current.getLongVersionCode()||(code==current.getLongVersionCode()&&epoch>BuildStamp.EPOCH&&!BuildStamp.ID.equals(id));
  return new Apk(candidate.versionName,code,id,epoch,newer);
 }
 private UpdatePackageVerification(){}
}
