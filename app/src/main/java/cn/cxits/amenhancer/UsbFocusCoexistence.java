package cn.cxits.amenhancer;

/**
 * Policy for user-selected physical USB output coexisting with other ordinary
 * media. It never requests focus, plays audio, or changes system audio policy.
 */
final class UsbFocusCoexistence {
    // AOSP PlaybackActivityMonitor's system fade-out shape; duck, mute-await-
    // connection, and other system shapers are intentionally NOT bypassed.
    static final int SYSTEM_FOCUS_FADE_ID = 2;
    private UsbFocusCoexistence() {}

    static boolean eligible(boolean usb, boolean physicalOwner, boolean userPlaying,
            boolean fault, int audioMode) {
        return usb && physicalOwner && userPlaying && !fault && audioMode == 0;
    }

    static boolean keepOnFocusLoss(boolean eligible, int change) {
        // AudioManager.AUDIOFOCUS_LOSS and LOSS_TRANSIENT only. Ducking,
        // explicit transport controls, and calls retain their normal behavior.
        return eligible && (change == -1 || change == -2);
    }

    static boolean skipFocusFade(boolean eligible, int shapeId) {
        return eligible && shapeId == SYSTEM_FOCUS_FADE_ID;
    }
}
