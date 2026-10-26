package org.research.amhifi;
import java.util.ArrayDeque;
/** Maps USB completion counts to media time. It does not claim to measure analog DAC presentation time. */
final class FrameTimeline {
    private static final class Segment {final long frame,pts;final int rate;Segment(long f,long p,int r){frame=f;pts=p;rate=r;}}
    private final ArrayDeque<Segment> segments=new ArrayDeque<>();
    void reset(){segments.clear();}
    void anchor(long frame,long pts,int rate){
        if(frame<0||rate<=0)throw new IllegalArgumentException();
        if(!segments.isEmpty()&&frame<segments.peekLast().frame)throw new IllegalArgumentException("Backward frame anchor");
        if(!segments.isEmpty()&&frame==segments.peekLast().frame)segments.removeLast();
        if(segments.size()>=64)throw new IllegalStateException("Too many queued discontinuities");
        segments.addLast(new Segment(frame,Math.max(0,pts),rate));
    }
    long position(long completed,long accepted){
        if(segments.isEmpty())return Long.MIN_VALUE;
        long frame=Math.max(0,Math.min(completed,accepted));
        while(segments.size()>1){Segment first=segments.removeFirst();if(segments.peekFirst().frame<=frame)continue;segments.addFirst(first);break;}
        Segment s=segments.peekFirst();return s.pts+Math.max(0,frame-s.frame)*1000000L/s.rate;
    }
}
