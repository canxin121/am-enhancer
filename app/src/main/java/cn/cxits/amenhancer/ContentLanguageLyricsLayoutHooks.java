package cn.cxits.amenhancer;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.res.Resources;
import android.text.Layout;
import android.util.ArrayMap;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

final class ContentLanguageLyricsLayoutHooks {
    private static final int ALIGN_AUTO = -1;
    private static final int ALIGN_FLEX_START = 0;
    private static final int ALIGN_STRETCH = 4;
    private static boolean installed;

    private ContentLanguageLyricsLayoutHooks() {}

    static Method wordBinder(String version, long code, ClassLoader loader) throws ReflectiveOperationException {
        AppleMusic7Release release = AppleMusic7Release.match(version, code);
        String adapterClass = release == null
            ? (Compatibility.legacyWordAdapter(version, code) == null ? null
                : "com.apple.android.music.player." + Compatibility.legacyWordAdapter(version, code))
            : release.wordAdapterClass();
        if (adapterClass == null) return null;
        Class<?> adapter = Class.forName(adapterClass, false, loader);
        Class<?> words = Class.forName("com.apple.android.music.ttml.javanative.model.LyricsWordVector", false, loader);
        Class<?> flex = Class.forName("com.apple.android.music.common.views.FullWidthAlphaGradientFlexboxLayout", false, loader);
        Method bind = adapter.getDeclaredMethod(release == null ? "g0" : release.wordAdapterMethod(),
            words, ArrayMap.class, flex, int.class, int.class, boolean.class, boolean.class);
        if (bind.getReturnType() != ArrayMap.class || Modifier.isStatic(bind.getModifiers())
                || !ViewGroup.class.isAssignableFrom(flex)) {
            throw new NoSuchMethodException("Karaoke word binder ABI");
        }
        return bind;
    }

    static synchronized void install(Context host, ClassLoader loader) {
        if (installed) return;
        try {
            String pkg = host.getPackageName();
            PackageInfo info = host.getPackageManager().getPackageInfo(pkg, 0);
            Method bind = wordBinder(info.versionName, info.getLongVersionCode(), loader);
            if (bind == null) return;
            Class<?> flex = bind.getParameterTypes()[2];
            Class<?> params = Class.forName("com.google.android.flexbox.FlexboxLayout$a", false, loader);
            Method containerAlignment = flex.getMethod("getAlignItems");
            // These releases store Flexbox LayoutParams.alignSelf in this field.
            Field itemAlignment = params.getDeclaredField("d");
            if (containerAlignment.getReturnType() != int.class
                    || !ViewGroup.MarginLayoutParams.class.isAssignableFrom(params)
                    || itemAlignment.getType() != int.class || Modifier.isStatic(itemAlignment.getModifiers())) {
                throw new NoSuchMethodException("Karaoke layout ABI");
            }
            itemAlignment.setAccessible(true);
            Resources res = host.getResources();
            int stackId = res.getIdentifier("lyrics_pronunciation_vertical_container", "id", pkg);
            int noBreakId = res.getIdentifier("lyrics_no_break_container", "id", pkg);
            int wordId = res.getIdentifier("song_lyrics_word", "id", pkg);
            int backgroundWordId = res.getIdentifier("song_lyrics_bg_word", "id", pkg);
            if (stackId == 0 || noBreakId == 0 || wordId == 0 || backgroundWordId == 0) {
                throw new IllegalStateException("Karaoke layout resources");
            }

            XposedBridge.hookMethod(bind, new XC_MethodHook() {
                private boolean failed;

                @Override protected void afterHookedMethod(MethodHookParam p) {
                    if (failed || p.hasThrowable() || p.args[1] == null || ((ArrayMap<?, ?>) p.args[1]).isEmpty()
                            || Boolean.TRUE.equals(p.args[5]) || Boolean.TRUE.equals(p.args[6])) return;
                    ViewGroup row = (ViewGroup) p.args[2];
                    try {
                        // The adapter measures the row and derives its highlight bounds next.
                        if ((int) containerAlignment.invoke(row) == ALIGN_STRETCH) {
                            alignWords(row, itemAlignment, stackId, noBreakId, wordId, backgroundWordId);
                        }
                    } catch (ReflectiveOperationException | RuntimeException unavailable) {
                        failed = true;
                        HostRuntime.log("CONTENT_LYRIC_LAYOUT_UNAVAILABLE", unavailable.getClass().getSimpleName());
                    }
                }
            });
            installed = true;
            HostRuntime.log("CONTENT_LYRIC_LAYOUT_HOOK_INSTALLED", "host=" + info.versionName);
        } catch (ReflectiveOperationException | android.content.pm.PackageManager.NameNotFoundException
                | RuntimeException | LinkageError unavailable) {
            HostRuntime.log("CONTENT_LYRIC_LAYOUT_UNAVAILABLE", unavailable.getClass().getSimpleName());
        }
    }

    private static void alignWords(ViewGroup row, Field alignment, int stackId, int noBreakId,
            int wordId, int backgroundWordId) throws IllegalAccessException {
        if (row.findViewById(stackId) == null) return;
        alignOriginalBaselines(row, wordId, backgroundWordId);
        boolean changed = false;
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            if (child instanceof LinearLayout && child.getId() == noBreakId) {
                LinearLayout group = (LinearLayout) child;
                if (group.findViewById(stackId) != null) {
                    group.setGravity((group.getGravity() & ~Gravity.VERTICAL_GRAVITY_MASK) | Gravity.TOP);
                    // The enclosed reading uses the full height of this flex item.
                    continue;
                }
            } else if (!(child instanceof TextView)) {
                continue;
            }
            ViewGroup.LayoutParams params = child.getLayoutParams();
            // A plain word with bottom gravity must keep its natural height beside a
            // word/reading stack. Give each newly built item its own alignment.
            if (alignment.getDeclaringClass().isInstance(params) && alignment.getInt(params) == ALIGN_AUTO) {
                alignment.setInt(params, ALIGN_FLEX_START);
                changed = true;
            }
        }
        if (changed) row.requestLayout();
    }

    private static void alignOriginalBaselines(ViewGroup row, int wordId, int backgroundWordId) {
        List<TextView> words = new ArrayList<>();
        collectOriginalWords(row, wordId, backgroundWordId, words);
        if (words.size() < 2) return;

        int unconstrained = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        int above = 0;
        int below = 0;
        // Each stack lays out its first child independently. Share the measured
        // ascent and descent so fallback fonts cannot shift neighboring words.
        for (TextView word : words) {
            word.measure(unconstrained, unconstrained);
            Layout text = word.getLayout();
            if (text == null || text.getLineCount() != 1) return;
            int baseline = word.getCompoundPaddingTop() + text.getLineBaseline(0);
            above = Math.max(above, baseline);
            below = Math.max(below, word.getMeasuredHeight() - baseline);
        }
        for (TextView word : words) {
            int baseline = word.getCompoundPaddingTop() + word.getLayout().getLineBaseline(0);
            int top = above - baseline;
            int bottom = below - (word.getMeasuredHeight() - baseline);
            if (top != 0 || bottom != 0) {
                word.setPaddingRelative(word.getPaddingStart(), word.getPaddingTop() + top,
                    word.getPaddingEnd(), word.getPaddingBottom() + bottom);
            }
        }
    }

    private static void collectOriginalWords(ViewGroup container, int wordId, int backgroundWordId, List<TextView> words) {
        for (int i = 0; i < container.getChildCount(); i++) {
            View child = container.getChildAt(i);
            if (child.getVisibility() != View.VISIBLE) continue;
            if (child instanceof TextView && (child.getId() == wordId || child.getId() == backgroundWordId)) {
                words.add((TextView) child);
            } else if (child instanceof ViewGroup) {
                collectOriginalWords((ViewGroup) child, wordId, backgroundWordId, words);
            }
        }
    }
}
