package org.research.amhifi;

import android.app.Activity;
import android.app.Dialog;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Compact source/output information, shared by the playback badge and native settings. */
final class AudioInfoPanel {
    private final Activity activity;
    private final UiStyle style;
    private final TextView mode, source, output, notice;
    private LinearLayout sourceRow, outputRow;
    private View separator, indicator;
    private Dialog dialog;
    private boolean disposed, loading;
    private final Runnable refresh = this::load;

    private AudioInfoPanel(Activity activity) {
        this.activity = activity;
        style = new UiStyle(activity);
        mode = style.text("正在读取…", 13, false);
        source = style.text("", 17, true);
        output = style.text("", 17, true);
        notice = style.text("", 13, false);
    }

    static Dialog show(Activity activity, Bundle initial) {
        return new AudioInfoPanel(activity).open(initial);
    }

    private Dialog open(Bundle initial) {
        LinearLayout body = style.column();
        body.setTag("amhifi.audio.content");
        LinearLayout status = new LinearLayout(activity);
        status.setGravity(Gravity.CENTER_VERTICAL);
        status.setTag("amhifi.audio.status");
        indicator = new View(activity);
        indicator.setBackground(style.shape(style.secondary, 3));
        LinearLayout.LayoutParams dot = new LinearLayout.LayoutParams(style.dp(5), style.dp(5));
        dot.rightMargin = style.dp(7);
        status.addView(indicator, dot);
        mode.setTextColor(style.secondary);
        mode.setMaxLines(2);
        mode.setEllipsize(android.text.TextUtils.TruncateAt.END);
        status.addView(mode, new LinearLayout.LayoutParams(0, -2, 1));
        body.addView(status, new LinearLayout.LayoutParams(-1, -2));

        separator = style.divider();
        LinearLayout.LayoutParams divider = new LinearLayout.LayoutParams(-1, style.dp(1));
        divider.topMargin = style.dp(12);
        divider.bottomMargin = style.dp(4);
        body.addView(separator, divider);
        sourceRow = row("音源 PCM", source, "amhifi.audio.source");
        outputRow = row("DAC 输出", output, "amhifi.audio.output");
        body.addView(sourceRow);
        body.addView(outputRow);
        notice.setTextColor(style.secondary);
        notice.setMaxLines(3);
        notice.setPadding(0, style.dp(10), 0, style.dp(2));
        notice.setTag("amhifi.audio.notice");
        body.addView(notice, new LinearLayout.LayoutParams(-1, -2));
        setEmpty("正在读取…", "");
        dialog = HostPanel.showCompact(activity, "音频信息", body, () -> {
            disposed = true;
            UiCalls.main.removeCallbacks(refresh);
        });
        if (initial != null && !initial.isEmpty()) render(initial);
        UiCalls.main.post(refresh);
        return dialog;
    }

    private LinearLayout row(String label, TextView value, String tag) {
        LinearLayout row = new LinearLayout(activity);
        row.setTag(tag);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(style.dp(40));
        row.setPadding(0, style.dp(8), 0, style.dp(8));
        TextView caption = style.text(label, 13, false);
        caption.setTextColor(style.secondary);
        caption.setMaxLines(2);
        LinearLayout.LayoutParams left = new LinearLayout.LayoutParams(style.dp(72), -2);
        left.rightMargin = style.dp(12);
        row.addView(caption, left);
        value.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        value.setMaxLines(2);
        value.setTextDirection(View.TEXT_DIRECTION_LTR);
        value.setTag(tag + ".value");
        row.addView(value, new LinearLayout.LayoutParams(0, -2, 1));
        return row;
    }

    void render(Bundle state) {
        AudioInfoModel model = new AudioInfoModel(state);
        mode.setText(model.mode + (model.device.isEmpty() ? "" : " · " + model.device));
        indicator.setBackground(style.shape(model.usb ? style.accent : style.secondary, 3));
        source.setText(model.source);
        output.setText(model.output);
        sourceRow.setVisibility(model.hasSource ? View.VISIBLE : View.GONE);
        outputRow.setVisibility(model.hasOutput ? View.VISIBLE : View.GONE);
        separator.setVisibility(model.hasSource || model.hasOutput ? View.VISIBLE : View.GONE);
        notice.setText(model.notice);
        notice.setVisibility(model.notice.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void setEmpty(String status, String explanation) {
        mode.setText(status);
        sourceRow.setVisibility(View.GONE);
        outputRow.setVisibility(View.GONE);
        separator.setVisibility(View.GONE);
        notice.setText(explanation);
        notice.setVisibility(explanation.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void load() {
        if (disposed || loading || !UiStyle.alive(activity)) return;
        if (dialog != null && !dialog.getWindow().getDecorView().hasWindowFocus()) {
            UiCalls.main.postDelayed(refresh, 1500);
            return;
        }
        loading = true;
        UiCalls.run(activity, "state", null, state -> {
            loading = false;
            if (disposed) return;
            render(state);
            UiCalls.main.postDelayed(refresh, 1200);
        }, failure -> {
            loading = false;
            if (disposed) return;
            setEmpty("暂不可用", "请在设置中连接模块");
            UiCalls.main.postDelayed(refresh, 3000);
        });
    }
}
