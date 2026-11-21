package cn.cxits.amenhancer;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Off-main provider calls for host settings and panels. */
final class UiCalls {
    private static final ExecutorService panels = worker("AMEnhancer-visual-panel");
    private static final ExecutorService updates = worker("AMEnhancer-update-check");
    static final Handler main = new Handler(Looper.getMainLooper());

    static void run(Activity activity, String operation, Bundle extras,
                    Consumer<Bundle> done, Consumer<Throwable> failed) {
        if (!UiStyle.alive(activity)) return;
        request(panels, activity.getApplicationContext(), operation, extras,
                value -> { if (UiStyle.alive(activity)) done.accept(value); },
                error -> { if (UiStyle.alive(activity) && failed != null) failed.accept(error); });
    }

    static void checkUpdates(Context context, Consumer<Bundle> done, Consumer<Throwable> failed) {
        Bundle input = new Bundle();
        input.putBoolean("force", true);
        request(updates, context, "checkUpdates", input, done, failed);
    }

    private static void request(ExecutorService worker, Context context, String operation, Bundle extras,
                                Consumer<Bundle> done, Consumer<Throwable> failed) {
        worker.execute(() -> {
            try {
                Bundle result = AppleSettings.request(context, operation, extras);
                main.post(() -> done.accept(result));
            } catch (Throwable error) {
                main.post(() -> failed.accept(error));
            }
        });
    }

    private static ExecutorService worker(String name) {
        return Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(task, name);
            thread.setDaemon(true);
            return thread;
        });
    }

    private UiCalls() {}
}
