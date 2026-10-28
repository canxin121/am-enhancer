package cn.cxits.amenhancer;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Apple-only, version-independent discovery. No DEX scans, global hooks or unverified sink adapters. */
final class HostAudioCompatibility {
    // Names seen across renderer generations are only candidates, never proof of compatibility.
    private static final String PREFIX="com.apple.android.music.playback.renderer.";
    private static final String[] RENDERERS={"SVAudioRendererV2","SVAudioRenderer","SVAudioRendererV3","SVAudioRendererV4","SVAudioRendererV5","AudioRenderer"};
    static final class Candidate {
        final Class<?> renderer,iface;
        final Field sink;
        Candidate(Class<?> r,Class<?> i,Field s){renderer=r;iface=i;sink=s;}
    }
    static final class Result {
        final List<Candidate> candidates;
        final String reason;
        Result(List<Candidate> c,String reason){candidates=Collections.unmodifiableList(c);this.reason=reason;}
    }
    static Result discover(ClassLoader loader){
        List<Candidate> accepted=new ArrayList<>();StringBuilder reasons=new StringBuilder();
        final Class<?> iface;
        try{
            iface=Class.forName(AppleSinkAdapter.SINK,false,loader);
            AppleSinkAdapter.validate(iface);
        }catch(Throwable e){
            if(e instanceof VirtualMachineError||e instanceof ThreadDeath)throw (Error)e;
            return new Result(accepted,"AudioSink ABI unavailable: "+e.getClass().getSimpleName());
        }
        for(String simple:RENDERERS){
            try{
                Class<?> renderer=Class.forName(PREFIX+simple,false,loader);
                if(Modifier.isAbstract(renderer.getModifiers()))continue;
                Field sink=RendererCompatibility.sinkField(renderer,iface);
                RendererCompatibility.validateGuardFields(renderer);
                accepted.add(new Candidate(renderer,iface,sink));
            }catch(ClassNotFoundException ignored){
                // A candidate absent from this installed version is normal, not a failure.
            }catch(Throwable e){
                if(e instanceof VirtualMachineError||e instanceof ThreadDeath)throw (Error)e;
                if(reasons.length()>0)reasons.append("; ");
                reasons.append(simple).append(':').append(e.getClass().getSimpleName());
            }
        }
        return new Result(accepted,accepted.isEmpty()?"No verified renderer contract"+(reasons.length()==0?"":" ("+reasons+")"):"baseline AudioSink ABI and source guards matched");
    }
    static void requireOriginalSink(Object old,ClassLoader loader)throws ReflectiveOperationException{
        if(old==null)throw new IllegalStateException("Renderer AudioSink not initialized");
        Class<?> expected=Class.forName("com.google.android.exoplayer2.audio.DefaultAudioSink",false,loader);
        if(!expected.isInstance(old))throw new IllegalStateException("Unexpected AudioSink implementation: "+old.getClass().getName());
    }
    private HostAudioCompatibility(){}
}
