package cn.cxits.amenhancer;

/** Bounded, cancelable retries while Apple's native preference screen is being built. */
final class NativeSettingsOpenPolicy {
    static final int MAX_RETRIES = 24;
    private boolean active = true;
    private int retries;

    int nextDelayMs() {
        if (!active || retries >= MAX_RETRIES) return -1;
        retries++;
        if (retries <= 4) return 50;
        if (retries <= 14) return 150;
        return 350;
    }

    int retries() { return retries; }
    boolean active() { return active; }
    void cancel() { active = false; }
}
