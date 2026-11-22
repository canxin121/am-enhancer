package de.robv.android.xposed;

import java.lang.reflect.Member;
import java.util.LinkedHashSet;
import java.util.Set;

/** Records registrations in the emulator harness. Included in the instrumentation APK only. */
public final class XposedBridge {
    public static final Set<Member> registered = new LinkedHashSet<>();

    private XposedBridge() {}

    public static XC_MethodHook.Unhook hookMethod(Member member, XC_MethodHook callback) {
        registered.add(member);
        return null;
    }
}
