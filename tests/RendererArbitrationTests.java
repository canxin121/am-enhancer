package cn.cxits.amenhancer;
import java.nio.*;import java.io.*;import java.util.*;import java.util.concurrent.*;
/** Reproduces simultaneous 16/24-bit renderer priming without inventing a second DAC. */
public final class RendererArbitrationTests {
 static int n;static void ok(boolean value,String name){n++;if(!value)throw new AssertionError(name);}
 static final class Hardware {
  int owners,maxOwners,opens,tailDelays;boolean busy;Fake current;final List<Fake> history=new ArrayList<>();
  Transport open(PcmFormat f,float gain){if(busy)throw new UsbLeaseBusyException();ok(owners==0,"physical DAC has exactly one owner before open");Fake out=new Fake(this,f);current=out;history.add(out);owners++;opens++;maxOwners=Math.max(maxOwners,owners);return out;}
  void advance(){if(current!=null)current.advance(257);}
 }
 static final class Fake implements Transport {
  final Hardware hw;final PcmFormat format;final ByteArrayOutputStream received=new ByteArrayOutputStream();long accepted,completed;boolean playing,closed,drained;float gain;
  Fake(Hardware h,PcmFormat f){hw=h;format=f;}
  public int write(ByteBuffer b){if(closed)throw new AssertionError("write after native release");int frames=(int)Math.min(b.remaining()/format.frameBytes,2048-(accepted-completed));if(frames<=0)return 0;int bytes=frames*format.frameBytes;byte[] copy=new byte[bytes];b.duplicate().get(copy);received.write(copy,0,bytes);accepted+=frames;return bytes;}
  void advance(int frames){if(playing)completed+=Math.min(frames,accepted-completed);}
  public void play(){playing=true;}public void pause(){playing=false;}public void flush(){accepted=completed=0;received.reset();}public void drain(){if(hw.tailDelays>0){hw.tailDelays--;throw new UsbDrainPendingException();}drained=true;}public void setVolume(float g){gain=g;}
  public boolean pending(){return accepted>completed;}public long accepted(){return accepted;}public long completed(){return completed;}public String failure(){return null;}
  public void close(){if(closed)return;closed=true;hw.owners--;if(hw.current==this)hw.current=null;}
 }
 static ByteBuffer data(PcmFormat f,int frames,int seed){ByteBuffer b=ByteBuffer.allocateDirect(frames*f.frameBytes);for(int i=0;i<b.capacity();i++)b.put((byte)(i*7+seed));return (ByteBuffer)b.flip();}
 static void enqueue(Transport t,ByteBuffer b){int used=t.write(b);b.position(b.position()+used);}
 static void finish(PcmArbiter arb,Hardware hw,Transport t,long start){t.drain();for(int i=0;i<10000&&t.pending();i++){arb.tick(start+i*12);hw.advance();}arb.tick(start+120001);ok(!t.pending(),"track drains without a lease conflict");}
 public static void main(String[] args)throws Exception{
  Hardware hw=new Hardware();List<String> events=new ArrayList<>();PcmArbiter arb=new PcmArbiter(hw::open,(name,detail)->events.add(name));
  PcmFormat f16=new PcmFormat(2,2,44100,null,0,0),f24=new PcmFormat(21,2,44100,null,0,0);
  // A competing media app may previously have paused Apple. A later genuine
  // Play must reuse the same physical USB lease and continue the PCM clock;
  // no UI USB toggle, duplicate owner or invented completed frames.
  Hardware resumeHw=new Hardware();PcmArbiter resumeArb=new PcmArbiter(resumeHw::open,(event,detail)->{});
  Transport resuming=resumeArb.open(f16);resuming.play();enqueue(resuming,data(f16,1200,89));resumeArb.tick(0);
  resumeHw.advance();resumeArb.tick(12);
  long resumeBefore=resuming.completed();ok(resumeBefore>0&&resumeBefore<1200,"initial physical output advanced before focus interruption");
  resuming.pause();resumeArb.tick(24);
  ok(resumeHw.opens==1&&resumeHw.owners==1&&!resumeHw.current.playing,"temporary pause retains exactly one USB lease");
  resumeHw.advance();resumeArb.tick(36);
  ok(resuming.completed()==resumeBefore,"paused interval does not fake sample completion");
  resuming.play();resumeArb.tick(48);
  ok(resumeHw.opens==1&&resumeHw.current.playing,"explicit Play resumes in the same USB session without toggling");
  for(int i=0;i<20&&resuming.pending();i++){resumeHw.advance();resumeArb.tick(60+i*12);}
  ok(resuming.completed()==1200&&resuming.failure()==null,"all queued PCM completes after same-session playback recovery");
  resuming.close();resumeArb.tick(500);
  ok(resumeHw.owners==0,"recovered session still releases USB after explicit stop");
  Transport a=arb.open(f16);a.play();ByteBuffer ab=data(f16,1000,1);enqueue(a,ab);arb.tick(0);ok(hw.owners==1,"first renderer owns DAC");
  Transport b=arb.open(f24);b.setVolume(0);b.play();ByteBuffer bb=data(f24,1000,2);enqueue(b,bb);for(int i=0;i<10;i++){arb.tick(i*12);hw.advance();}
  ok(b.accepted()==1000&&b.completed()==0&&b.pending(),"muted next renderer primes and becomes ready without claiming hardware progress");ok(hw.opens==1&&a.failure()==null&&b.failure()==null,"next-renderer warmup neither opens second DAC nor faults active output");
  b.setVolume(1);finish(arb,hw,a,300);for(int i=0;i<10;i++){arb.tick(130000+i*12);hw.advance();}ok(hw.opens==2&&b.completed()>0,"next renderer gets the same single DAC after predecessor drain");a.close();arb.tick(131000);ok(hw.owners==1&&b.failure()==null,"late reset of previous renderer does not stop current owner");finish(arb,hw,b,140000);b.close();arb.tick(270000);ok(hw.owners==0,"completed tracks release physical owner");
  ok(Arrays.equals(hw.history.get(0).received.toByteArray(),bytes(data(f16,1000,1))),"first renderer source bytes preserved");ok(Arrays.equals(hw.history.get(1).received.toByteArray(),bytes(data(f24,1000,2))),"second renderer source bytes preserved without mixing");
  // Many transitions model long playback without waiting for song-length wall time.
  for(int i=0;i<300;i++){PcmFormat f=i%2==0?f16:f24;Transport current=arb.open(f);current.play();ByteBuffer input=data(f,3000,i);long clock=300000+i*20000L;for(int t=0;input.hasRemaining()&&t<1000;t++){enqueue(current,input);arb.tick(clock+t*12);hw.advance();}ok(!input.hasRemaining(),"bounded producer eventually accepted all PCM");finish(arb,hw,current,clock+1000);current.close();arb.tick(clock+15000);ok(current.failure()==null&&hw.maxOwners==1,"long playlist never acquires competing DAC owners");}
  Hardware other=new Hardware();other.busy=true;PcmArbiter wait=new PcmArbiter(other::open,(x,y)->{});Transport queued=wait.open(f24);queued.play();enqueue(queued,data(f24,500,3));for(int i=0;i<10;i++)wait.tick(i*100);ok(queued.failure()==null&&queued.completed()==0,"busy provider is retryable backpressure, not global output failure");other.busy=false;wait.tick(1500);other.advance();wait.tick(1512);ok(queued.completed()>0,"waiting renderer proceeds once existing lease releases");wait.closeAll();wait.tick(1600);ok(other.owners==0,"explicit USB off clears active and standby owners");
  Hardware fullHw=new Hardware();PcmArbiter full=new PcmArbiter(fullHw::open,(x,y)->{});Transport first=full.open(f16);first.play();enqueue(first,data(f16,44100,1));full.tick(0);Transport standby=full.open(f24);standby.setVolume(0);standby.play();ByteBuffer excess=data(f24,44100*3,4);enqueue(standby,excess);ok(excess.hasRemaining()&&standby.accepted()==44100*2,"standby priming is limited to two seconds instead of unbounded memory");ok(standby.write(excess)==0&&standby.failure()==null,"full standby queue applies backpressure without fake completion");full.closeAll();full.tick(1);ok(fullHw.owners==0,"off releases output even with a full queued renderer");
  CountDownLatch entering=new CountDownLatch(1),leave=new CountDownLatch(1);Hardware slowHw=new Hardware();PcmArbiter slow=new PcmArbiter((f,g)->{entering.countDown();try{leave.await(2,TimeUnit.SECONDS);}catch(InterruptedException e){throw new RuntimeException(e);}return slowHw.open(f,g);},(x,y)->{});Transport s=slow.open(f16);s.play();enqueue(s,data(f16,100,1));Thread thread=new Thread(()->slow.tick(0));thread.start();ok(entering.await(1,TimeUnit.SECONDS),"physical opening test started");long before=System.nanoTime();s.pause();slow.closeAll();ok(TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-before)<100,"pause/off does not block behind native or Binder open lock");leave.countDown();thread.join(3000);ok(!thread.isAlive()&&slowHw.owners==0,"canceled late open is closed before becoming owner");
  Hardware tailHw=new Hardware();tailHw.tailDelays=3;List<String> tailEvents=new ArrayList<>();PcmArbiter tail=new PcmArbiter(tailHw::open,(event,detail)->tailEvents.add(event));Transport resampled=tail.open(f16);resampled.play();enqueue(resampled,data(f16,1500,9));resampled.drain();for(int i=0;i<12;i++){tail.tick(i*12);tailHw.advance();}ok(resampled.failure()==null,"bounded resampler-tail backpressure does not become a fatal USB fault");ok(tailHw.tailDelays==0&&tailEvents.contains("USB_DRAIN_WAIT"),"drain retries after real physical progress without opening another owner");ok(resampled.completed()==1500&&tailHw.opens==1,"tail retry preserves exact sample completion and device ownership");tail.closeAll();tail.tick(200);ok(tailHw.owners==0,"off closes a transport that previously had tail backpressure");
  // User saves output specifications DURING actual in-progress source PCM: no renderer
  // reset, dropped samples, duplicate DAC ownership or new play request is permitted.
  Hardware liveHw=new Hardware();List<String> liveEvents=new ArrayList<>();PcmArbiter live=new PcmArbiter(liveHw::open,(event,details)->liveEvents.add(event));
  Transport playing=live.open(f16);playing.play();byte[] original=bytes(data(f16,1200,71));
  enqueue(playing,data(f16,1200,71));live.tick(0);liveHw.advance();live.tick(12);
  long beforeChange=playing.completed();ok(beforeChange>0&&beforeChange<1200,"format change occurs during actual partial hardware completion");
  live.requestOutputRevision(2);live.requestOutputRevision(2);live.requestOutputRevision(3);
  live.tick(24);ok(liveHw.opens==2&&liveHw.maxOwners==1,"live format update releases old physical lease before immediately opening the new one");
  ok(live.appliedOutputRevision()==3&&live.requestedOutputRevision()==3,"multiple rapid saves coalesce into the latest acknowledged output revision");
  ok(playing.failure()==null&&playing.pending(),"format change preserves renderer and uncompleted PCM, without forcing play again");
  for(int i=0;i<150&&playing.pending();i++){liveHw.advance();live.tick(36+i*12);}
  ok(!playing.pending()&&playing.completed()==1200,"live switch resumes genuine completed clock without fabricated or missing frames");
  ByteArrayOutputStream actuallyRendered=new ByteArrayOutputStream();for(Fake output:liveHw.history){int played=(int)(output.completed*output.format.frameBytes);byte[] bytes=output.received.toByteArray();actuallyRendered.write(bytes,0,Math.min(played,bytes.length));}
  ok(Arrays.equals(original,actuallyRendered.toByteArray()),"all PCM completed across live DAC reopen is byte-identical and in original order");
  int physicalOpens=liveHw.opens;live.requestOutputRevision(3);live.tick(3000);ok(liveHw.opens==physicalOpens,"repeated notification for the same save cannot interrupt playback twice");
  live.requestOutputRevision(4);live.tick(3012);ok(liveHw.opens==physicalOpens,"no unnecessary device reopen when the current track has finished and is idle");
  playing.close();live.tick(3024);ok(liveHw.owners==0,"closing a reconfigured renderer releases the only physical owner");
  UsbPresenceGuard presence=new UsbPresenceGuard();ok(presence.observe("dac",true,true,0)==0,"present DAC ignores stale detach hint");ok(presence.observe("dac",false,true,100)==1,"first inventory gap cannot stop progressing audio");ok(presence.observe("dac",false,true,5000)==1,"continued real frame progress survives temporary device-list gaps");ok(presence.observe("dac",true,true,5100)==0,"reappearing device cancels missing suspicion");ok(presence.observe("dac",false,false,5200)==1,"real removal begins bounded confirmation");ok(presence.observe("dac",false,false,6500)==2,"sustained absence with no progress confirms unplug");
  System.out.println("Renderer handoff and presence: "+n+" assertions passed; 300 successive track transitions, max physical owners=1");
 }
 static byte[] bytes(ByteBuffer b){byte[] out=new byte[b.remaining()];b.get(out);return out;}
}
