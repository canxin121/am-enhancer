package cn.cxits.amenhancer;
import java.nio.ByteBuffer;
import java.util.*;

/** One physical owner; bounded standby priming. No PCM mixing, no synthetic completed frames. */
final class PcmArbiter {
 interface Factory {Transport open(PcmFormat format,float gain);}
 interface Events {void event(String name,String detail);}
 private final Factory factory;private final Events events;private final ArrayList<Slot> slots=new ArrayList<>();
 private final ByteBuffer scratch=ByteBuffer.allocateDirect(65536);
 private Slot active;private long serial;private boolean pumping;private long requestedOutputRevision,releasedOutputRevision,appliedOutputRevision;
 PcmArbiter(Factory factory,Events events){this.factory=factory;this.events=events;}
 synchronized void requestOutputRevision(long revision){
  if(revision<=requestedOutputRevision)return;
  requestedOutputRevision=revision;
  events.event("USB_OUTPUT_CHANGE_REQUESTED","revision="+revision+" keep_source_queue=true");
 }
 synchronized long appliedOutputRevision(){return appliedOutputRevision;}
 synchronized long requestedOutputRevision(){return requestedOutputRevision;}
 synchronized Transport open(PcmFormat f){cleanup();if(slots.size()>=4)throw new IllegalStateException("More than four simultaneous USB renderers");Slot s=new Slot(f,++serial);slots.add(s);events.event("USB_RENDERER_QUEUED","id="+s.id+" source="+f+" bounded_priming=true");return s;}
 private void cleanup(){slots.removeIf(s->s!=active&&(s.closed||s.ended));}
 private void register(Slot s){if(!slots.contains(s)&&!s.closed)slots.add(s);}
 private Slot nextReady(){Slot fallback=null;for(Slot s:slots){if(s==active||s.closed||s.ended||s.suspended||s.fault!=null||s.accepted<=s.completed)continue;if(fallback==null)fallback=s;if(s.playing&&s.gain>0)return s;}return fallback;}
 /** Called by one pump thread. All USB/Binder calls intentionally run outside the state lock. */
 boolean tick(long now){synchronized(this){if(pumping)return true;pumping=true;}
  try{return step(now);}finally{synchronized(this){pumping=false;}}
 }
 private boolean step(long now){
  Slot s;Transport backend;boolean release=false;
  synchronized(this){cleanup();s=active;backend=s==null?null:s.backend;release=s!=null&&(s.closed||s.fault!=null);}
  if(release){Slot candidate;synchronized(this){candidate=nextReady();}if(candidate==null||!reuse(s,candidate))release(s,false);s=null;backend=null;}
  if(s!=null){
   try{poll(s,backend);String error=backend.failure();if(error!=null)throw new IllegalStateException(error);}
   catch(Throwable error){failed(s,error);s=null;backend=null;}
  }
  // Live output settings change: on the USB owner thread, withdraw only the physical
  // stream. Source buffers, playback intent, completed clocks and renderer identity survive.
  Slot changeOwner;long changeRevision;
  synchronized(this){changeRevision=requestedOutputRevision;changeOwner=active!=null&&changeRevision>releasedOutputRevision?active:null;
   if(changeOwner==null&&active==null&&changeRevision>releasedOutputRevision)releasedOutputRevision=changeRevision;}
  if(changeOwner!=null){
   events.event("USB_OUTPUT_CHANGE_BEGIN","revision="+changeRevision+" renderer="+changeOwner.id+" source_completed_retained=true");
   release(changeOwner,false);
   synchronized(this){releasedOutputRevision=Math.max(releasedOutputRevision,changeRevision);}
  }
  Slot next;boolean handoff;
  synchronized(this){next=nextReady();s=active;handoff=s!=null&&next!=null&&next.playing&&next.gain>0&&(!s.playing||s.gain==0f);if(handoff)s.suspended=true;}
  if(handoff){events.event("USB_RENDERER_HANDOFF","from="+s.id+" to="+next.id+" reason=paused_or_muted source_queue_preserved=true");if(!reuse(s,next))release(s,false);}
  synchronized(this){s=active;next=s==null?nextReady():null;}
  if(next!=null&&now>=next.retryAt){
   Transport opened=null;float gain;boolean selected;
   synchronized(this){gain=next.gain;selected=!next.closed&&!next.suspended;}
   if(selected){try{
     long openRevision; synchronized(this){openRevision=releasedOutputRevision;}
     opened=factory.open(next.format,gain);if(opened==null)throw new IllegalStateException("Missing physical transport");
     synchronized(this){if(!next.closed&&!next.suspended&&active==null){next.backend=opened;next.base=next.completed;next.sent=next.completed;next.backendEpoch=next.epoch;next.lastGain=gain;next.lastPlaying=false;next.drained=false;active=next;appliedOutputRevision=Math.max(appliedOutputRevision,openRevision);opened=null;events.event("USB_RENDERER_ACTIVE","id="+next.id+" physical_owner_count=1 applied_output_revision="+appliedOutputRevision);}}
    }catch(UsbLeaseBusyException busy){synchronized(this){next.retryAt=now+250;if(!next.busyReported){next.busyReported=true;events.event("USB_RENDERER_WAITING","id="+next.id+" live owner retained; no global fault");}}}
    catch(Throwable error){failed(next,error);}
    finally{if(opened!=null)opened.close();}
   }
  }
  synchronized(this){s=active;backend=s==null?null:s.backend;}
  if(s!=null&&backend!=null){try{
    int epoch;boolean flush,playing;float gain;
    synchronized(this){epoch=s.epoch;flush=s.backendEpoch!=epoch;playing=s.playing;gain=s.gain;}
    if(flush){backend.flush();synchronized(this){if(s.epoch==epoch){s.backendEpoch=epoch;s.base=s.sent=s.completed=0;s.drained=false;}}}
    if(gain!=s.lastGain){backend.setVolume(gain);s.lastGain=gain;}
    if(playing!=s.lastPlaying){if(playing)backend.play();else backend.pause();s.lastPlaying=playing;}
    for(int n=0;n<8;n++){
     int bytes;long start;int currentEpoch;
     synchronized(this){if(s.closed||s.backend!=backend||s.backendEpoch!=s.epoch||s.sent>=s.accepted)break;start=s.sent;currentEpoch=s.epoch;int offset=(int)(start%s.capacityFrames)*s.format.frameBytes;int frames=(int)Math.min(s.accepted-start,s.capacityFrames-start%s.capacityFrames);bytes=Math.min(frames*s.format.frameBytes,scratch.capacity());bytes-=bytes%s.format.frameBytes;ByteBuffer data=s.ring.duplicate();data.position(offset);data.limit(offset+bytes);scratch.clear();scratch.put(data);scratch.flip();}
     int used=backend.write(scratch);if(used<0||used>bytes||used%s.format.frameBytes!=0)throw new IllegalStateException("Invalid physical partial write");
     synchronized(this){if(s.epoch==currentEpoch&&s.sent==start)s.sent+=used/s.format.frameBytes;}if(used==0)break;
    }
    boolean drain;int drainEpoch;synchronized(this){drain=s.eos&&s.sent==s.accepted&&!s.drained;drainEpoch=s.epoch;}
    if(drain){try{backend.drain();synchronized(this){if(s.epoch==drainEpoch){s.drained=true;s.drainWaitReported=false;}}}catch(UsbDrainPendingException pending){synchronized(this){if(!s.drainWaitReported){s.drainWaitReported=true;events.event("USB_DRAIN_WAIT","id="+s.id+" buffered resampler tail; retry after actual device progress");}}}}
    poll(s,backend);boolean ended;synchronized(this){ended=s.eos&&s.sent==s.accepted&&s.drained;}
    if(ended&&!backend.pending()){synchronized(this){if(s.epoch==drainEpoch&&s.eos&&s.sent==s.accepted)s.completed=s.accepted;else ended=false;}if(ended){Slot candidate;boolean first;synchronized(this){candidate=nextReady();first=!s.endReported;s.endReported=true;}if(first)events.event("USB_RENDERER_DRAINED","id="+s.id+" source_frames="+s.completed);if(candidate!=null){if(!reuse(s,candidate))release(s,true);}}}
   }catch(Throwable error){failed(s,error);}
  }
  synchronized(this){cleanup();if(active!=null&&active.playing&&active.accepted>active.completed)return true;Slot waiting=nextReady();return waiting!=null;}
 }
 private boolean reuse(Slot previous,Slot next){
  Transport t;int epoch;float gain;boolean wasClosed;
  synchronized(this){t=previous.backend;epoch=next.epoch;gain=next.gain;wasClosed=previous.closed;if(next.closed||!next.playing||!(t instanceof ReconfigurableTransport))return false;}
  try{if(wasClosed)t.flush();else if(t.pending())return false;if(!((ReconfigurableTransport)t).reconfigure(next.format,gain))return false;
   boolean keep;synchronized(this){keep=!next.closed&&next.epoch==epoch;previous.backend=null;previous.ended=true;previous.suspended=true;slots.remove(previous);if(active==previous)active=null;if(keep){next.backend=t;next.base=next.completed;next.sent=next.completed;next.backendEpoch=epoch;next.lastGain=gain;next.lastPlaying=false;next.drained=false;active=next;}}
   if(!keep)t.close();else events.event("USB_RENDERER_REUSED","from="+previous.id+" to="+next.id+" same_verified_DAC=true no_second_lease=true");return true;
  }catch(Throwable ignored){return false;}
 }
 private void poll(Slot s,Transport t){if(t==null)return;int epoch;long base;synchronized(this){epoch=s.epoch;base=s.base;}long actual=t.completed();synchronized(this){if(s.backend==t&&s.epoch==epoch&&s.backendEpoch==epoch)s.completed=Math.max(s.completed,Math.min(s.accepted,base+actual));}}
 private void release(Slot s,boolean ended){Transport t;synchronized(this){t=s.backend;}try{poll(s,t);}catch(Throwable ignored){}synchronized(this){s.backend=null;if(active==s)active=null;s.sent=s.completed;s.base=s.completed;s.drained=false;s.ended=ended;if(ended||s.closed)slots.remove(s);}if(t!=null)t.close();}
 private void failed(Slot s,Throwable error){synchronized(this){s.fault=error.getClass().getSimpleName()+": "+String.valueOf(error.getMessage());}try{release(s,false);}catch(Throwable ignored){}events.event("USB_RENDERER_FAILED","id="+s.id+" "+s.fault);}
 synchronized void closeAll(){for(Slot s:slots)s.closed=true;}
 synchronized int ownerCount(){return active==null?0:1;}
 synchronized int rendererCount(){return slots.size();}
 private final class Slot implements Transport {
  final long id;final PcmFormat format;final int capacityFrames;final ByteBuffer ring;
  long accepted,completed,sent,base,retryAt;int epoch,backendEpoch;float gain=1,lastGain=Float.NaN;boolean playing,lastPlaying,eos,drained,ended,closed,suspended,busyReported,endReported,drainWaitReported;String fault;Transport backend;
  Slot(PcmFormat f,long id){format=f;this.id=id;capacityFrames=Math.max(1,Math.min(f.rate*2,(4*1024*1024)/f.frameBytes));ring=ByteBuffer.allocateDirect(capacityFrames*f.frameBytes);}
  public int write(ByteBuffer input){synchronized(PcmArbiter.this){if(closed||fault!=null)return 0;if(input.remaining()%format.frameBytes!=0)throw new IllegalArgumentException("Partial source frame");int frames=(int)Math.min(input.remaining()/format.frameBytes,capacityFrames-(accepted-completed));if(frames<=0)return 0;ended=eos=endReported=false;register(this);int bytes=frames*format.frameBytes,offset=(int)(accepted%capacityFrames)*format.frameBytes,first=Math.min(bytes,ring.capacity()-offset);ByteBuffer copy=input.duplicate(),target=ring.duplicate();copy.limit(copy.position()+first);target.position(offset);target.put(copy);if(first<bytes){copy=input.duplicate();copy.position(input.position()+first);copy.limit(input.position()+bytes);target=ring.duplicate();target.position(0);target.put(copy);}accepted+=frames;return bytes;}}
  public void play(){synchronized(PcmArbiter.this){if(!closed){playing=true;suspended=false;}}}
  public void pause(){synchronized(PcmArbiter.this){playing=false;}}
  public void setVolume(float value){synchronized(PcmArbiter.this){float next=VolumePolicy.normalize(value);if(next>0&&gain==0)suspended=false;gain=next;}}
  public void flush(){synchronized(PcmArbiter.this){epoch++;accepted=completed=sent=base=0;eos=drained=ended=suspended=endReported=false;}}
  public void drain(){synchronized(PcmArbiter.this){eos=true;}}
  public boolean pending(){synchronized(PcmArbiter.this){return !closed&&accepted>completed;}}
  public long completed(){synchronized(PcmArbiter.this){return completed;}}
  public long accepted(){synchronized(PcmArbiter.this){return accepted;}}
  public String failure(){synchronized(PcmArbiter.this){return fault;}}
  public void close(){synchronized(PcmArbiter.this){closed=true;events.event("USB_RENDERER_RELEASED","id="+id);}}
 }
}
