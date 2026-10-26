package org.research.amhifi;
import java.nio.ByteBuffer;
interface Transport extends AutoCloseable {
    int write(ByteBuffer b);
    void play();void pause();void flush();void drain();void setMuted(boolean muted);
    boolean pending();long completed();long accepted();String failure();void close();
}
