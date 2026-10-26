package org.research.amhifi;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
/** Streaming encoder-delay/padding removal. Bounded memory; contents never leave the playback pipeline. */
final class PcmGate {
    final int frameBytes;
    private int startBytes;
    private final byte[] tail;
    private int head,size;
    private final ByteBuffer ready;
    private boolean finished;
    long acceptedInputFrames,trimmedStartFrames,trimmedEndFrames;
    PcmGate(PcmFormat f,boolean applyDelay){
        frameBytes=f.frameBytes;startBytes=applyDelay?Math.multiplyExact(f.trimStart,frameBytes):0;
        tail=new byte[Math.multiplyExact(f.trimEnd,frameBytes)];
        ready=ByteBuffer.allocateDirect((65536/frameBytes)*frameBytes).order(ByteOrder.LITTLE_ENDIAN);ready.limit(0);
    }
    ByteBuffer pending(){return ready;}
    boolean hasOutput(){return ready.hasRemaining();}
    int heldTailFrames(){return size/frameBytes;}
    void consumeOutput(int bytes){if(bytes<0||bytes>ready.remaining()||bytes%frameBytes!=0)throw new IllegalArgumentException("invalid native partial write");ready.position(ready.position()+bytes);}
    int accept(ByteBuffer src){
        if(finished)throw new IllegalStateException("PCM after EOS");
        if(ready.hasRemaining())return 0;
        if(src.remaining()%frameBytes!=0)throw new IllegalArgumentException("Partial PCM frame");
        int before=src.position();
        int skip=Math.min(startBytes,src.remaining());src.position(src.position()+skip);startBytes-=skip;trimmedStartFrames+=skip/frameBytes;
        int take=Math.min(src.remaining(),ready.capacity()+tail.length-size);
        int emit=Math.max(0,size+take-tail.length);
        ready.clear();
        int fromTail=Math.min(emit,size);
        for(int n=0;n<fromTail;){int amount=Math.min(fromTail-n,tail.length-head);ready.put(tail,head,amount);head=(head+amount)%tail.length;n+=amount;size-=amount;}
        int fromSource=emit-fromTail;
        if(fromSource>0){ByteBuffer part=src.duplicate();part.limit(src.position()+fromSource);ready.put(part);src.position(src.position()+fromSource);}
        int retain=take-fromSource;
        while(retain>0){int end=(head+size)%tail.length;int n=Math.min(retain,tail.length-end);src.get(tail,end,n);size+=n;retain-=n;}
        ready.flip();int consumed=src.position()-before;acceptedInputFrames+=consumed/frameBytes;return consumed;
    }
    void finish(){finished=true;trimmedEndFrames+=size/frameBytes;size=0;head=0;}
    boolean ended(){return finished&&!ready.hasRemaining();}
}
