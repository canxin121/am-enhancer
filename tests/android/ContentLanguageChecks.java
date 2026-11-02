package cn.cxits.amenhancer.tests;

import android.app.Activity;
import android.app.Instrumentation;
import android.net.Uri;
import android.os.Bundle;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.HashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Module settings regression only. This does not load Apple Music, install or
 * execute LSPosed hooks, request catalog/lyric data, or prove localized display.
 * Audio assertions compare provider control snapshots, not physical playback.
 */
public final class ContentLanguageChecks extends Instrumentation {
    private static final String[] LANGUAGE_FIELDS = {
        "contentLanguage", "editorialStorefront", "lyricSelectionMode", "lyricOriginalMode",
        "catalogLanguage", "lyricTranslationLanguage", "lyricOriginalScript",
        "lyricPronunciationLanguage", "lyricPronunciationScript",
        "lyricTranslationDisplay", "lyricPronunciationDisplay"
    };
    private static final String[] ROUTE_FIELDS = {
        "revision", "outputConfigRevision", "mode", "armed", "leased",
        "usbAutoEnabled", "autoSafetyApproved", "hardwareConfirmed", "compatibleOptIn",
        "device", "identity", "lease", "lastUsbDetachRevision", "faultBlocking"
    };
    private int checks;
    private final StringBuilder log = new StringBuilder();
    private Bundle routeBaseline;
    private Locale defaultLocale, displayLocale, formatLocale;
    private String resourceLocales;

    private void ok(boolean condition, String description) {
        checks++;
        if (!condition) throw new AssertionError(description);
        log.append("PASS ").append(description).append('\n');
    }

    private Bundle ipc(String operation, Bundle input) {
        return getTargetContext().getContentResolver().call(
            Uri.parse("content://cn.cxits.amenhancer.config/control"), operation, null, input);
    }

    private Bundle languages(Bundle state) {
        ok(state != null, "module provider returned a settings snapshot");
        Bundle value = state.getBundle("contentLanguages");
        ok(value != null, "content settings have an independent Bundle");
        String missing = null;
        for (String field : LANGUAGE_FIELDS)
            if (!value.containsKey(field) || !(value.get(field) instanceof String)) { missing = field; break; }
        ok(missing == null, "unified settings and compatibility projections are present"
            + (missing == null ? "" : ": invalid " + missing));
        ok(value.containsKey("revision"), "content settings include their own revision");
        ok(value.getLong("schema", -1) == 2, "content settings use unified schema 2");
        ok(Objects.equals(value.getString("contentLanguage"), value.getString("catalogLanguage"))
                && Objects.equals(value.getString("contentLanguage"), value.getString("lyricTranslationLanguage")),
            "catalog and lyric translation derive from the same reading language");
        ok("automatic".equals(value.getString("lyricSelectionMode"))
                && "official-original".equals(value.getString("lyricOriginalMode")),
            "lyrics use automatic selection and official original material");
        ok("".equals(value.getString("lyricOriginalScript"))
                && "".equals(value.getString("lyricPronunciationLanguage"))
                && "".equals(value.getString("lyricPronunciationScript"))
                && "host".equals(value.getString("lyricTranslationDisplay"))
                && "host".equals(value.getString("lyricPronunciationDisplay")),
            "retired manual lyric controls cannot override automatic selection or host display");
        return new Bundle(value);
    }

    private Bundle save(Bundle values) {
        Bundle request = new Bundle(values);
        request.putString("op", "contentLanguages");
        Bundle state = ipc("hostSettings", request);
        unchangedControls(state);
        return languages(state);
    }

    private static boolean same(Object a, Object b) {
        if (a instanceof Bundle && b instanceof Bundle) {
            Bundle left = (Bundle) a, right = (Bundle) b;
            if (!left.keySet().equals(right.keySet())) return false;
            for (String key : left.keySet()) if (!same(left.get(key), right.get(key))) return false;
            return true;
        }
        return Objects.deepEquals(a, b);
    }

    private void sameSettings(Bundle expected, Bundle actual, boolean includeRevision, String stage) {
        Set<String> keys = new HashSet<>(expected.keySet());
        Set<String> actualKeys = new HashSet<>(actual.keySet());
        if (!includeRevision) { keys.remove("revision"); actualKeys.remove("revision"); }
        ok(keys.equals(actualKeys), stage + ": all setting fields retained");
        String changed = null;
        for (String key : keys) if (!same(expected.get(key), actual.get(key))) { changed = key; break; }
        ok(changed == null, stage + ": complete setting values preserved" + (changed == null ? "" : ": changed " + changed));
    }

    private void unchangedControls(Bundle state) {
        ok(state != null, "settings save returned module control state");
        String changed = null;
        for (String field : ROUTE_FIELDS)
            if (routeBaseline.containsKey(field) != state.containsKey(field)
                    || !same(routeBaseline.get(field), state.get(field))) { changed = field; break; }
        ok(changed == null, "route/output revisions, intent and ownership stay unchanged"
            + (changed == null ? "" : ": changed " + changed));
        ok(same(routeBaseline.getBundle("outputPreferences"), state.getBundle("outputPreferences")),
            "settings-only save leaves output format preferences unchanged");
        ok(!state.getBoolean("outputChangeQueued", false), "language save does not queue an output reconfiguration");
        ok(!state.containsKey("action"), "language save does not issue a USB authorization or activity action");
        ok(defaultLocale.equals(Locale.getDefault()), "module process default Locale unchanged");
        ok(displayLocale.equals(Locale.getDefault(Locale.Category.DISPLAY)), "module process display Locale unchanged");
        ok(formatLocale.equals(Locale.getDefault(Locale.Category.FORMAT)), "module process format Locale unchanged");
        ok(resourceLocales.equals(getTargetContext().getResources().getConfiguration().getLocales().toLanguageTags()),
            "module resource UI locales unchanged");
        // Running playback has its own advancing telemetry. Only test the quiet
        // snapshot when the initial provider state had no audio owner or stream.
        Bundle initialAudio = routeBaseline.getBundle("audio"), audio = state.getBundle("audio");
        boolean initiallyQuiet = !routeBaseline.getBoolean("leased", false)
            && (initialAudio == null || (!initialAudio.getBoolean("running", false) && !initialAudio.getBoolean("playing", false)));
        if (initiallyQuiet)
            ok(audio == null || (!audio.getBoolean("running", false) && !audio.getBoolean("playing", false)),
                "quiet provider snapshot does not acquire synthetic running or playing telemetry");
    }

    private Bundle change(Bundle previous, String field, String value) {
        Bundle expected = new Bundle(previous);
        expected.putString(field, value);
        if ("contentLanguage".equals(field)) {
            expected.putString("catalogLanguage", value);
            expected.putString("lyricTranslationLanguage", value);
        }
        Bundle input = new Bundle();
        input.putString("contentLanguage", expected.getString("contentLanguage"));
        input.putString("editorialStorefront", expected.getString("editorialStorefront"));
        Bundle saved = save(input);
        ok(saved.getLong("revision") == previous.getLong("revision") + 1,
            "changing " + field + " increments only the content revision once");
        sameSettings(expected, saved, false, "independent " + field);
        return saved;
    }

    private void rejectWithoutMutation(Bundle previous, Bundle request, String description) {
        request.putString("op", "contentLanguages");
        boolean rejected = false;
        try { ipc("hostSettings", request); }
        catch (IllegalArgumentException expected) { rejected = true; }
        ok(rejected, description + " is rejected as invalid input");
        Bundle state = ipc("read", null);
        unchangedControls(state);
        sameSettings(previous, languages(state), true, description + " commits no partial settings");
    }

    @Override public void onCreate(Bundle arguments) { super.onCreate(arguments); start(); }

    @Override public void onStart() {
        Bundle originalSettings = null;
        boolean restoreRequired = false;
        Throwable failure = null;
        log.append("SCOPE=MODULE_SETTINGS_ONLY\n")
            .append("LSPosed injection/hits, Apple requests, real content, UI rebinding and offline playback are NOT exercised.\n");
        try {
            defaultLocale = Locale.getDefault();
            displayLocale = Locale.getDefault(Locale.Category.DISPLAY);
            formatLocale = Locale.getDefault(Locale.Category.FORMAT);
            resourceLocales = getTargetContext().getResources().getConfiguration().getLocales().toLanguageTags();
            routeBaseline = ipc("read", null);
            originalSettings = languages(routeBaseline);
            ok(originalSettings.getLong("revision") < Long.MAX_VALUE - 32,
                "content revision has capacity for reversible settings regression");

            String language = "ja-JP".equals(originalSettings.getString("contentLanguage")) ? "fr-FR" : "ja-JP";
            Bundle expected = new Bundle(originalSettings);
            expected.putString("contentLanguage", language);
            expected.putString("catalogLanguage", language);
            expected.putString("lyricTranslationLanguage", language);
            expected.putString("editorialStorefront", "cn");
            Bundle mixedCase = new Bundle();
            mixedCase.putString("contentLanguage", language.toLowerCase(Locale.ROOT));
            mixedCase.putString("editorialStorefront", "CN");
            restoreRequired = true;
            Bundle current = save(mixedCase);
            sameSettings(expected, current, false, "two user controls persist with canonical values and derived lyric settings");
            ok(current.getLong("revision") == originalSettings.getLong("revision") + 1,
                "one changed settings transaction increments the independent content revision once");

            sameSettings(current, save(current), true, "saving identical selections is a revision no-op");
            current = change(current, "editorialStorefront", "tw");
            current = change(current, "contentLanguage", "ja-JP".equals(language) ? "fr-FR" : "ja-JP");

            Bundle oldStyleRequest = new Bundle();
            oldStyleRequest.putString("catalogLanguage", current.getString("catalogLanguage"));
            oldStyleRequest.putString("lyricTranslationLanguage", "not_a_tag");
            sameSettings(current, save(oldStyleRequest), true,
                "old catalog input retains region and cannot restore a separate translation preference");

            Bundle oldChangedRequest = new Bundle();
            oldChangedRequest.putString("catalogLanguage", "ZH-hans");
            oldChangedRequest.putString("lyricTranslationLanguage", "ko-KR");
            expected = new Bundle(current);
            expected.putString("contentLanguage", "zh-Hans");
            expected.putString("catalogLanguage", "zh-Hans");
            expected.putString("lyricTranslationLanguage", "zh-Hans");
            Bundle compatibility = save(oldChangedRequest);
            sameSettings(expected, compatibility, false, "old catalog-only client updates the unified language");
            ok(compatibility.getLong("revision") == current.getLong("revision") + 1,
                "compatibility save increments only once for the actual unified-language change");
            current = compatibility;

            Bundle retired = new Bundle(current);
            retired.putString("catalogLanguage", "../../ignored");
            retired.putString("lyricTranslationLanguage", "not_a_tag");
            retired.putString("lyricOriginalScript", "Han");
            retired.putString("lyricPronunciationLanguage", "x-invalid");
            retired.putString("lyricPronunciationScript", "Latn-Hans");
            retired.putString("lyricTranslationDisplay", "true");
            retired.putString("lyricPronunciationDisplay", "yes");
            retired.putString("lyricSelectionMode", "manual");
            retired.putLong("schema", 1);
            retired.putLong("revision", 0);
            sameSettings(current, save(retired), true,
                "canonical language wins and obsolete independent controls cannot alter settings or revision");

            String[][] invalid = {
                {"contentLanguage", "../../invalid"}, {"contentLanguage", "en_US"},
                {"contentLanguage", "fil-PH"}, {"editorialStorefront", "../cn"},
                {"editorialStorefront", "zz"}, {"editorialStorefront", " cn"}
            };
            for (String[] item : invalid) {
                Bundle wrong = new Bundle(current);
                // A second, valid change must not commit before validation fails.
                wrong.putString("contentLanguage", "ja-JP");
                wrong.putString("editorialStorefront", "jp");
                wrong.putString(item[0], item[1]);
                rejectWithoutMutation(current, wrong, "invalid " + item[0]);
            }
            Bundle badCompatibility = new Bundle();
            badCompatibility.putString("catalogLanguage", "../../invalid");
            badCompatibility.putString("editorialStorefront", "jp");
            rejectWithoutMutation(current, badCompatibility, "invalid old catalog-language alias");
            Bundle incomplete = new Bundle(current);
            incomplete.remove("contentLanguage");
            incomplete.remove("catalogLanguage");
            rejectWithoutMutation(current, incomplete, "missing canonical language and compatibility alias");

            Bundle official = new Bundle();
            official.putString("contentLanguage", "");
            official.putString("editorialStorefront", "");
            expected = new Bundle(current);
            expected.putString("contentLanguage", "");
            expected.putString("catalogLanguage", "");
            expected.putString("lyricTranslationLanguage", "");
            expected.putString("editorialStorefront", "");
            Bundle restoredPolicy = save(official);
            sameSettings(expected, restoredPolicy, false, "two-control reset restores automatic language and account display region");
            ok(restoredPolicy.getLong("revision") == current.getLong("revision") + 1,
                "returning selections to host policy is one content-only revision");
            log.append("Configuration persistence is not evidence of available translations or active host display.\n");
        } catch (Throwable error) {
            failure = error;
        } finally {
            if (restoreRequired && originalSettings != null) {
                try {
                    // Copy every original Bundle field, including extended and
                    // future selections. The save API owns the monotonic revision;
                    // it must never be rewound to revive an obsolete async result.
                    Bundle restore = new Bundle(originalSettings);
                    restore.putString("op", "contentLanguages");
                    Bundle restoredState = ipc("hostSettings", restore);
                    Bundle restored = languages(restoredState);
                    sameSettings(originalSettings, restored, false, "finally restores the complete original settings Bundle");
                    ok(restored.getLong("revision") >= originalSettings.getLong("revision"),
                        "settings restoration keeps the content revision monotonic");
                    unchangedControls(restoredState);
                } catch (Throwable restorationFailure) {
                    if (failure == null) failure = restorationFailure;
                    else failure.addSuppressed(restorationFailure);
                }
            }
        }

        // Finish only after restoration; a restore failure must fail this test.
        Bundle result = new Bundle();
        if (failure == null) {
            result.putString("stream", log + "\nCONTENT_LANGUAGE_CHECKS_PASSED=" + checks
                + "\nSETTINGS_ONLY=true HOST_LOCALIZATION_VALIDATED=false\n"
                + "No host injection, lyric requests, localized host rendering or audio playback was exercised.\n");
            finish(Activity.RESULT_OK, result);
        } else {
            StringWriter trace = new StringWriter();
            failure.printStackTrace(new PrintWriter(trace));
            result.putString("stream", log + "\nFAILED\n" + trace);
            finish(Activity.RESULT_CANCELED, result);
        }
    }
}
