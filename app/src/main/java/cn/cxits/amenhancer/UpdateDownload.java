package cn.cxits.amenhancer;

import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.util.function.Consumer;

/** Transfers one signed GitHub APK at a time and keeps its progress across Activity recreation. */
final class UpdateDownload {
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static UpdateDownload running;

    static final class State {
        final String message;
        final boolean working;
        final long received, total;
        final File file;
        final UpdatePackageVerification.Apk apk;

        State(String message, boolean working, long received, long total, File file,
              UpdatePackageVerification.Apk apk) {
            this.message = message;
            this.working = working;
            this.received = received;
            this.total = total;
            this.file = file;
            this.apk = apk;
        }
    }

    private final Context context;
    private final String buildId;
    private State state = new State("正在确认 GitHub 签名清单…", true, 0, 0, null, null);
    private Consumer<State> observer;
    private boolean discardWhenDone;

    static UpdateDownload start(Context context, String buildId) {
        if (running != null) {
            if (running.buildId.equals(buildId)) return running;
            throw new IllegalStateException("已有另一构建正在下载，请等待下载完成。");
        }
        UpdateDownload task = new UpdateDownload(context.getApplicationContext(), buildId);
        running = task;
        new Thread(task::transfer, "AME-download-verified-apk").start();
        return task;
    }

    private UpdateDownload(Context context, String buildId) {
        this.context = context;
        this.buildId = buildId;
    }

    void attach(Consumer<State> listener) {
        observer = listener;
        discardWhenDone = false;
        listener.accept(state);
    }

    void detach(Consumer<State> listener, boolean keepCandidate) {
        if (observer != listener) return;
        observer = null;
        discardWhenDone = !keepCandidate;
        if (discardWhenDone && state.file != null) state.file.delete();
    }

    private void publish(State next) {
        main.post(() -> {
            state = next;
            if (!next.working && running == this) running = null;
            if (observer != null) observer.accept(next);
            else if (discardWhenDone && next.file != null) next.file.delete();
        });
    }

    private void status(String message) {
        publish(new State(message, true, 0, 0, null, null));
    }

    private void transfer() {
        File file = null;
        try {
            Bundle channel = EnhancerUpdateChannel.check(context, false);
            if (!"new".equals(channel.getString("status"))) {
                throw new IllegalStateException("公开签名清单没有可下载的新构建。");
            }
            if (!buildId.isEmpty() && !buildId.equals(channel.getString("buildId"))) {
                throw new IllegalStateException("可用构建已变化，请重新检查更新。");
            }
            boolean patchedHost = EnhancerUpdateChannel.TARGET_PATCHED_HOST.equals(channel.getString("target"));
            file = File.createTempFile(patchedHost ? "ame-patched-host-update-" : "ame-github-update-",
                    ".apk", context.getCacheDir());
            status(patchedHost ? "正在连接 GitHub 下载 Apple Music 便携版…" : "正在连接 GitHub 下载…");
            String label = patchedHost ? "正在从 GitHub 下载 Apple Music 便携版" : "正在从 GitHub 下载";
            EnhancerUpdateChannel.downloadTo(channel.getString("apkUrl"), channel.getLong("sizeBytes"),
                    channel.getString("sha256"), file,
                    (received, total) -> publish(new State(label, true, received, total, null, null)));
            status("正在校验 APK 的包名、签名和构建…");
            UpdatePackageVerification.Apk apk = UpdatePackageVerification.inspectForTarget(context, file, patchedHost);
            if (!apk.newer || !channel.getString("buildId").equals(apk.buildId)
                    || channel.getInt("versionCode") != apk.versionCode
                    || (patchedHost && channel.getLong("hostVersionCode") != apk.hostVersionCode)) {
                throw new SecurityException("下载的 APK 与签名清单中的新构建不一致。");
            }
            publish(new State("", false, 0, 0, file, apk));
        } catch (Throwable failure) {
            if (file != null) file.delete();
            publish(new State("下载或校验失败。\n" + UiStyle.clean(failure.getMessage(), 200),
                    false, 0, 0, null, null));
        }
    }
}
