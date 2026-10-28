package cn.cxits.amenhancer;
public final class UsbVolumeScaleTests {
 static int n;static void ok(boolean yes,String why){n++;if(!yes)throw new AssertionError(why);}
 public static void main(String[] a){
  float previous=-1;
  for(int i=-20;i<=120;i++){
   float g=UsbVolumeScale.gain(i);ok(Float.isFinite(g)&&g>=0&&g<=1,"safe gain range");ok(g>=previous,"monotonic level curve");previous=g;
   for(float host:new float[]{0f,.05f,.2f,.8f,1f,1.4f}){float mixed=UsbVolumeScale.combine(host,i);ok(mixed<=Math.min(host,1f)+.000001f,"does not amplify/undo Sound Check");ok(mixed>=0,"nonnegative effective gain");}
  }
  ok(UsbVolumeScale.gain(0)==0f,"mute has exact zero");ok(UsbVolumeScale.gain(100)==1f,"max has exact unity");
  ok(UsbVolumeScale.adjust(50,1,50)==52&&UsbVolumeScale.adjust(50,-1,50)==48,"physical step is two points");
  ok(UsbVolumeScale.adjust(100,1,100)==100&&UsbVolumeScale.adjust(0,-1,0)==0,"bounds never wrap");
  ok(UsbVolumeScale.adjust(45,101,45)==0,"mute toggle");ok(UsbVolumeScale.adjust(0,101,90)==60,"restore after mute is capped");
  ok(UsbVolumeScale.freshConnection(100)==60&&UsbVolumeScale.freshConnection(0)==0,"reconnect never jumps above safety ceiling");
  ok(UsbVolumeScale.gain(UsbVolumeScale.DEFAULT)<.02f,"first-use gain starts attenuated");
  try{UsbVolumeScale.combine(Float.NaN,50);throw new AssertionError("NaN accepted");}catch(IllegalArgumentException expected){n++;}
  System.out.println("USB user volume: "+n+" assertions passed");
 }
}
