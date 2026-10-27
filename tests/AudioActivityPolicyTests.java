package org.research.amhifi;
public final class AudioActivityPolicyTests {
 static int n;static void ok(boolean b,String m){n++;if(!b)throw new AssertionError(m);}
 public static void main(String[] args){
  AudioActivityState state=new AudioActivityState();ok(!state.progress(100,false,false,0),"idle is never active");state.started(100);ok(state.progress(101,true,true,0),"actual start gets only bounded grace");ok(state.progress(1000,true,true,48000),"progress active");ok(!state.progress(4001,true,true,48000),"stalled stream loses activity");ok(state.progress(4100,true,true,50000),"actual completion recovers activity");state.paused();ok(!state.progress(4200,false,false,50000),"pause inactive");state.started(4300);ok(state.progress(4400,true,true,100),"seek counters may reset");state.close();ok(!state.progress(4500,true,true,99999),"closed never recovers");
  SystemGainEnvelope gain=new SystemGainEnvelope();ok(gain.gain(0)==1f,"unity exact");gain.volume(.5f);ok(gain.gain(0)==.5f,"system gain bounded");gain.volume(100f);ok(gain.gain(0)==1f,"never amplify");
  gain.apply(1,1,new float[]{0,1},new float[]{1,.2f},1000,2,0,-1,Float.NaN,0);
  for(int i=0;i<=1000;i++){float g=gain.gain(i);ok(g>=.19999f&&g<=1f,"duck stays bounded");if(i>0)ok(g<=1-(.8f*(i-1)/1000)+.00001f,"duck progresses monotonically");}
  ok(Math.abs(gain.gain(1000)-.2f)<.00001f,"duck reaches intended gain");gain.apply(1,0,null,null,1,0,1,-1,Float.NaN,1000);ok(Math.abs(gain.gain(1500)-.6f)<.0001f,"reverse restores along curve");ok(gain.gain(2000)==1f,"unduck unity");ok(!gain.animating(2000),"finished envelope schedules no ticks");
  gain.apply(2,1,new float[]{0,1},new float[]{1,0},100,2,0,-1,1f,2000);ok(gain.gain(2000)==0f,"system skip-to-end mute exact zero");gain.apply(2,0,null,null,1,0,2,-1,Float.NaN,2000);ok(gain.gain(2000)==1f,"terminate removes only named shape");
  SystemGainEnvelope reverse=new SystemGainEnvelope();reverse.apply(4,1,new float[]{0,1},new float[]{1,.2f},1000,2,0,-1,Float.NaN,0);reverse.gain(1000);reverse.apply(4,1,new float[]{0,1},new float[]{1,.2f},1000,2,1,-1,Float.NaN,1000);ok(Math.abs(reverse.gain(1500)-.6f)<.0001f,"full-configuration reverse retains progress instead of jumping to unity");ok(reverse.gain(2000)==1f,"full-configuration reverse ends at unity");
  try{gain.apply(3,1,new float[]{0,1},new float[]{1,2},100,2,0,-1,Float.NaN,0);throw new AssertionError("amplifying curve accepted");}catch(IllegalArgumentException expected){n++;}
  try{gain.volume(Float.NaN);throw new AssertionError("NaN accepted");}catch(IllegalArgumentException expected){n++;}
  System.out.println("External audio activity/gain policy: "+n+" assertions passed");
 }
}
