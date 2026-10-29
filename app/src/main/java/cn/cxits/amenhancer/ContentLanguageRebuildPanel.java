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
        note(activity, body, "使用已保存的音乐内容语言。分批扫描所选库存，取得官方名称和歌词后保存独立离线缓存。保留原音频、播放身份、资料库记录及手工歌词。", 14);
        Spinner scope = new Spinner(activity);
        ArrayAdapter<String> choices = new ArrayAdapter<>(activity, android.R.layout.simple_spinner_item,
            new String[]{"全部资料库（本机 + 下载 + 云端）", "全部本机已下载歌曲", "云端资料库", "可识别的旧曲库缓存", "指定歌曲 / 专辑 / 艺人 / 歌单"});
        choices.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item); scope.setAdapter(choices); body.addView(scope);
        String[] types={"songs","albums","artists","playlists","library-songs","library-albums","library-artists","library-playlists"};
        Spinner resourceType=new Spinner(activity);
        ArrayAdapter<String> typeChoices=new ArrayAdapter<>(activity,android.R.layout.simple_spinner_item,
            new String[]{"曲库歌曲 ID","曲库专辑 ID","曲库艺人 ID","曲库歌单 ID","资料库歌曲 ID","资料库专辑 ID","资料库艺人 ID","资料库歌单 ID"});
        typeChoices.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);resourceType.setAdapter(typeChoices);body.addView(resourceType);
        EditText selectedResource=new EditText(activity);selectedResource.setSingleLine(true);
        selectedResource.setHint("指定范围时填写 ID，或粘贴官方资源链接");body.addView(selectedResource);
        note(activity,body,"指定专辑或歌单会继续枚举其全部 tracks。链接中的地区只用于识别资源，不改变账号或播放地区。",12);
        CheckBox wifi = new CheckBox(activity); wifi.setText("仅 Wi-Fi / 有线网络"); wifi.setChecked(true); body.addView(wifi);
        CheckBox force = new CheckBox(activity); force.setText("强制刷新此语言的结果（保留旧版本直到新结果可用）"); body.addView(force);
        TextView status = note(activity, body, "", 13); status.setTextIsSelectable(true);
        button(activity, body, "开始重建 / 扫描新增内容", () -> {
            try {
                String chosen=scope.getSelectedItemPosition()==4?ContentLanguageSelection.scope(types[resourceType.getSelectedItemPosition()],selectedResource.getText().toString())
                    :new String[]{"library","downloads","cloud","cache"}[scope.getSelectedItemPosition()];
                dispatch(activity,"start",chosen,force.isChecked(),wifi.isChecked());
            }catch(IllegalArgumentException invalid){new AlertDialog.Builder(activity).setTitle("范围无效").setMessage(invalid.getMessage()).setPositiveButton("知道了",null).show();}
        });
        button(activity, body, "暂停", () -> dispatch(activity, "pause", "", false, wifi.isChecked()));
        button(activity, body, "继续已保存任务", () -> dispatch(activity, "resume", "", false, wifi.isChecked()));
        button(activity, body, "重试失败或缺失项", () -> dispatch(activity, "retry", "", false, wifi.isChecked()));
        button(activity, body, "取消任务（保留已取得缓存）", () -> dispatch(activity, "cancel", "", false, wifi.isChecked()));
        button(activity,body,"清除本模块当前语言缓存",()->new AlertDialog.Builder(activity)
            .setTitle("清除所选语言缓存？")
            .setMessage("停止当前重建，并清除本账号、当前名称语言及歌词素材选择的模块缓存。音频下载、Apple 原始标签和原文歌词保持不变；再次取得目标语言可能需要联网。")
            .setNegativeButton("保留",null).setPositiveButton("清除",(d,w)->dispatch(activity,"clear","",false,wifi.isChecked())).show());
        note(activity, body, "歌曲、歌手、专辑和歌单名称使用已保存的内容语言。官方响应可能仍含原文或默认语；“已保存官方响应”不代表逐字段目标语已确认。歌词单独校验实际官方素材与脚本可用性。", 12);
        note(activity, body, "原始名称尚未完成官方语种对照时会保留原文并可重试；不能把对照超时认定为用户改名。无法证明与当前资源一致的关联、导入内容和手工标签保留原文。旧缓存范围包括已识别的 MediaApi Room 表；其他缓存不计入完成。本地搜索、排序和分组仍采用 Apple 原索引。", 12);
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
            case "PAUSING": label = "正在保存暂停检查点"; break;
            case "CANCELLING": label = "已停止新工作，正在保存取消状态"; break;
            case "PAUSED": label = "已暂停，可从检查点继续"; break;
            case "CANCELLED": label = "已取消"; break;
            case "CLEARING_CACHE": label = "正在清除本模块所选语言缓存"; break;
            case "CACHE_CLEARED": label = "所选语言缓存已清除，当前保留原始显示"; break;
            case "CACHE_CLEAR_PARTIAL": label = "所选语言缓存清理未完成，请查看诊断；不能视为全部已清除"; break;
            case "WAITING_NETWORK": label = "等待允许的网络，原文保留"; break;
            case "AUTH_REQUIRED": label = "宿主授权不可用，请在 Apple Music 中处理"; break;
            case "INVENTORY_CHANGED": label = "扫描期间资料库清单变化，请重新开始完整扫描；已取得缓存保留"; break;
            case "INVENTORY_LIMIT": label = "库存扫描达到安全上限，尚未完成，原显示保留"; break;
            case "SPACE_EXHAUSTED": label = "语言缓存空间不足，已保存结果保留"; break;
            case "FINISHED": label = "所选库存已处理，页面效果仍需核验"; break;
            case "FINISHED_WITH_GAPS": label = "处理结束，部分为原文或语言待核实"; break;
            case "ACCOUNT_CHANGED": label = "账号变化，旧任务已失去写入资格"; break;
            case "SECONDARY_PROCESS": label = "请从 Apple Music 主界面打开此设置"; break;
            case "RESET_PERSIST_FAILED": label = "无法保存资料库变化标记，已停用语言投影"; break;
            case "UNSUPPORTED_HOST": label = "此阶段仅适配 Apple Music 6.5.2 / 6.5.3"; break;
            case "FAILED": label = "任务中断，可查看脱敏诊断后重试"; break;
            default: label = "等待已适配的宿主资料库/请求接口";
        }
        Bundle source = s.getBundle("source"), requests = s.getBundle("requests"), lyrics=s.getBundle("lyrics");
        String diagnostics = "\n数据源：" + (source != null && source.getBoolean("apiCaptured") ? "已捕获宿主接口" : "等待宿主接口")
            + " · 扫描批次 " + (source == null ? 0 : source.getLong("pages"))
            + " · 名称请求命中 " + (requests == null ? 0 : requests.getLong("observed"))
            + " · 精确只读请求命中 " + (requests == null ? 0 : requests.getLong("rawObserved"));
        diagnostics += "\n在线可见资源：排队 " + s.getInt("visibleQueued") + " · 获取 " + s.getLong("visibleFetches")
            + " · 已缓存 " + s.getLong("visibleActivations") + " · 失败 " + s.getLong("visibleFailures")
            + " · " + s.getString("visibleState","IDLE");
        String error = s.getString("error", "");
        if (!error.isEmpty()) diagnostics += "\n诊断：" + error;
        String storageWarning=s.getString("storageWarning", "");
        if(!storageWarning.isEmpty())diagnostics+="\n旧任务记录回收未完成："+storageWarning;
        Bundle clearing=lyrics==null?null:lyrics.getBundle("lastClear");
        if(clearing!=null)diagnostics+="\n本次歌词清理 "+clearing.getLong("removedFiles")+" 个文件 · 所选范围剩余 "
            +(clearing.getLong("remainingBytes")<0?"未知 / 未完全清理":clearing.getLong("remainingFiles")+" 个文件，"+clearing.getLong("remainingBytes")+" 字节");
        String progress = s.getBoolean("scanComplete") ? "所选库存扫描结束" : "扫描尚未闭合";
        return "目标：" + (tag.isEmpty() ? "跟随官方" : ContentLanguagePolicy.label(tag)) + "\n状态：" + label
            + "\n" + progress + " · 已发现 " + s.getInt("discovered") + " · 已处理 " + s.getInt("processed")
            + "\n目标语有证据 " + s.getInt("verified") + " · 官方响应语言待核实 " + s.getInt("responses")
            + " · 缺失/保留原文 " + s.getInt("gaps") + "\n当前载入 " + s.getInt("loadedRecords")
            + " 条 · 显示读取替换 " + s.getLong("projectionHits")
            + "\n名称缓存 " + (s.getLong("bytes") / 1024) + " / " + (s.getLong("quota") / 1024) + " KiB"
            + "\n歌词已处理 " + s.getInt("lyricProcessed") + " · 所选素材可用 " + s.getInt("lyricAvailable") + " · 缺失/保留 " + s.getInt("lyricGaps")
            + "\n逐项失败：名称 " + s.getInt("failed") + " · 歌词 " + s.getInt("lyricFailed") + "（其他资源继续；可重试失败项）"
            + "\n歌词缓存 " + (lyrics==null?0:lyrics.getLong("bytes")/1024) + " / " + (lyrics==null?0:lyrics.getLong("quota")/1024) + " KiB"
            + " · 离线读取 " + (lyrics==null?0:lyrics.getLong("cacheReads"))
            + diagnostics + "\n此面板显示实际计数；完整页面与冷启动断网效果仍需设备验收。";
    }
}
