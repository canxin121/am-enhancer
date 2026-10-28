package cn.cxits.amenhancer;
/** Pure state policy: no records before actual transport start, no permanent claim during a stall. */
final class AudioActivityState {
 static final long PROGRESS_GRACE_MS=3000;
 private boolean running,closed;private long lastProgress,lastCompleted;
 void started(long now){if(closed)return;running=true;lastProgress=now;lastCompleted=0;}
 boolean progress(long now,boolean playing,boolean nativeRunning,long completed){
  if(closed||!playing||!nativeRunning){running=false;return false;}
  if(!running){running=true;lastProgress=now;lastCompleted=completed;}
  if(completed>lastCompleted){lastCompleted=completed;lastProgress=now;}
  else if(completed<lastCompleted){lastCompleted=completed;lastProgress=now;}
  return now>=lastProgress&&now-lastProgress<=PROGRESS_GRACE_MS;
 }
 void paused(){running=false;lastCompleted=0;lastProgress=0;}
 void close(){closed=true;paused();}
 long age(long now){return running?Math.max(0,now-lastProgress):-1;}
}
