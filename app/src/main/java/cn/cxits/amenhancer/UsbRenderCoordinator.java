package cn.cxits.amenhancer;
import android.os.*;
/** A single pump for physical USB ownership. Renderer priming remains bounded and non-fatal. */
final class UsbRenderCoordinator {
 private static final HandlerThread thread=new HandlerThread("AMEnhancer-USB-owner");static{thread.start();}
 private static final Handler worker=new Handler(thread.getLooper());private static boolean scheduled;
 private static final PcmArbiter arbiter=new PcmArbiter((format,gain)->{UsbSession session=new UsbSession(format);session.setVolume(gain);session.open();return session;},HostRuntime::log);
 private static final Runnable pump=()->{synchronized(UsbRenderCoordinator.class){scheduled=false;}boolean more=arbiter.tick(SystemClock.elapsedRealtime());if(more)schedule(12);};
 static Transport open(PcmFormat f){Transport inner=arbiter.open(f);return new Transport(){public int write(java.nio.ByteBuffer b){int n=inner.write(b);schedule(0);return n;}public void play(){inner.play();schedule(0);}public void pause(){inner.pause();schedule(0);}public void flush(){inner.flush();schedule(0);}public void drain(){inner.drain();schedule(0);}public void setVolume(float v){inner.setVolume(v);schedule(0);}public boolean pending(){return inner.pending();}public long completed(){return inner.completed();}public long accepted(){return inner.accepted();}public String failure(){return inner.failure();}public void close(){inner.close();schedule(0);}};}
 private static synchronized void schedule(long delay){if(scheduled)return;scheduled=true;worker.postDelayed(pump,delay);}
 static void requestOutputChange(long revision){arbiter.requestOutputRevision(revision);schedule(0);}
 static void closeAll(){arbiter.closeAll();schedule(0);}
 static Bundle snapshot(){Bundle b=new Bundle();b.putInt("physicalOwners",arbiter.ownerCount());b.putInt("renderers",arbiter.rendererCount());b.putLong("requestedOutputRevision",arbiter.requestedOutputRevision());b.putLong("appliedOutputRevision",arbiter.appliedOutputRevision());return b;}
 private UsbRenderCoordinator(){}
}
