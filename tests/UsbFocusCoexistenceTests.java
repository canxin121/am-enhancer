package cn.cxits.amenhancer;

public final class UsbFocusCoexistenceTests {
    private static int checks;
    private static void check(boolean value,String name) {
        checks++;
        if(!value)throw new AssertionError(name);
    }
    public static void main(String[] args) {
        check(UsbFocusCoexistence.eligible(true,true,true,false,0),"active owned USB and user play");
        for(int bit=0;bit<16;bit++) {
            boolean usb=(bit&1)!=0,owner=(bit&2)!=0,playing=(bit&4)!=0,fault=(bit&8)!=0;
            boolean allowed=usb&&owner&&playing&&!fault;
            check(UsbFocusCoexistence.eligible(usb,owner,playing,fault,0)==allowed,"every route/owner/intent/fault combination");
        }
        for(int mode:new int[]{1,2,3,4})check(!UsbFocusCoexistence.eligible(true,true,true,false,mode),"non-normal audio mode never overrides focus");
        for(int change:new int[]{-3,0,1,2,3,4})check(!UsbFocusCoexistence.keepOnFocusLoss(true,change),"duck/gain/other events unchanged");
        for(int change:new int[]{-1,-2}) {
            check(UsbFocusCoexistence.keepOnFocusLoss(true,change),"ordinary media loss retained during exclusive USB");
            check(!UsbFocusCoexistence.keepOnFocusLoss(false,change),"focus loss respected without authorized USB");
        }
        for(int id=0;id<10;id++) {
            check(UsbFocusCoexistence.skipFocusFade(true,id)==(id==2),"only system focus fade bypassed");
            check(!UsbFocusCoexistence.skipFocusFade(false,id),"inactive USB leaves all shapers intact");
        }
        SystemGainEnvelope envelope=new SystemGainEnvelope();
        envelope.volume(.6f);
        envelope.apply(1,1,new float[]{0,1},new float[]{1,.5f},100,2,0,-1,1f,0);
        envelope.apply(2,1,new float[]{0,1},new float[]{1,0},100,2,0,-1,1f,0);
        check(envelope.gain(0)==0,"stale focus fade can mute otherwise valid PCM");
        check(envelope.forget(2),"explicit USB resume clears only prior focus fade");
        check(Math.abs(envelope.gain(0)-.3f)<.00001f,"explicit attenuation and duck survive fade recovery");
        check(!envelope.forget(2),"repeated resume is idempotent");
        check(!envelope.contains(2) && envelope.contains(1),"shape ownership is isolated");
        envelope.volume(0f);
        check(envelope.gain(0)==0,"phone/system direct mute is never bypassed");
        System.out.println("UsbFocusCoexistenceTests PASS "+checks);
    }
}
