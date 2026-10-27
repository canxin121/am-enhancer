package org.research.amhifi;

import android.os.Bundle;
import java.util.ArrayList;
import java.util.Locale;

/** Observed audio formats only. Volume belongs to playback controls, not quality information. */
final class AudioInfoModel {
    final String mode, source, output, device, summary, notice;
    final boolean usb, hasSource, hasOutput;

    AudioInfoModel(Bundle state) {
        boolean requestedUsb = "usb".equals(state.getString("mode"));
        boolean fault = state.getBoolean("faultBlocking");
        usb = requestedUsb && state.getBoolean("leased") && !fault;
        Bundle audio = state.getBundle("audio");
        long sourceRate = audio == null ? 0 : audio.getLong("sourceRate");
        long sourceBits = audio == null ? 0 : audio.getLong("sourceBits");
        long outputRate = audio == null ? 0 : audio.getLong("outputRate");
        long outputBits = audio == null ? 0 : audio.getLong("outputBits");
        hasSource = usb && sourceRate > 0 && sourceBits > 0;
        hasOutput = usb && outputRate > 0 && outputBits > 0;
        mode = fault ? "输出已暂停" : usb ? (audio!=null&&audio.getBoolean("resampled")?"USB 独占 · 重采样":"USB 独占")
                : requestedUsb ? "等待 USB 播放" : "系统输出";
        source = hasSource ? format(sourceBits, sourceRate) : "由 Apple Music 管理";
        output = hasOutput ? format(outputBits, outputRate)
                : requestedUsb ? "等待设备就绪" : "跟随系统所选设备";

        String name = UiStyle.clean(state.getString("usbName", ""), 70);
        if (name.isEmpty()) {
            ArrayList<Bundle> devices = state.getParcelableArrayList("usbDevices");
            if (devices != null) {
                for (Bundle item : devices) {
                    if (item.getString("id", "").equals(state.getString("device", ""))) {
                        name = UiStyle.clean(item.getString("name", ""), 70);
                        break;
                    }
                }
            }
        }
        device = usb ? (name.isEmpty() ? "USB DAC" : name) : "";
        summary = hasOutput ? output : mode;
        notice = fault ? "可在设置中的日志查看原因"
                : !requestedUsb ? "跟随系统所选设备"
                : !hasSource && !hasOutput ? "开始播放后显示实际格式" : "";
    }

    static String format(long bits, long rate) {
        if (bits <= 0 || rate <= 0) return "尚无格式记录";
        String khz = rate % 1000 == 0 ? Long.toString(rate / 1000)
                : String.format(Locale.ROOT, "%.3f", rate / 1000.0)
                        .replaceAll("0+$", "").replaceAll("\\.$", "");
        return bits + " 位 · " + khz + " kHz";
    }
}
