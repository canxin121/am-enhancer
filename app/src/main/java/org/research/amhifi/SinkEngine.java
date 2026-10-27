package org.research.amhifi;
import java.nio.ByteBuffer;
/** Pure-Java playback state machine. Used unchanged by the injected adapter and fake-device tests. */
final class SinkEngine {
    interface Factory {Transport open(PcmFormat format);}
    private final Factory factory;
    private Transport transport;
    private PcmFormat format,next;
    private PcmGate gate;
    private boolean playing,eos,needAnchor=true,seenInput;
    private float volume=1f;
    private String fault;
    private final FrameTimeline clock=new FrameTimeline();
    private ByteBuffer currentInput;
    SinkEngine(Factory f){factory=f;}
    void configure(PcmFormat f){
        checkFault();
        if(currentInput!=null&&currentInput.hasRemaining())throw new IllegalStateException("Configure while an input buffer is still unconsumed");
        if(format==null||(!seenInput&&transport==null)){format=f;gate=new PcmGate(f,true);eos=false;needAnchor=true;next=null;return;}
        next=f;gate.finish();
    }
    private void checkFault(){if(fault!=null)throw new IllegalStateException(fault);if(transport!=null&&transport.failure()!=null)throw new IllegalStateException(transport.failure());}
    void fail(String reason){fault=reason;if(transport!=null)transport.close();}
    private void ensureOpen(){
        checkFault();if(format==null)throw new IllegalStateException("AudioSink has not been configured");
        if(transport==null){transport=factory.open(format);transport.setVolume(volume);if(playing)transport.play();}
    }
    private void pump(){
        if(gate==null||!gate.hasOutput())return;ensureOpen();
        int n=transport.write(gate.pending());gate.consumeOutput(n);
    }
    private boolean applyNext(){
        if(next==null)return true;pump();if(gate.hasOutput())return false;
        boolean same=format.sameTransport(next);
        if(!same&&transport!=null){transport.drain();if(transport.pending())return false;}
        if(!same&&transport!=null){transport.close();transport=null;clock.reset();}
        format=next;next=null;gate=new PcmGate(format,true);seenInput=false;eos=false;needAnchor=true;currentInput=null;return true;
    }
    boolean handle(ByteBuffer b,long pts){
        checkFault();if(!applyNext())return false;ensureOpen();
        if(eos)throw new IllegalStateException("Unexpected PCM after EOS without configure/flush");
        if(b.remaining()%format.frameBytes!=0)throw new IllegalArgumentException("Partial source PCM frame");
        if(currentInput!=null&&currentInput!=b&&currentInput.hasRemaining())throw new IllegalStateException("Upstream replaced an unconsumed buffer");
        pump();if(gate.hasOutput())return false;
        if(currentInput!=b){currentInput=b;if(needAnchor){clock.anchor(transport.accepted()+gate.heldTailFrames(),pts,format.rate);needAnchor=false;}}
        for(int round=0;round<8;round++){
            pump();if(gate.hasOutput())break;if(!b.hasRemaining())break;
            int n=gate.accept(b);if(n>0)seenInput=true;if(n==0)break;
        }
        pump();boolean done=!b.hasRemaining();if(done)currentInput=null;return done;
    }
    void end(){checkFault();if(gate==null){eos=true;return;}gate.finish();eos=true;pump();if(!gate.hasOutput()&&transport!=null)transport.drain();}
    boolean pending(){checkFault();if(eos||next!=null)pump();if(eos&&gate!=null&&!gate.hasOutput()&&transport!=null)transport.drain();return (gate!=null&&(gate.hasOutput()||(!eos&&gate.heldTailFrames()>0)))||(transport!=null&&transport.pending());}
    boolean ended(){return eos&&!pending();}
    long position(){checkFault();return transport==null?Long.MIN_VALUE:clock.position(transport.completed(),transport.accepted());}
    void discontinuity(){needAnchor=true;currentInput=null;}
    void play(){checkFault();playing=true;if(transport!=null)transport.play();}
    void pause(){playing=false;if(transport!=null)transport.pause();}
    void volume(float v){volume=VolumePolicy.normalize(v);if(transport!=null)transport.setVolume(volume);}
    void flush(){
        boolean applyDelay=next!=null||!seenInput;
        if(next!=null){if(transport!=null&&!format.sameTransport(next)){transport.close();transport=null;}format=next;next=null;seenInput=false;}
        if(transport!=null)transport.flush();
        if(format!=null)gate=new PcmGate(format,applyDelay);
        // A flush is not a new encoding configuration. Preserve whether encoder
        // delay has already been consumed, even across repeated seek/flush calls.
        clock.reset();currentInput=null;needAnchor=true;eos=false;
    }
    void reset(){
        if(transport!=null)transport.close();transport=null;format=null;next=null;gate=null;
        playing=false;eos=false;needAnchor=true;seenInput=false;fault=null;clock.reset();currentInput=null;
    }
}
