package cn.cxits.amenhancer;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.PendingIntent;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.function.Consumer;

/** One check shared by the native settings pages on the host main thread. */
final class UpdateCheckUi {
    private static Check active;

    static void show(Activity activity, Consumer<Dialog> shown) {
        if (!UiStyle.alive(activity)) return;
        if (active != null) {
            active.attach(activity, shown);
            return;
        }
        Check check = new Check();
        check.attach(activity, shown);
        active = check;
        HostRuntime.log("UPDATE_CHECK_STARTED", "checking signed GitHub release feed");
        UiCalls.checkUpdates(activity.getApplicationContext(),
                reply -> check.finish(reply, null), failure -> check.finish(null, failure));
    }

    private static final class Check {
        Activity owner;
        AlertDialog dialog;
        Consumer<Dialog> shown;

        void attach(Activity activity, Consumer<Dialog> callback) {
            if (activity == owner && dialog != null && dialog.isShowing()) return;
            if (dialog != null) dialog.dismiss();
            AlertDialog progress = showProgress(activity, "正在检查更新", "正在读取并验证签名清单…");
            owner = activity;
            dialog = progress;
            shown = callback;
            progress.setOnDismissListener(ignored -> {
                if (dialog == progress) {
                    owner = null;
                    dialog = null;
                    shown = null;
                }
            });
            callback.accept(progress);
        }

        void finish(Bundle reply, Throwable failure) {
            if (active != this) return;
            active = null;
            HostRuntime.log("UPDATE_CHECK_FINISHED", failure == null ? reply.getString("status", "held") : "failed");
            Activity activity = owner;
            Consumer<Dialog> callback = shown;
            if (dialog == null || !dialog.isShowing()) return;
            dialog.dismiss();
            if (!UiStyle.alive(activity)) return;
            if (failure != null) {
                showResult(activity, "检查更新失败", UiStyle.clean(failure.getMessage(), 250), "", false, callback);
                return;
            }
            boolean patchedHost = EnhancerUpdateChannel.TARGET_PATCHED_HOST.equals(reply.getString("target"));
            String installedVersion = UiStyle.clean(reply.getString("installedVersion", Compatibility.VERSION), 32);
            String installedHostVersion = UiStyle.clean(reply.getString("installedHostVersion", ""), 32);
            String installedBuild = reply.getString("installedBuildId", BuildStamp.ID);
            String installedBuildShort = installedBuild.substring(0, Math.min(8, installedBuild.length()));
            String currentLabel = patchedHost && !installedHostVersion.isEmpty()
                    ? "Apple Music " + installedHostVersion + " · AM Enhancer " + installedVersion
                    : installedVersion;
            String status = reply.getString("status", "held");
            if ("new".equals(status) && reply.getBoolean("newer", false)) {
                String build = reply.getString("buildId", "");
                String notes = UiStyle.clean(reply.getString("notes", ""), 400);
                String header = patchedHost
                        ? "Apple Music " + UiStyle.clean(reply.getString("hostVersion", ""), 32)
                                + " · AM Enhancer " + UiStyle.clean(reply.getString("version", ""), 32)
                        : "AM Enhancer " + UiStyle.clean(reply.getString("version", ""), 32);
                String message = header
                        + "\n构建 " + build.substring(0, Math.min(8, build.length()))
                        + (notes.isEmpty() ? "" : "\n\n" + notes);
                showResult(activity, patchedHost ? "发现新版便携包" : "发现新构建", message, build, patchedHost, callback);
            } else if ("held".equals(status)) {
                showResult(activity, "公开更新暂不可用", "当前版本 " + currentLabel + "\n公开签名清单暂未提供可用构建。", "", patchedHost, callback);
            } else {
                showResult(activity, "没有可用更新", "当前版本 " + currentLabel + "\n构建 " + installedBuildShort, "", patchedHost, callback);
            }
        }
    }

    private static AlertDialog showProgress(Activity activity, String title, String message) {
        UiStyle style = new UiStyle(activity);
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(style.dp(24), style.dp(16), style.dp(24), 0);
        ProgressBar spinner = new ProgressBar(activity);
        spinner.setIndeterminate(true);
        row.addView(spinner, new LinearLayout.LayoutParams(style.dp(22), style.dp(22)));
        TextView text = style.text(message, 14, false);
        text.setPadding(style.dp(12), 0, 0, 0);
        row.addView(text, new LinearLayout.LayoutParams(0, -2, 1));
        return new AlertDialog.Builder(activity).setTitle(title).setView(row)
                .setNegativeButton("关闭", null).show();
    }

    private static void showResult(Activity activity, String title, String message,
                                   String build, boolean patchedHost, Consumer<Dialog> shown) {
        AlertDialog.Builder dialog = new AlertDialog.Builder(activity).setTitle(title).setMessage(message)
                .setNegativeButton("关闭", null);
        if (build.isEmpty()) {
            dialog.setPositiveButton("查看 GitHub 发布", (ignored, which) -> openReleases(activity));
        } else {
            dialog.setNeutralButton("查看 GitHub 发布", (ignored, which) -> openReleases(activity));
            dialog.setPositiveButton(patchedHost ? "下载便携版 APK" : "下载 GitHub APK",
                    (ignored, which) -> prepareDownload(activity, build, patchedHost, shown));
        }
        shown.accept(dialog.show());
    }

    private static void prepareDownload(Activity activity, String build, boolean patchedHost, Consumer<Dialog> shown) {
        if (!UiStyle.alive(activity)) return;
        AlertDialog progress = showProgress(activity, "正在准备下载",
                patchedHost ? "正在打开 Apple Music 便携版下载…" : "正在打开 GitHub APK 下载…");
        shown.accept(progress);
        Bundle input = new Bundle();
        input.putString("mode", "remote");
        input.putString("buildId", build);
        UiCalls.run(activity, "openUpdater", input, reply -> {
            if (!progress.isShowing()) return;
            progress.dismiss();
            try {
                PendingIntent intent = reply.getParcelable("action");
                if (intent == null) throw new IllegalStateException("未收到下载请求。");
                HostUiLaunch.send(activity, intent);
            } catch (Exception failure) {
                showResult(activity, "无法开始下载", UiStyle.clean(failure.getMessage(), 200), "", patchedHost, shown);
            }
        }, failure -> {
            if (!progress.isShowing()) return;
            progress.dismiss();
            showResult(activity, "无法开始下载", UiStyle.clean(failure.getMessage(), 200), "", patchedHost, shown);
        });
    }

    private static void openReleases(Activity activity) {
        if (!UiStyle.alive(activity)) return;
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(EnhancerUpdateChannel.RELEASES_PAGE));
            intent.addCategory(Intent.CATEGORY_BROWSABLE);
            activity.startActivity(intent);
        } catch (RuntimeException failure) {
            new AlertDialog.Builder(activity).setTitle("无法打开 GitHub")
                    .setMessage(UiStyle.clean(failure.getMessage(), 200)).setPositiveButton("关闭", null).show();
        }
    }

    private UpdateCheckUi() {}
}
