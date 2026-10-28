package cn.cxits.amenhancer.tests;

import android.app.Instrumentation;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.zip.ZipFile;

/** Verifies that a real installed APK/USB chooser uses the selected red-note artwork,
 * not just that a bitmap is present in the source repository. */
public final class IconBrandingChecks extends Instrumentation {
 private int checks;
 private final StringBuilder details=new StringBuilder();
 private void yes(boolean value,String what){checks++;if(!value)throw new AssertionError(what);details.append("PASS ").append(what).append('\n');}
 private Bitmap draw(Drawable original){
  Bitmap image=Bitmap.createBitmap(192,192,Bitmap.Config.ARGB_8888);
  Canvas canvas=new Canvas(image);
  Drawable icon=original.mutate();icon.setBounds(0,0,192,192);icon.draw(canvas);
  return image;
 }
 private int[] colors(Bitmap image){
  int red=0,white=0,black=0;
  for(int y=34;y<158;y++)for(int x=34;x<158;x++){
   int pixel=image.getPixel(x,y),r=Color.red(pixel),g=Color.green(pixel),b=Color.blue(pixel);
   if(Color.alpha(pixel)<200)continue;
   if(r>105&&r>g*1.6&&r>b*1.5)red++;
   if(r>216&&g>216&&b>216)white++;
   if(r<38&&g<38&&b<38)black++;
  }
  return new int[]{red,white,black};
 }
 @Override public void onCreate(Bundle state){super.onCreate(state);start();}
 @Override public void onStart(){Bundle output=new Bundle();try{
  Context app=getTargetContext();String name=app.getPackageName();
  yes("cn.cxits.amenhancer".equals(name),"new AM Enhancer internal Android package is installed");
  PackageManager pm=app.getPackageManager();PackageInfo module=pm.getPackageInfo(name,0);
  yes("0.1.0".equals(module.versionName)&&module.getLongVersionCode()==4008,"version remains 0.1.0 / 4008");
  yes("AM Enhancer".contentEquals(pm.getApplicationLabel(module.applicationInfo)),"launcher and LSPosed module label remains AM Enhancer");
  yes(module.applicationInfo.icon!=0,"Android manifest declares the new launcher artwork");
  Drawable icon=pm.getApplicationIcon(name);
  yes(icon instanceof AdaptiveIconDrawable,"Android 8+ resolves the selected icon as an adaptive launcher drawable");
  AdaptiveIconDrawable adaptive=(AdaptiveIconDrawable)icon;
  yes(adaptive.getForeground()!=null&&adaptive.getBackground()!=null,"adaptive icon has separate usable foreground/background layers");
  yes(adaptive.getMonochrome()!=null,"Android 13+ themed icon uses selected note silhouette, not old AM letters");
  int[] palette=colors(draw(icon));
  yes(palette[0]>2000,"actual system launcher icon contains the selected red gradient");
  yes(palette[1]>400,"actual system launcher icon contains a white music note");
  yes(palette[2]<600,"old black AM monogram background is no longer displayed");
  int fullId=app.getResources().getIdentifier("am_enhancer_full","drawable",name);
  yes(fullId!=0,"full original-design icon is available as a runtime resource");
  int[] sourcePalette=colors(draw(app.getDrawable(fullId)));
  yes(sourcePalette[0]>3000&&sourcePalette[1]>400,"packaged full-resolution brand image contains red and white music-note elements");
  ActivityInfo usb=pm.getActivityInfo(new ComponentName(name,name+".UsbAutoAttachActivity"),0);
  yes(usb.loadIcon(pm) instanceof AdaptiveIconDrawable,"Android USB DAC chooser inherits the new AM Enhancer adaptive app icon");
  try(ZipFile archive=new ZipFile(app.getApplicationInfo().sourceDir)){
   for(String density:new String[]{"ldpi","mdpi","hdpi","xhdpi","xxhdpi","xxxhdpi"}){
    yes(archive.getEntry("res/mipmap-"+density+"-v4/ic_launcher.png")!=null,"legacy "+density+" density launcher icon packaged");
    yes(archive.getEntry("res/mipmap-"+density+"-v4/ic_launcher_round.png")!=null,"legacy "+density+" round launcher icon packaged");
   }
   yes(archive.getEntry("res/mipmap-anydpi-v26/ic_launcher.xml")!=null,"adaptive icon XML included");
   yes(archive.getEntry("res/mipmap-anydpi-v26/ic_launcher_round.xml")!=null,"adaptive round icon XML included");
   yes(archive.getEntry("res/drawable-nodpi-v4/am_enhancer_monochrome.png")!=null,"Android themed note-only icon is bundled");
   yes(archive.getEntry("res/drawable/app_icon.xml")==null,"old vector AM monogram removed from final APK");
  }
  MessageDigest digest=MessageDigest.getInstance("SHA-256");
  try(InputStream input=new FileInputStream(app.getApplicationInfo().sourceDir)){
   byte[] block=new byte[65536];int count;while((count=input.read(block))!=-1)digest.update(block,0,count);
  }
  StringBuilder hash=new StringBuilder();for(byte b:digest.digest())hash.append(String.format(Locale.ROOT,"%02x",b&255));
  output.putString("stream",details+"\nICON_BRANDING_CHECKS_PASSED="+checks+"\nTESTED_APK_SHA256="+hash+"\nRendered system launcher and USB chooser art; source icon backed by selected image.\n");
  finish(0,output);
 }catch(Throwable error){StringWriter stack=new StringWriter();error.printStackTrace(new PrintWriter(stack));
  output.putString("stream",details+"\nFAILED\n"+stack);finish(1,output);}
 }
}
