package cn.cxits.amenhancer;

public final class NativeSettingsOpenPolicyTests {
    private static int count;

    private static void check(boolean ok, String description) {
        count++;
        if (!ok) throw new AssertionError(description);
    }

    public static void main(String[] args) {
        NativeSettingsOpenPolicy pending = new NativeSettingsOpenPolicy();
        int elapsed = 0;
        for (int attempt = 1; attempt <= NativeSettingsOpenPolicy.MAX_RETRIES; attempt++) {
            int delay = pending.nextDelayMs();
            check(delay > 0, "pending screen gets a bounded retry");
            elapsed += delay;
            check(pending.retries() == attempt, "one scheduled attempt per retry");
        }
        check(elapsed <= 6000, "late screen resolution uses a bounded window");
        check(pending.nextDelayMs() == -1, "not-ready screen stops after bounded retries");
        pending.cancel();
        check(!pending.active() && pending.nextDelayMs() == -1, "pause/stop cancels retries");

        NativeSettingsOpenPolicy resumed = new NativeSettingsOpenPolicy();
        check(resumed.retries() == 0 && resumed.active(), "new resume owns a fresh retry budget");
        check(resumed.nextDelayMs() == 50, "initial next-frame retry");
        resumed.cancel();
        check(resumed.nextDelayMs() == -1, "stale callback cannot schedule after pause");
        System.out.println("NativeSettingsOpenPolicyTests PASS " + count);
    }
}
