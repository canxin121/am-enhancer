package cn.cxits.amenhancer;
/** Only genuine completed-frame progress resets the deadline while accepted frames are outstanding. */
final class ProgressGuard {
    private long lastFrames=-1,lastAdvanceMs=-1;
    synchronized void reset(){lastFrames=-1;lastAdvanceMs=-1;}
    synchronized boolean stalled(long nowMs,boolean playing,long accepted,long completed,long timeoutMs){
        if(!playing||accepted<=completed||completed!=lastFrames||lastAdvanceMs<0||nowMs<lastAdvanceMs){lastFrames=completed;lastAdvanceMs=nowMs;return false;}
        return nowMs-lastAdvanceMs>=timeoutMs;
    }
}
