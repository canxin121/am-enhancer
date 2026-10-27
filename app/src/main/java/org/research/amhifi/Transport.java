package org.research.amhifi;
import java.nio.ByteBuffer;
interface Transport extends AutoCloseable {
    int write(ByteBuffer b);
    void play();void pause();void flush();void drain();void setVolume(float volume);
    boolean pending();long completed();long accepted();String failure();void close();
}

/** Retain an already-open device only when the next source fits its verified output format. */
interface ReconfigurableTransport extends Transport {boolean reconfigure(PcmFormat next,float gain);}
