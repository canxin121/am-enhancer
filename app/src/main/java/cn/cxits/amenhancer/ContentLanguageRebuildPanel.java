package cn.cxits.amenhancer;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.*;
import android.view.ViewGroup;

/** Native in-host controls for real worker actions, with lifecycle-bound status polling. */
final class ContentLanguageRebuildPanel {
    private ContentLanguageRebuildPanel() {}
    static void show(Activity activity) {
        UiStyle ui = new UiStyle(activity);
        LinearLayout body = new LinearLayout(activity); body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(ui.dp(20), ui.dp(10), ui.dp(20), ui.dp(10));
        ScrollView scroll = new ScrollView(activity); scroll.addView(body);
        note(activity, body, "使用已保存的音乐内容语言。扫描本机资料库和下载索引，取得官方响应后保存独立显示缓存；原音频、播放身份和资料库记录保持原样。", 14);
        Spinner scope = new Spinner(activity);
        ArrayAdapter<String> choices = new ArrayAdapter<>(activity, android.R.layout.simple_spinner_item,
            new String[]{"全部本机资料库歌曲", "全部本机已下载歌曲"});
        choices.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item); scope.setAdapter(choices); body.addView(scope);
        CheckBox wifi = new CheckBox(activity); wifi.setText("仅 Wi-Fi / 有线网络"); wifi.setChecked(true); body.addView(wifi);
        CheckBox force = new CheckBox(activity); force.setText("强制刷新此语言的结果（保留旧版本直到新结果可用）"); body.addView(force);
        TextView status = note(activity, body, "", 13); status.setTextIsSelectable(true);
        button(activity, body, "开始重建 / 扫描新增内容", () -> dispatch(activity, "start",
            scope.getSelectedItemPosition() == 1 ? "downloads" : "library", force.isChecked(), wifi.isChecked()));
        button(activity, body, "暂停", () -> dispatch(activity, "pause", "", false, wifi.isChecked()));
        button(activity, body, "继续已保存任务", () -> dispatch(activity, "resume", "", false, wifi.isChecked()));
        button(activity, body, "重试失败或缺失项", () -> dispatch(activity, "retry", "", false, wifi.isChecked()));
        button(activity, body, "取消任务（保留已取得缓存）", () -> dispatch(activity, "cancel", "", false, wifi.isChecked()));
        note(activity, body, "当前阶段：歌曲名称、内嵌歌手及专辑名称使用同一内容语言。官方响应可能仍含原文或默认语；“已保存官方响应”不代表逐字段目标语已确认。", 12);
        note(activity, body, "尚未接通：跨地区发行版本匹配、独立专辑/艺人资源、旧曲库缓存全索引、指定歌单、歌词离线重建及本地搜索/排序。资料库正在同步或本机尚未同步完整时，扫描结果不代表云端全部资料库。", 12);
        note(activity, body, "切换语言请先返回保存选择。恢复“跟随 Apple Music 官方”可恢复原始显示。页面重绑定和升级前下载歌曲的冷启动离线显示仍需 LSPosed 真机验收。", 12);
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle("重建内容语言缓存")
            .setView(scroll).setPositiveButton("关闭", null).create();
        Handler main = new Handler(Looper.getMainLooper());
        Runnable poll = new Runnable() { public void run() {
            if (!dialog.isShowing() || activity.isFinishing() || activity.isDestroyed()) return;
            status.setText(describe(ContentLanguageRuntime.status()));
            main.postDelayed(this, 1000);
        }};
        dialog.setOnDismissListener(d -> main.removeCallbacks(poll));
        dialog.show(); main.post(poll);
    }
    private static void dispatch(Activity a, String action, String scope, boolean force, boolean wifi) {
        try { ContentLanguageRuntime.command(action, scope, force, wifi); }
        catch (RuntimeException e) { new AlertDialog.Builder(a).setTitle("未启动")
            .setMessage("请先保存音乐内容语言，并等待宿主资料库就绪。").setPositiveButton("知道了", null).show(); }
    }
    private static TextView note(Activity a, LinearLayout body, String text, int size) {
        TextView v = new TextView(a); v.setText(text); v.setTextSize(size); v.setPadding(0, 12, 0, 12); body.addView(v); return v;
    }
    private static void button(Activity a, LinearLayout body, String title, Runnable click) {
        Button b = new Button(a); b.setText(title); b.setOnClickListener(v -> click.run());
        body.addView(b, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }
    private static String describe(Bundle s) {
        String tag = s.getString("language", "");
        String state = s.getString("state", "WAITING_HOST");
        String label;
        switch (state) {
            case "ORIGINAL_DISPLAY": label = "跟随 Apple 原始显示"; break;
            case "READY": label = "等待启动"; break;
            case "LOADING": case "QUEUED": label = "正在准备"; break;
            case "SCANNING": label = "正在分批扫描"; break;
            case "BUILDING": label = "正在取得并保存显示数据"; break;
            case "PAUSED": label = "已暂停，可从检查点继续"; break;
            case "CANCELLED": label = "已取消"; break;
            case "WAITING_NETWORK": label = "等待允许的网络，原文保留"; break;
            case "AUTH_REQUIRED": label = "宿主授权不可用，请在 Apple Music 中处理"; break;
            case "SPACE_EXHAUSTED": label = "语言缓存空间不足，已保存结果保留"; break;
            case "FINISHED": label = "本机扫描范围处理结束，页面仍需核验"; break;
            case "FINISHED_WITH_GAPS": label = "处理结束，部分为原文或语言待核实"; break;
            case "ACCOUNT_CHANGED": label = "账号变化，旧任务已失去写入资格"; break;
            case "SECONDARY_PROCESS": label = "请从 Apple Music 主界面打开此设置"; break;
            case "RESET_PERSIST_FAILED": label = "无法保存资料库变化标记，已停用语言投影"; break;
            case "UNSUPPORTED_HOST": label = "此阶段仅适配 Apple Music 6.5.2 / 6.5.3"; break;
            case "FAILED": label = "任务中断，可查看脱敏诊断后重试"; break;
            default: label = "等待已适配的宿主资料库/请求接口";
        }
        Bundle source = s.getBundle("source"), requests = s.getBundle("requests");
        String diagnostics = "\n数据源：" + (source != null && source.getBoolean("apiCaptured") ? "已捕获宿主接口" : "等待宿主接口")
            + " · 扫描批次 " + (source == null ? 0 : source.getLong("pages"))
            + " · 请求边界命中 " + (requests == null ? 0 : requests.getLong("observed"));
        String error = s.getString("error", "");
        if (!error.isEmpty()) diagnostics += "\n诊断：" + error;
        String progress = s.getBoolean("scanComplete") ? "本机扫描闭合" : "扫描尚未闭合";
        return "目标：" + (tag.isEmpty() ? "跟随官方" : ContentLanguagePolicy.label(tag)) + "\n状态：" + label
            + "\n" + progress + " · 已发现 " + s.getInt("discovered") + " · 已处理 " + s.getInt("processed")
            + "\n目标语有证据 " + s.getInt("verified") + " · 官方响应语言待核实 " + s.getInt("responses")
            + " · 缺失/保留原文 " + s.getInt("gaps") + "\n当前载入 " + s.getInt("loadedRecords")
            + " 条 · 显示读取替换 " + s.getLong("projectionHits")
            + "\n语言缓存 " + (s.getLong("bytes") / 1024) + " / " + (s.getLong("quota") / 1024) + " KiB"
            + diagnostics + "\n歌词重建：未实现；真机离线验收：未执行";
    }
}
