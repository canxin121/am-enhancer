package cn.cxits.amenhancer;
/** A single broadcast/list gap is not proof that a progressing physical stream vanished. */
final class UsbPresenceGuard {
 static final int PRESENT=0,WAIT=1,CONFIRMED_ABSENT=2;
 static boolean instanceChanged(int recordedId,int observedId){return recordedId>=0&&observedId>=0&&recordedId!=observedId;}
 private String device="";private long missingSince=-1;private int samples;
 synchronized int observe(String id,boolean present,boolean progressing,long now){if(!id.equals(device)){device=id;missingSince=-1;samples=0;}if(present){missingSince=-1;samples=0;return PRESENT;}if(missingSince<0){missingSince=now;samples=0;}samples++;if(progressing)return WAIT;return samples>=2&&now-missingSince>=1200?CONFIRMED_ABSENT:WAIT;}
}
