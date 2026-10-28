package cn.cxits.amenhancer;

import java.lang.reflect.Field;

/** No Android, Apple binaries, or hardware: probe refusal/acceptance regression cases. */
public final class RendererCompatibilityTests {
    private interface Sink { void play(); }
    private static final class Format { public String sampleMimeType; }
    public static final class Vocals { public int getMode(){return 0;} }
    private static class Guards {
        boolean isSoundCheckEnabled;
        Format inputFormat;
        Vocals vocalAttenuationStateProvider;
    }
    private static class Named extends Guards { Sink audioSink; }
    private static class Child extends Named {}
    private static class Renamed extends Guards { Sink x; }
    private static class Ambiguous extends Guards { Sink x,y; }
    private static class StaticOnly extends Guards { static Sink x; }
    private static class Misleading extends Guards { Object audioSink; Sink x; }
    private static class BrokenGuards { Sink audioSink; }
    private static class Shadowed extends Guards { int isSoundCheckEnabled; Sink audioSink; }
    private static int passed;
    private static void ok(boolean b,String what){if(!b)throw new AssertionError(what);passed++;}
    private static void rejects(Class<?> type,String expected){
        try{RendererCompatibility.sinkField(type,Sink.class);throw new AssertionError("accepted "+type+" instead of "+expected);}
        catch(ReflectiveOperationException|IllegalStateException correct){passed++;}
    }
    private static void checkGood(Class<?> type,String expected)throws Exception{
        Field f=RendererCompatibility.sinkField(type,Sink.class);
        ok(expected.equals(f.getName()),type.getName()+" verified field");
        RendererCompatibility.validateGuardFields(type);ok(true,type.getName()+" mandatory source guards");
    }
    public static void main(String[] args)throws Exception{
        checkGood(Named.class,"audioSink");
        checkGood(Child.class,"audioSink");
        checkGood(Renamed.class,"x");
        rejects(Ambiguous.class,"ambiguous fields");
        rejects(StaticOnly.class,"only static fields");
        rejects(Misleading.class,"named mismatch cannot be bypassed by a second field");
        try{RendererCompatibility.validateGuardFields(BrokenGuards.class);throw new AssertionError("missing guards accepted");}
        catch(ReflectiveOperationException expected){passed++;}
        try{RendererCompatibility.validateGuardFields(Shadowed.class);throw new AssertionError("wrong boolean guard accepted");}
        catch(IllegalStateException expected){passed++;}
        ok(RendererCompatibility.vocalMode(Vocals.class,Vocals.class.getClassLoader()).getReturnType()==int.class,"checked vocal mode getter");
        ok(RendererCompatibility.namedField(Child.class,"isSoundCheckEnabled").getDeclaringClass()==Guards.class,"inherited guard fields");
        System.out.println("Renderer structure probes: "+passed+" assertions passed");
    }
}
