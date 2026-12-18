package cn.cxits.amenhancer;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Bundle;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** Audited 7.0 request boundaries for editorial region and artist section links. */
final class ContentLanguage700RequestHooks {
    private static final String BUILDER = "com.apple.android.music.mediaapi.repository.cmd.MediaApiQueryCmd$Builder";
    private static final AtomicLong regionChanges = new AtomicLong();
    private static final AtomicLong editorialRequests = new AtomicLong();
    private static final AtomicLong artistShelvesCorrected = new AtomicLong();
    private static volatile String editorialStorefront = "";
    private static long revision = -1;
    private static boolean installed;

    private ContentLanguage700RequestHooks() {}

    static synchronized void onConfig(Bundle state) {
        Bundle content = state == null ? null : state.getBundle("contentLanguages");
        if (content == null) return;
        long incoming = content.getLong("revision", 0);
        if (incoming < revision) return;
        revision = incoming;
        editorialStorefront = ContentLanguagePreferences.safeEditorialStorefront(content.getString("editorialStorefront", ""));
    }

    static synchronized void install(Context context, ClassLoader loader) throws Exception {
        if (installed || context == null || loader == null || !HostApp.PACKAGE.equals(context.getPackageName())) return;
        PackageInfo info = context.getPackageManager().getPackageInfo(HostApp.PACKAGE, 0);
        AppleMusic7Release release = AppleMusic7Release.match(info.versionName, info.getLongVersionCode());
        if (release == null) return;
        Class<?> builder = Class.forName(BUILDER, false, loader);
        Method build = builder.getDeclaredMethod("build"), withPath = builder.getDeclaredMethod("withPath", String.class);
        Field sources = field(builder, "sources", Set.class), offline = field(builder, "offlineMode", boolean.class),
            path = field(builder, "path", String.class), url = field(builder, "url", String.class);
        if (!build.getReturnType().getName().equals("com.apple.android.music.mediaapi.repository.cmd.MediaApiQueryCmd")
                || withPath.getReturnType() != builder)
            throw new NoSuchMethodException("7.0 catalog command ABI mismatch");
        boolean v710 = release.uses710Abi();
        boolean updated = release != AppleMusic7Release.V700;
        Class<?> http = Class.forName(v710 ? "luc" : "y9.k", false, loader);
        Class<?> body = Class.forName(v710 ? "twh" : updated ? "jk.C" : "kk.C", false, loader);
        Class<?> coroutine = Class.forName(v710 ? "dx4" : updated ? "gi.c" : "hi.c", false, loader);
        Method send = http.getDeclaredMethod("a", String.class, String.class, boolean.class, LinkedHashMap.class,
            Map.class, body, coroutine);
        Field origin = field(http, "a", String.class);
        if (send.getReturnType() != Object.class || Modifier.isStatic(send.getModifiers()))
            throw new NoSuchMethodException("7.0 catalog HTTP ABI mismatch");

        XposedBridge.hookMethod(build, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam hook) {
                String storefront = editorialStorefront;
                if (storefront.isEmpty()) return;
                try {
                    Object owner = hook.thisObject;
                    String originalPath = (String) path.get(owner), originalUrl = (String) url.get(owner);
                    Set<?> source = (Set<?>) sources.get(owner);
                    Boolean isOffline = (Boolean) offline.get(owner);
                    if (originalUrl != null || !ContentLanguage700CatalogPolicy.catalogOnly(source, isOffline)) return;
                    String target = ContentLanguage700CatalogPolicy.editorialPath(originalPath, storefront);
                    if (target == null) return;
                    withPath.invoke(owner, target);
                    if (regionChanges.incrementAndGet() <= 6)
                        HostRuntime.log("CONTENT_700_CATALOG_SCOPED", "storefront=" + storefront + " public_editorial=true");
                } catch (Exception | LinkageError failure) {
                    HostRuntime.log("CONTENT_700_CATALOG_REJECTED", "cause_class=" + failure.getClass().getName());
                }
            }
        });
        XposedBridge.hookMethod(send, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam hook) {
                // Module-owned authorized raw reads use the absolute URL branch.
                if (!"GET".equals(hook.args[1]) || !Boolean.FALSE.equals(hook.args[2]) || hook.args[5] != null) return;
                String target = (String) hook.args[0];
                Map<?, ?> original = (Map<?, ?>) hook.args[4];
                try {
                    String host = (String) origin.get(hook.thisObject);
                    String storefront = editorialStorefront;
                    String regionalPath = ContentLanguage700CatalogPolicy.editorialFeedPath(host, target, original, storefront);
                    String group = regionalPath == null ? "apple-curator" : (String) original.get("name");
                    if (regionalPath == null)
                        regionalPath = ContentLanguage700CatalogPolicy.editorialCuratorPath(host, target, storefront);
                    if (regionalPath != null) {
                        hook.args[0] = regionalPath;
                        // Let the selected storefront supply its default locale. The host's
                        // device/account locale may be unsupported in that storefront.
                        if (original != null && original.containsKey("l")) {
                            Map<?, ?> regional = new LinkedHashMap<>(original);
                            regional.remove("l");
                            hook.args[4] = regional;
                        }
                        if (editorialRequests.incrementAndGet() <= 24)
                            HostRuntime.log("CONTENT_700_EDITORIAL_REGION_REQUEST",
                                "group=" + group + " storefront=" + storefront);
                        return;
                    }
                    Map<?, ?> corrected = ContentLanguage700CatalogPolicy.artistShelfQuery(host, target, original);
                    if (corrected == original) return;
                    hook.args[4] = corrected;
                    if (artistShelvesCorrected.incrementAndGet() <= 8)
                        HostRuntime.log("CONTENT_700_ARTIST_SHELF_REQUEST_REPAIRED", "source=apple_link");
                } catch (IllegalAccessException unavailable) { return; }
            }
        });
        installed = true;
        HostRuntime.log("CONTENT_700_CATALOG_HOOK_INSTALLED", "profile=" + release + " source=public_catalog");
    }

    private static Field field(Class<?> owner, String name, Class<?> kind) throws Exception {
        Field field = owner.getDeclaredField(name);
        if (Modifier.isStatic(field.getModifiers()) || !kind.isAssignableFrom(field.getType()))
            throw new NoSuchFieldException(name);
        field.setAccessible(true);
        return field;
    }
}
