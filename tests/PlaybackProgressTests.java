package cn.cxits.amenhancer;
import java.nio.*;
public final class PlaybackProgressTests {
 static int assertions;static void check(boolean v,String s){assertions++;if(!v)throw new AssertionError(s);}
 static final class Endpoint implements Transport {
  final StreamState state=new StreamState();long done;float gain=1;boolean nativeRunning;int starts;long outputFrames;
  void maybeStart(){if(state.needsStart()){nativeRunning=true;starts++;state.started();}}
  public int write(ByteBuffer b){int n=b.remaining();state.written(n/4);maybeStart();return n;}
  public void play(){state.play();maybeStart();}public void pause(){nativeRunning=false;state.pause();}
  public void flush(){nativeRunning=false;state.flushed();done=0;}
  public void drain(){}public void setVolume(float v){gain=VolumePolicy.normalize(v);}
  public boolean pending(){return done<state.accepted();}public long completed(){return done;}public long accepted(){return state.accepted();}public String failure(){return null;}public void close(){state.close();nativeRunning=false;}
  void service(){if(nativeRunning&&state.playing()){outputFrames+=state.accepted()-done;done=state.accepted();}}
 }
 public static void main(String[] args){
  for(float gain:new float[]{0f,.0001f,.2f,.5f,.8f,.99999994f,1f}){
   Endpoint out=new Endpoint();SinkEngine engine=new SinkEngine(f->out);engine.volume(gain);engine.configure(new PcmFormat(2,2,48000,null,0,0));engine.play();
   check(engine.handle(ByteBuffer.allocateDirect(1920),1000000),"first input accepted");check(out.gain==gain,"host gain preserved");out.service();
   check(out.done==480,"all gain values consume real PCM frames");check(engine.position()==1010000,"audio clock progresses, even deliberate zero volume");
   engine.flush();check(!out.nativeRunning,"native flush really stops the device");
   check(engine.handle(ByteBuffer.allocateDirect(1920),5000000),"post-seek input accepted without extra play");out.service();
   check(out.starts==2,"post-flush data restarts native stream");check(engine.position()==5010000,"post-seek clock anchored and advancing");
   engine.pause();engine.flush();engine.handle(ByteBuffer.allocateDirect(1920),9000000);out.service();check(out.done==0,"paused seek must not autoplay");engine.play();out.service();check(engine.position()==9010000,"explicit resume advances queued data");
   engine.reset();
  }
  ProgressGuard guard=new ProgressGuard();check(!guard.stalled(0,true,480,0,5000),"first pending wait starts timer");check(!guard.stalled(4999,true,960,0,5000),"accepted growth is not completed progress");check(guard.stalled(5000,true,960,0,5000),"stalled clock fails even without a queue snapshot");
  check(!guard.stalled(6000,true,960,480,5000),"actual completed frames reset watchdog");check(!guard.stalled(11000,false,960,480,5000),"pause suspends timeout");check(!guard.stalled(12000,true,480,480,5000),"no outstanding PCM is not a stall");
  check(VolumePolicy.normalize(5f)==1f,"never amplify");for(float bad:new float[]{-1f,Float.NaN,Float.POSITIVE_INFINITY}){try{VolumePolicy.normalize(bad);throw new AssertionError("invalid volume accepted");}catch(IllegalArgumentException expected){assertions++;}}
  System.out.println("Playback gain/clock/flush: "+assertions+" assertions passed");
 }
}
