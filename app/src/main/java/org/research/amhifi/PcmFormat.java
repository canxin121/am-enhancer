package org.research.amhifi;
/** No floating-point conversion, downmix or resampling is implemented by this policy. */
final class PcmFormat {
    final int rate,channels,encoding,bits,frameBytes,trimStart,trimEnd;
    PcmFormat(int legacyEncoding,int channels,int rate,int[] map,int delay,int padding) {
        this.encoding=normalize(legacyEncoding);
        if(this.encoding==0||channels!=2||rate<8000||rate>384000)throw new IllegalArgumentException("Only stereo integer PCM, 8–384 kHz is accepted");
        if(map!=null&&(map.length!=2||map[0]!=0||map[1]!=1))throw new IllegalArgumentException("Channel remapping is not bit-preserving");
        if(delay<0||padding<0||delay>rate*2||padding>rate*2)throw new IllegalArgumentException("Unreasonable encoder trim");
        this.rate=rate;this.channels=channels;this.bits=encoding==2?16:encoding==21?24:32;
        this.frameBytes=channels*(bits/8);trimStart=delay;trimEnd=padding;
    }
    static int normalize(int e){return e==2?2:(e==21||e==0x20000000)?21:(e==22||e==0x30000000)?22:0;}
    boolean sameTransport(PcmFormat f){return rate==f.rate&&channels==f.channels&&encoding==f.encoding;}
    public String toString(){return rate+" Hz / "+bits+" bit / "+channels+" ch";}
}
