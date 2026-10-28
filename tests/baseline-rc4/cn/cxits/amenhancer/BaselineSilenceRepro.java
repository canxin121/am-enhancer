package cn.cxits.amenhancer;
import java.nio.ByteBuffer;
public final class BaselineSilenceRepro {
 static final class Model implements Transport {
  boolean muted,playing;long accepted,completed;
  public int write(ByteBuffer b){int n=b.remaining();accepted+=n/4;return n;}
  public void play(){playing=true;}public void pause(){playing=false;}public void flush(){accepted=completed=0;playing=false;}public void drain(){}
  public void setMuted(boolean b){muted=b;}public boolean pending(){return completed<accepted;}public long completed(){return completed;}public long accepted(){return accepted;}public String failure(){return null;}public void close(){}
  void usbService(){if(playing&&!muted)completed=accepted;}
 }
 public static void main(String[] x){
  for(float v:new float[]{1f,.8f,.5f,.2f,0f}){
   Model t=new Model();SinkEngine e=new SinkEngine(f->t);e.configure(new PcmFormat(2,2,48000,null,0,0));e.volume(v);e.play();
   e.handle(ByteBuffer.allocateDirect(1920),1000000);t.usbService();
   System.out.println("baseline gain="+v+" focus_muted="+t.muted+" accepted="+t.accepted+" completed="+t.completed+" audio_clock_us="+e.position());
   if(v>0f&&v<1f&&(!t.muted||t.completed!=0))throw new AssertionError("Expected baseline regression did not reproduce");
  }
 }
}
