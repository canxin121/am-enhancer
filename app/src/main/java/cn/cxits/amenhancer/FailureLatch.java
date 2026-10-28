package cn.cxits.amenhancer;
import java.util.concurrent.atomic.AtomicReference;
/** Process-lifetime first-fault latch; renderer reset/seek must never reset it. */
final class FailureLatch {
    static final class Fault {
        final String stage,summary,detail;
        Fault(String stage,String summary,String detail){this.stage=clip(stage,80);this.summary=clip(summary,500);this.detail=clip(detail,6000);}
    }
    private final AtomicReference<Fault> first=new AtomicReference<>();
    boolean trip(String stage,String summary,String detail){return first.compareAndSet(null,new Fault(stage,summary,detail));}
    boolean blocked(){return first.get()!=null;}
    Fault first(){return first.get();}
    boolean clearAfterExplicitUserConfiguration(){return first.getAndSet(null)!=null;}
    static String clip(String s,int limit){if(s==null)return "";return s.length()>limit?s.substring(0,limit):s;}
}
