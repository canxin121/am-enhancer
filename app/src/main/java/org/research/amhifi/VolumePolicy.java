package org.research.amhifi;
/** AudioSink gain is not a pause/focus flag. Never amplify or silently turn attenuation into mute. */
final class VolumePolicy {
    private VolumePolicy(){}
    static float normalize(float value){
        if(!Float.isFinite(value)||value<0f)throw new IllegalArgumentException("Invalid output gain");
        return Math.min(1f,value);
    }
    static String mode(float gain){return gain==1f?"UNITY_PCM":gain==0f?"HOST_SILENCE":"HOST_ATTENUATION";}
}
