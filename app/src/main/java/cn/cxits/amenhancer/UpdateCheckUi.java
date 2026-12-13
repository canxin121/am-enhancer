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
                showSimpleResult(activity, "检查更新失败", UiStyle.clean(failure.getMessage(), 250), callback);
                return;
            }
            boolean patchedHost = EnhancerUpdateChannel.TARGET_PATCHED_HOST.equals(reply.getString("target"));
            String status = reply.getString("status", "held");
            if (patchedHost) {
                finishPatchedHost(activity, reply, status, callback);
                return;
            }
            String installedVersion = UiStyle.clean(reply.getString("installedVersion", Compatibility.VERSION), 32);
            String installedBuild = reply.getString("installedBuildId", BuildStamp.ID);
            String installedBuildShort = installedBuild.substring(0, Math.min(8, installedBuild.length()));
            if ("new".equals(status) && reply.getBoolean("newer", false)) {
                String build = reply.getString("buildId", "");
                String notes = UiStyle.clean(reply.getString("notes", ""), 400);
                String message = "AM Enhancer " + UiStyle.clean(reply.getString("version", ""), 32)
                        + "\n构建 " + build.substring(0, Math.min(8, build.length()))
                        + (notes.isEmpty() ? "" : "\n\n" + notes);
                showSingleAction(activity, "发现新构建", message, "下载 GitHub APK",
                        EnhancerUpdateChannel.TARGET_MODULE, build, false, "", callback);
            } else if ("held".equals(status)) {
                showSimpleResult(activity, "公开更新暂不可用", "当前版本 " + installedVersion + "\n公开签名清单暂未提供可用构建。", callback);
            } else {
                showSimpleResult(activity, "没有可用更新", "当前版本 " + installedVersion + "\n构建 " + installedBuildShort, callback);
            }
        }

        private void finishPatchedHost(Activity activity, Bundle reply, String status, Consumer<Dialog> callback) {
            String instHostVer = UiStyle.clean(reply.getString("installedHostVersion", ""), 32);
            String instHostModVer = UiStyle.clean(reply.getString("installedHostModuleVersion", Compatibility.VERSION), 32);
            String instHostBuild = shortId(reply.getString("installedHostBuildId", BuildStamp.ID));
            String instModVer = UiStyle.clean(reply.getString("installedModuleVersion", Compatibility.VERSION), 32);
            String instModBuild = shortId(reply.getString("installedModuleBuildId", BuildStamp.ID));
            if ("held".equals(status)) {
                showSimpleResult(activity, "公开更新暂不可用",
                        "当前 Apple Music " + instHostVer + " 便携版（" + instHostBuild + "）\nAM Enhancer 模块 " + instModVer + "（" + instModBuild + "）\n公开签名清单暂未提供可用构建。",
                        callback);
                return;
            }
            boolean hostNewer = reply.getBoolean("hostNewer", false);
            boolean moduleNewer = reply.getBoolean("moduleNewer", false);
            boolean mismatch = reply.getBoolean("pairMismatch", false);
            String hostBuild = reply.getString("hostBuildId", "");
            String modBuild = reply.getString("moduleBuildId", "");
            if (hostNewer && moduleNewer) {
                String hostVer = UiStyle.clean(reply.getString("hostVersion", ""), 32);
                String hostModVer = UiStyle.clean(reply.getString("hostModuleVersion", ""), 32);
                String modVer = UiStyle.clean(reply.getString("moduleVersion", ""), 32);
                String notes = UiStyle.clean(reply.getString("hostNotes", ""), 360);
                String message = "以下两个安装包均有新版本（需同步更新到相同版本）：\n"
                        + "• Apple Music " + hostVer + " 便携版 · AM Enhancer " + hostModVer + "（" + shortId(hostBuild) + "）\n"
                        + "• AM Enhancer 模块 · " + modVer + "（" + shortId(modBuild) + "）"
                        + (notes.isEmpty() ? "" : "\n\n" + notes)
                        + "\n\n建议先更新便携版，安装完成后会提示继续更新模块。";
                AlertDialog.Builder dialog = new AlertDialog.Builder(activity)
                        .setTitle("发现新版本（需更新两个包）")
                        .setMessage(message)
                        .setNegativeButton("关闭", null)
                        .setNeutralButton("更新模块 APK", (ignored, which) ->
                                prepareDownload(activity, EnhancerUpdateChannel.TARGET_MODULE, modBuild, false, "", callback))
                        .setPositiveButton("更新便携版 APK", (ignored, which) ->
                                prepareDownload(activity, EnhancerUpdateChannel.TARGET_PATCHED_HOST, hostBuild, true, modBuild, callback));
                callback.accept(dialog.show());
            } else if (hostNewer) {
                String hostVer = UiStyle.clean(reply.getString("hostVersion", ""), 32);
                String hostModVer = UiStyle.clean(reply.getString("hostModuleVersion", ""), 32);
                String notes = UiStyle.clean(reply.getString("hostNotes", ""), 360);
                String title = mismatch ? "便携版版本不一致，需更新" : "发现新版便携包";
                String message = "Apple Music " + hostVer + " · AM Enhancer " + hostModVer
                        + "\n目标构建 " + shortId(hostBuild) + "（当前便携版 " + instHostBuild + " / 外部模块 " + instModBuild + "）"
                        + (notes.isEmpty() ? "" : "\n\n" + notes);
                showSingleAction(activity, title, message, "下载便携版 APK",
                        EnhancerUpdateChannel.TARGET_PATCHED_HOST, hostBuild, false, "", callback);
            } else if (moduleNewer) {
                String modVer = UiStyle.clean(reply.getString("moduleVersion", ""), 32);
                String notes = UiStyle.clean(reply.getString("moduleNotes", ""), 360);
                String title = mismatch ? "模块版本不一致，需更新" : "发现新版模块";
                String message = "AM Enhancer 模块 " + modVer
                        + "\n目标构建 " + shortId(modBuild) + "（当前外部模块 " + instModBuild + " / 便携版 " + instHostBuild + "）"
                        + (notes.isEmpty() ? "" : "\n\n" + notes);
                showSingleAction(activity, title, message, "下载模块 APK",
                        EnhancerUpdateChannel.TARGET_MODULE, modBuild, false, "", callback);
            } else if (mismatch || "mismatch".equals(status)) {
                showSimpleResult(activity, "检测到版本不一致",
                        "Apple Music 便携版内嵌构建（" + instHostBuild + "）与外部 AM Enhancer 模块（" + instModBuild + "）版本不一致，增强功能已暂停。\n\n请前往 GitHub Releases 下载同一版本的两个 APK 重新安装。",
                        callback);
            } else {
                showSimpleResult(activity, "没有可用更新",
                        "Apple Music " + instHostVer + " 便携版与 AM Enhancer " + instModVer + " 均为最新且版本一致。\n构建 " + instHostBuild,
                        callback);
            }
        }
    }

    private static String shortId(String id) {
        if (id == null || id.isEmpty()) return "未知";
        return id.substring(0, Math.min(8, id.length()));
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

    private static void showSimpleResult(Activity activity, String title, String message, Consumer<Dialog> shown) {
        AlertDialog.Builder dialog = new AlertDialog.Builder(activity).setTitle(title).setMessage(message)
                .setNegativeButton("关闭", null)
                .setPositiveButton("查看 GitHub 发布", (ignored, which) -> openReleases(activity));
        shown.accept(dialog.show());
    }

    private static void showSingleAction(Activity activity, String title, String message, String actionLabel,
                                         String target, String build, boolean alsoUpdateModule,
                                         String moduleBuildId, Consumer<Dialog> shown) {
        AlertDialog.Builder dialog = new AlertDialog.Builder(activity).setTitle(title).setMessage(message)
                .setNegativeButton("关闭", null)
                .setNeutralButton("查看 GitHub 发布", (ignored, which) -> openReleases(activity))
                .setPositiveButton(actionLabel, (ignored, which) ->
                        prepareDownload(activity, target, build, alsoUpdateModule, moduleBuildId, shown));
        shown.accept(dialog.show());
    }

    private static void prepareDownload(Activity activity, String target, String build,
                                        boolean alsoUpdateModule, String moduleBuildId, Consumer<Dialog> shown) {
        if (!UiStyle.alive(activity)) return;
        boolean patchedTarget = EnhancerUpdateChannel.TARGET_PATCHED_HOST.equals(target);
        AlertDialog progress = showProgress(activity, "正在准备下载",
                patchedTarget ? "正在打开 Apple Music 便携版下载…" : "正在打开 AM Enhancer 模块下载…");
        shown.accept(progress);
        Bundle input = new Bundle();
        input.putString("mode", "remote");
        input.putString("target", target);
        input.putString("buildId", build);
        input.putBoolean("alsoUpdateModule", alsoUpdateModule);
        input.putString("moduleBuildId", moduleBuildId == null ? "" : moduleBuildId);
        UiCalls.run(activity, "openUpdater", input, reply -> {
            if (!progress.isShowing()) return;
            progress.dismiss();
            try {
                PendingIntent intent = reply.getParcelable("action");
                if (intent == null) throw new IllegalStateException("未收到下载请求。");
                HostUiLaunch.send(activity, intent);
            } catch (Exception failure) {
                showSimpleResult(activity, "无法开始下载", UiStyle.clean(failure.getMessage(), 200), shown);
            }
        }, failure -> {
            if (!progress.isShowing()) return;
            progress.dismiss();
            showSimpleResult(activity, "无法开始下载", UiStyle.clean(failure.getMessage(), 200), shown);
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
