package org.research.amhifi;
import android.os.Bundle;
import java.util.*;
/** Only observed PCM/DAC information. No guessed source codec, Bluetooth route or bit-perfect claim. */
final class AudioInfoModel {
 final String mode,source,processing,output,device,summary,footnote;final boolean usb;
 AudioInfoModel(Bundle state){
  boolean modeUsb="usb".equals(state.getString("mode"));usb=modeUsb&&state.getBoolean("leased");boolean fault=state.getBoolean("faultBlocking");
  Bundle audio=state.getBundle("audio"),volume=state.getBundle("usbVolume"),effects=state.getBundle("processing");
  mode=fault?"输出已暂停":usb?"USB 独占":modeUsb?"等待 USB 播放":"系统输出";
  source=usb&&audio!=null?format(audio.getLong("sourceBits"),audio.getLong("sourceRate")):"由 Apple Music 管理";
  output=usb&&audio!=null?format(audio.getLong("outputBits"),audio.getLong("outputRate")):modeUsb?"等待设备就绪":"跟随系统所选设备";
  String name=UiStyle.clean(state.getString("usbName",""),70);if(name.isEmpty()){ArrayList<Bundle> devices=state.getParcelableArrayList("usbDevices");if(devices!=null)for(Bundle d:devices)if(d.getString("id","").equals(state.getString("device",""))){name=UiStyle.clean(d.getString("name",""),70);break;}}
  device=usb?(name.isEmpty()?"USB DAC":name):"";
  if(usb){ArrayList<String> parts=new ArrayList<>();if(effects!=null&&effects.getBoolean("soundCheck"))parts.add("音量平衡 开");if(volume!=null&&volume.getBoolean("ready"))parts.add("音量 "+volume.getInt("level")+"%");processing=parts.isEmpty()?"原采样率 PCM":join(parts," · ");}
  else processing=modeUsb?"授权后开始播放":"Apple Music 原生输出";
  summary=usb?output:mode;
  footnote=fault?"打开日志可查看原因":usb?"原采样率":"";
 }
 static String format(long bits,long rate){if(bits<=0||rate<=0)return "尚无格式记录";double khz=rate/1000.0;String value=rate%1000==0?Long.toString(rate/1000):String.format(Locale.ROOT,"%.3f",khz).replaceAll("0+$","").replaceAll("\\.$","");return bits+" 位 · "+value+" kHz";}
 static String join(List<String> list,String delimiter){StringBuilder s=new StringBuilder();for(String v:list){if(s.length()>0)s.append(delimiter);s.append(v);}return s.toString();}
}
