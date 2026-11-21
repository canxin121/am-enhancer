package cn.cxits.amenhancer;

import android.app.Activity;
import android.os.Bundle;
import android.widget.TextView;

import java.util.ArrayList;

final class UsbSettingsPanel {
    static void show(Activity activity) {
        UiCalls.run(activity, "state", null,
                state -> render(activity, deviceNames(state)),
                error -> render(activity, "无法读取输出设备"));
    }

    private static String deviceNames(Bundle state) {
        ArrayList<Bundle> devices = state.getParcelableArrayList("usbDevices");
        if (devices == null || devices.isEmpty()) return "没有输出设备";

        String selectedId = state.getBoolean("armed") && "usb".equals(state.getString("mode"))
                ? state.getString("device", "") : "";
        ArrayList<String> names = new ArrayList<>(devices.size());
        for (Bundle device : devices) {
            String name = UiStyle.clean(device.getString("name"), 70);
            if (name.isEmpty()) name = "USB DAC";
            if (!selectedId.isEmpty() && selectedId.equals(device.getString("id"))) return name;
            names.add(name);
        }
        return String.join("\n", names);
    }

    private static void render(Activity activity, String text) {
        UiStyle style = new UiStyle(activity);
        TextView message = style.text(text, 15, false);
        message.setPadding(0, style.dp(6), 0, style.dp(8));
        HostPanel.showCompact(activity, "输出设备", message, null);
    }

    private UsbSettingsPanel() {}
}
