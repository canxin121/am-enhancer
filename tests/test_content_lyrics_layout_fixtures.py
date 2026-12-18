#!/usr/bin/env python3
"""Exercise the audited karaoke bind callbacks without bundling the host app."""
from pathlib import Path
import subprocess
import tempfile


stubs = {
    "android/content/Context.java": """
package android.content;
public class Context {
 public final android.content.pm.PackageManager pm = new android.content.pm.PackageManager();
 public String getPackageName() { return "com.apple.android.music"; }
 public android.content.pm.PackageManager getPackageManager() { return pm; }
 public android.content.res.Resources getResources() { return new android.content.res.Resources(); }
}
""",
    "android/content/pm/PackageInfo.java": """
package android.content.pm;
public class PackageInfo {
 public String versionName;
 public long code;
 public long getLongVersionCode() { return code; }
}
""",
    "android/content/pm/PackageManager.java": """
package android.content.pm;
public class PackageManager {
 public static class NameNotFoundException extends Exception {}
 public final PackageInfo info = new PackageInfo();
 public PackageInfo getPackageInfo(String pkg, int flags) throws NameNotFoundException { return info; }
}
""",
    "android/content/res/Resources.java": """
package android.content.res;
public class Resources {
 public int getIdentifier(String name, String type, String pkg) {
  if (name.equals("lyrics_pronunciation_vertical_container")) return 11;
  if (name.equals("lyrics_no_break_container")) return 12;
  if (name.equals("song_lyrics_word")) return 13;
  return name.equals("song_lyrics_bg_word") ? 14 : 0;
 }
}
""",
    "android/text/Layout.java": """
package android.text;
public class Layout {
 private final int baseline;
 public Layout(int baseline) { this.baseline = baseline; }
 public int getLineCount() { return 1; }
 public int getLineBaseline(int line) { return baseline; }
}
""",
    "android/util/ArrayMap.java": """
package android.util;
public class ArrayMap<K,V> extends java.util.HashMap<K,V> {}
""",
    "android/view/Gravity.java": """
package android.view;
public class Gravity {
 public static final int TOP = 48, BOTTOM = 80, RIGHT = 5, VERTICAL_GRAVITY_MASK = 112;
}
""",
    "android/view/View.java": """
package android.view;
public class View {
 public static final int VISIBLE = 0;
 public int id;
 public ViewGroup.LayoutParams params = new com.google.android.flexbox.FlexboxLayout.a();
 public static class MeasureSpec {
  public static final int UNSPECIFIED = 0;
  public static int makeMeasureSpec(int size, int mode) { return size | mode; }
 }
 public int getId() { return id; }
 public int getVisibility() { return VISIBLE; }
 public ViewGroup.LayoutParams getLayoutParams() { return params; }
 public View findViewById(int search) { return id == search ? this : null; }
}
""",
    "android/view/ViewGroup.java": """
package android.view;
public class ViewGroup extends View {
 public static class LayoutParams {}
 public static class MarginLayoutParams extends LayoutParams {}
 public final java.util.List<View> children = new java.util.ArrayList<>();
 public int requests;
 public void requestLayout() { requests++; }
 public int getChildCount() { return children.size(); }
 public View getChildAt(int i) { return children.get(i); }
 @Override public View findViewById(int search) {
  if (getId() == search) return this;
  for (View child : children) {
   View found = child.findViewById(search);
   if (found != null) return found;
  }
  return null;
 }
}
""",
    "android/widget/LinearLayout.java": """
package android.widget;
public class LinearLayout extends android.view.ViewGroup {
 private int gravity = android.view.Gravity.BOTTOM | android.view.Gravity.RIGHT;
 public int getGravity() { return gravity; }
 public void setGravity(int value) { gravity = value; }
}
""",
    "android/widget/TextView.java": """
package android.widget;
public class TextView extends android.view.View {
 public int above = 30, below = 8, top, bottom, start = 2, end = 4;
 public void measure(int width, int height) {}
 public android.text.Layout getLayout() { return new android.text.Layout(above); }
 public int getCompoundPaddingTop() { return top; }
 public int getMeasuredHeight() { return top + above + below + bottom; }
 public int getPaddingStart() { return start; }
 public int getPaddingTop() { return top; }
 public int getPaddingEnd() { return end; }
 public int getPaddingBottom() { return bottom; }
 public void setPaddingRelative(int start, int top, int end, int bottom) {
  this.start = start;
  this.top = top;
  this.end = end;
  this.bottom = bottom;
 }
}
""",
    "com/google/android/flexbox/FlexboxLayout.java": """
package com.google.android.flexbox;
public class FlexboxLayout extends android.view.ViewGroup {
 public static class a extends MarginLayoutParams { public int d = -1; }
 public int alignment = 4;
 public int getAlignItems() { return alignment; }
}
""",
    "com/apple/android/music/common/views/FullWidthAlphaGradientFlexboxLayout.java": """
package com.apple.android.music.common.views;
public class FullWidthAlphaGradientFlexboxLayout extends com.google.android.flexbox.FlexboxLayout {}
""",
    "com/apple/android/music/ttml/javanative/model/LyricsWordVector.java": """
package com.apple.android.music.ttml.javanative.model;
public class LyricsWordVector {}
""",
    "de/robv/android/xposed/XC_MethodHook.java": """
package de.robv.android.xposed;
public class XC_MethodHook {
 public static class MethodHookParam {
  public Object[] args;
  public boolean threw;
  public boolean hasThrowable() { return threw; }
 }
 protected void afterHookedMethod(MethodHookParam p) {}
}
""",
    "de/robv/android/xposed/XposedBridge.java": """
package de.robv.android.xposed;
import java.lang.reflect.Method;
public class XposedBridge {
 public static Method hooked;
 private static XC_MethodHook callback;
 public static void hookMethod(Method method, XC_MethodHook hook) {
  if (hooked != null) throw new AssertionError("registered a second hook");
  hooked = method;
  callback = hook;
 }
 public static void after(boolean threw, Object... args) {
  XC_MethodHook.MethodHookParam p = new XC_MethodHook.MethodHookParam();
  p.args = args;
  p.threw = threw;
  callback.afterHookedMethod(p);
 }
}
""",
    "cn/cxits/amenhancer/HostRuntime.java": """
package cn.cxits.amenhancer;
final class HostRuntime {
 static void log(String key, String message) {
  if (key.endsWith("UNAVAILABLE")) throw new AssertionError(message);
 }
}
""",
    "cn/cxits/amenhancer/KaraokeLayoutFixture.java": """
package cn.cxits.amenhancer;
import android.content.Context;
import android.util.ArrayMap;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.apple.android.music.common.views.FullWidthAlphaGradientFlexboxLayout;
import com.google.android.flexbox.FlexboxLayout;
import de.robv.android.xposed.XposedBridge;

public final class KaraokeLayoutFixture {
 private static void check(boolean value, String message) {
  if (!value) throw new AssertionError(message);
 }

 private static FlexboxLayout.a params(View view) {
  return (FlexboxLayout.a) view.getLayoutParams();
 }

 public static void main(String[] args) {
  Context host = new Context();
  ClassLoader loader = KaraokeLayoutFixture.class.getClassLoader();
  host.pm.info.versionName = args[0];
  host.pm.info.code = 1234;
  ContentLanguageLyricsLayoutHooks.install(host, loader);
  check(XposedBridge.hooked == null, "unknown build must not install the layout callback");
  host.pm.info.code = Long.parseLong(args[1]);
  ContentLanguageLyricsLayoutHooks.install(host, loader);
  ContentLanguageLyricsLayoutHooks.install(host, loader);
  check(XposedBridge.hooked != null && XposedBridge.hooked.getName().equals(args[2])
      && XposedBridge.hooked.getDeclaringClass().getSimpleName().equals(args[3]),
      "each supported build must hook only its karaoke word binder");

  FullWidthAlphaGradientFlexboxLayout row = new FullWidthAlphaGradientFlexboxLayout();
  View plain = new TextView();
  row.children.add(plain);
  ArrayMap<Integer,Integer> readings = new ArrayMap<>();
  readings.put(1000, 1);
  XposedBridge.after(false, null, readings, row, 0, 0, false, false);
  check(params(plain).d == -1, "words without any visible reading stack keep the stock layout");

  LinearLayout stack = new LinearLayout();
  stack.id = 11;
  row.children.add(stack);
  LinearLayout grouped = new LinearLayout();
  grouped.id = 12;
  LinearLayout nestedStack = new LinearLayout();
  nestedStack.id = 11;
  grouped.children.add(nestedStack);
  grouped.children.add(new TextView());
  row.children.add(grouped);
  LinearLayout plainGroup = new LinearLayout();
  plainGroup.id = 12;
  plainGroup.children.add(new TextView());
  row.children.add(plainGroup);
  View explicit = new TextView();
  params(explicit).d = 2;
  row.children.add(explicit);
  View unrelated = new View();
  row.children.add(unrelated);
  XposedBridge.after(true, null, readings, row, 0, 0, false, false);
  XposedBridge.after(false, null, null, row, 0, 0, false, false);
  XposedBridge.after(false, null, new ArrayMap<>(), row, 0, 0, false, false);
  XposedBridge.after(false, null, readings, row, 0, 0, true, false);
  XposedBridge.after(false, null, readings, row, 0, 0, false, true);
  row.alignment = 2;
  XposedBridge.after(false, null, readings, row, 0, 0, false, false);
  check(params(plain).d == -1 && params(grouped).d == -1 && row.requests == 0
      && grouped.getGravity() == (Gravity.BOTTOM | Gravity.RIGHT),
      "native failure, hidden reading, direction changes, and intentional non-stretch layouts are untouched");

  row.alignment = 4;
  XposedBridge.after(false, null, readings, row, 0, 0, false, false);
  check(params(plain).d == 0 && params(plainGroup).d == 0,
      "words and non-breaking groups without readings keep their natural height");
  check(grouped.getGravity() == (Gravity.TOP | Gravity.RIGHT),
      "an unannotated word in a mixed non-breaking group also stays at the top");
  check(params(stack).d == -1 && params(grouped).d == -1 && params(explicit).d == 2 && params(unrelated).d == -1
      && row.alignment == 4 && row.requests == 1,
      "stacked words, explicit alignment, and flexbox defaults remain intact");
  row.children.clear();
  View nextSong = new TextView();
  row.children.add(nextSong);
  XposedBridge.after(false, null, null, row, 0, 0, false, false);
  check(params(nextSong).d == -1 && row.requests == 1, "recycled row has no residual alignment override");

  // Both words have readings, but the two original views have different
  // natural metrics. Align the original layer before the host measures it.
  row.children.clear();
  TextView first = new TextView();
  first.id = 13;
  first.below = 11;
  TextView second = new TextView();
  second.id = 13;
  second.above = 40;
  TextView reading = new TextView();
  reading.above = 80;
  stack.children.clear();
  stack.children.add(first);
  stack.children.add(reading);
  LinearLayout secondStack = new LinearLayout();
  secondStack.id = 11;
  secondStack.children.add(second);
  row.children.add(stack);
  row.children.add(secondStack);
  XposedBridge.after(false, null, readings, row, 0, 0, false, false);
  check(first.top + first.above == 40 && second.top + second.above == 40
      && first.getMeasuredHeight() == 51 && second.getMeasuredHeight() == 51,
      "fully annotated words share both the original baseline and the reading boundary");
  check(first.start == 2 && first.end == 4 && reading.top == 0 && reading.bottom == 0,
      "baseline adjustment leaves horizontal spacing and pronunciation metrics intact");
  XposedBridge.after(false, null, readings, row, 0, 0, false, false);
  check(first.top == 10 && second.bottom == 3, "repeated measurement never accumulates padding");
 }
}
""",
}

for owner, binders in (("A", ("g0", "c0")), ("x", ("c0",))):
    methods = "".join(f"""
 public ArrayMap {binder}(LyricsWordVector words, ArrayMap readings, FullWidthAlphaGradientFlexboxLayout row,
     int layoutId, int lineId, boolean rtl, boolean readingRtl) {{ return new ArrayMap(); }}
""" for binder in binders)
    stubs[f"com/apple/android/music/player/{owner}.java"] = f"""
package com.apple.android.music.player;
import android.util.ArrayMap;
import com.apple.android.music.common.views.FullWidthAlphaGradientFlexboxLayout;
import com.apple.android.music.ttml.javanative.model.LyricsWordVector;
public class {owner} {{ {methods} }}
"""

stubs["kka.java"] = (
    "import android.util.ArrayMap;\n"
    "import com.apple.android.music.common.views.FullWidthAlphaGradientFlexboxLayout;\n"
    "import com.apple.android.music.ttml.javanative.model.LyricsWordVector;\n"
    "public class kka {\n"
    " public ArrayMap Z(LyricsWordVector words, ArrayMap readings, FullWidthAlphaGradientFlexboxLayout row,\n"
    "     int layoutId, int lineId, boolean rtl, boolean readingRtl) { return new ArrayMap(); }\n"
    "}\n"
)

with tempfile.TemporaryDirectory(prefix="lyrics-layout-") as work:
    directory = Path(work)
    for name, source in stubs.items():
        target = directory / name
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(source, encoding="utf-8")
    release_sources = Path("app/src/main/java/cn/cxits/amenhancer")
    subprocess.run(["javac", "--release", "8", "-d", work,
                    str(release_sources/"ContentLanguageLyricsLayoutHooks.java"),
                    str(release_sources/"Compatibility.java"),
                    str(release_sources/"AppleMusic7Release.java"),
                    *map(str, directory.rglob("*.java"))], check=True)
    for version, code, binder, owner in (("6.5.3", "1599", "g0", "A"),
                                         ("7.0.0", "1614", "c0", "x"),
                                         ("7.0.1", "1622", "c0", "A"),
                                         ("7.0.2", "1624", "c0", "A"),
                                         ("7.0.3", "1626", "c0", "A"),
                                         ("7.1.0", "1635", "Z", "kka")):
        subprocess.run(["java", "-cp", work, "cn.cxits.amenhancer.KaraokeLayoutFixture",
                        version, code, binder, owner], check=True)
print("Karaoke word layout callbacks passed for 6.5.3 and all four audited 7.0 builds")
