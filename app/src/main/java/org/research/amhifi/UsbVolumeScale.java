package org.research.amhifi;
/** USB output level, independent of the Apple normalization/focus gain. */
final class UsbVolumeScale {
    static final int MAX=100,KEY_STEP=2,DEFAULT=35,MAX_RECONNECT=60;
    private UsbVolumeScale(){}
    static int clamp(int value){return Math.max(0,Math.min(MAX,value));}
    static int freshConnection(int saved){return Math.min(MAX_RECONNECT,clamp(saved));}
    static float gain(int level){int n=clamp(level);return n==0?0f:n==MAX?1f:(float)Math.pow(10.0,(-60.0+60.0*(n-1)/99.0)/20.0);}
    static float combine(float hostGain,int level){return VolumePolicy.normalize(hostGain)*gain(level);}
    static double decibels(int level){int n=clamp(level);return n==0?Double.NEGATIVE_INFINITY:-60.0+60.0*(n-1)/99.0;}
    static int adjust(int level,int direction,int lastAudible){
        int current=clamp(level);
        switch(direction){
            case 1:return clamp(current+KEY_STEP);
            case -1:return clamp(current-KEY_STEP);
            case -100:return 0; // AudioManager.ADJUST_MUTE
            case 100:return current==0?freshConnection(Math.max(1,lastAudible)):current;
            case 101:return current==0?freshConnection(Math.max(1,lastAudible)):0;
            case 0:return current;
            default:throw new IllegalArgumentException("Unsupported USB volume adjustment");
        }
    }
}
