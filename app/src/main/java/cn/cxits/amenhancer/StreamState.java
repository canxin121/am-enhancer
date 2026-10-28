package cn.cxits.amenhancer;
/** Mirrors the native start/stop contract. Flush stops the native stream even during playback. */
final class StreamState {
    private boolean requested,started;
    private long accepted;
    synchronized void play(){requested=true;}
    synchronized void pause(){requested=false;started=false;}
    synchronized void written(long frames){if(frames<0)throw new IllegalArgumentException("negative frames");accepted=Math.addExact(accepted,frames);}
    synchronized boolean needsStart(){return requested&&!started&&accepted>0;}
    synchronized void started(){if(!requested||accepted==0)throw new IllegalStateException("start without playback/data");started=true;}
    synchronized void flushed(){accepted=0;started=false;}
    synchronized void close(){requested=false;started=false;accepted=0;}
    synchronized boolean playing(){return requested;}
    synchronized boolean running(){return started;}
    synchronized long accepted(){return accepted;}
}
