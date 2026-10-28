#!/usr/bin/env python3
"""SHA-pinned DEX lyric parser/selection/display contracts; never a live verification.

Only original module audit logic and compact boolean facts are emitted. No Apple
implementation, lyric document, account data, APK or DEX is written to the report.
"""
from pathlib import Path
import argparse
import hashlib
import json
import re
import shutil
import tempfile
import zipfile
from audit_content_language_host_source import PROFILES, read_dex, descriptor

MUSIC = "com/apple/android/music/"
NATIVE = MUSIC + "ttml/javanative/"
MODEL = NATIVE + "model/"
VM = MUSIC + "player/viewmodel/PlayerLyricsViewModel"
FRAGMENT = MUSIC + "player/fragment/PlayerLyricsViewFragment"
PARSER = NATIVE + "TTMLParser$TTMLParserNative"
SONG = MODEL + "SongInfo$SongInfoNative"
PTR = MODEL + "SongInfo$SongInfoPtr"
VECTOR = "com/apple/android/mediaservices/javanative/common/StringVector$StringVectorNative"


def audit(path, dexdump):
    sha = hashlib.sha256(path.read_bytes()).hexdigest()
    if sha not in PROFILES:
        raise ValueError("Unreviewed APK hash")
    classes = {}
    interesting = {"L" + name + ";" for name in (VM, FRAGMENT, MUSIC + "lyrics/StaticLyricsFragment", MUSIC + "ttml/e", MUSIC + "playback/util/LocaleUtil")}
    with zipfile.ZipFile(path) as archive, tempfile.TemporaryDirectory(prefix="ame-lyrics-audit-") as tmp:
        for name in sorted(archive.namelist()):
            if re.fullmatch(r"classes\d*\.dex", name):
                target = Path(tmp) / name
                with archive.open(name) as src, target.open("wb") as dst:
                    shutil.copyfileobj(src, dst)
                classes.update(read_dex(target, dexdump, interesting))
                target.unlink()
    checks = []

    def note(label, passed):
        checks.append(dict(check=label, passed=bool(passed)))

    def method(owner, name, signature=None, inherited=False):
        cls = classes.get("L" + owner + ";")
        while cls is not None:
            found = [m for m in cls.get_methods() if m.get_name() == name
                     and (signature is None or descriptor(m.get_descriptor()) == signature)]
            if len(found) == 1:
                return found[0]
            cls = classes.get(cls.get_superclassname()) if inherited else None
        return None

    def require(owner, name, signature, inherited=False, native=False):
        result = method(owner, name, signature, inherited)
        note(owner + "." + name + signature, result is not None
             and (not native or bool(result.get_access_flags() & 0x100)))
        return result

    def field(owner, name, expected=None, inherited=False):
        cls = classes.get("L" + owner + ";")
        found = None
        while cls is not None:
            for f in cls.get_fields():
                if f.get_name() == name:
                    found = f
                    break
            if found is not None:
                break
            cls = classes.get(cls.get_superclassname()) if inherited else None
        note(owner + "." + name + ":" + (expected or "audited_type"), found is not None
             and (expected is None or found.get_descriptor() == expected))
        return found.get_descriptor()[1:-1] if found is not None and found.get_descriptor().startswith("L") else ""

    def body(m):
        return "" if m is None else "".join(m.lines)

    require(PARSER, "<init>", "()V")
    require(PARSER, "songInfoFromTTML", "(Ljava/lang/String;)L" + PTR + ";", native=True)
    require(PTR, "get", "()L" + SONG + ";", native=True)
    require("org/bytedeco/javacpp/Pointer", "deallocate", "()V", inherited=True)
    for label in ("Translation", "Script", "Pronunciation"):
        require(SONG, "get" + label + "Languages", "()L" + VECTOR + ";", native=True)
        for verb in ("has", "set"):
            require(SONG, verb + label, "(Ljava/lang/String;)Z", native=True)
    for name in ("AdamId", "QueueId"):
        require(SONG, "get" + name, "()J", native=True)
        require(SONG, "set" + name, "(J)V", native=True)
    require(SONG, "getLanguage", "()Ljava/lang/String;", native=True)
    require(SONG, "getTranslation", "()Ljava/lang/String;", native=True)
    require(SONG, "generateLegacyLyricsLines", "(Ljava/lang/String;)L"+VECTOR+";", native=True)
    require(SONG, "generateLegacyLyricsLinesTranslations", "(Ljava/lang/String;Ljava/lang/String;)L"+VECTOR+";", native=True)
    require(SONG, "setLyricsId", "(Ljava/lang/String;)V", native=True)
    require(SONG, "getDuration", "()I", native=True)
    require(SONG, "getTiming", "()J", native=True)
    require(SONG, "getSections", "()L" + MODEL + "LyricsSectionVector;", native=True)
    require(VECTOR, "size", "()J", native=True)
    require(VECTOR, "get", "(J)Ljava/lang/String;", native=True)
    for kind in ("Section", "Line", "Word"):
        vector = MODEL + "Lyrics" + kind + "Vector"
        pointer = MODEL + "Lyrics" + kind + "$Lyrics" + kind + "Ptr"
        element = MODEL + "Lyrics" + kind + "$Lyrics" + kind + "Native"
        require(vector, "size", "()J", native=True)
        require(vector, "get", "(J)L" + pointer + ";", native=True)
        require(pointer, "get", "()L" + element + ";", native=True)
        require(element, "getBegin", "()I", inherited=True, native=True)
        require(element, "getEnd", "()I", inherited=True, native=True)
    require(MODEL + "LyricsSection$LyricsSectionNative", "getLines", "()L" + MODEL + "LyricsLineVector;", native=True)
    require(MODEL + "LyricsLine$LyricsLineNative", "getLineId", "()I", native=True)
    require(MODEL + "LyricsLine$LyricsLineNative", "getWords", "()L" + MODEL + "LyricsWordVector;", native=True)
    require(MODEL + "LyricsWord$LyricsWordNative", "getWordId", "()I", native=True)
    load = require(VM, "loadLyrics", "(L" + MUSIC + "model/PlaybackItem;)V")
    note("host_load_uses_separate_system_script_and_lyric_language", ".getSystemLyricsScripts:" in body(load)
         and "currentSystemLyricsLanguage" in body(load))
    note("host_native_lyric_identity_is_signed_long", "Ljava/lang/Long;.parseLong:" in body(load))
    require(VM, "buildTimeRangeToLyricsMap", "(L" + PTR + ";)V")
    require(VM, "onCleared", "()V")
    require(VM, "getCurrentSystemLyricsLanguage", "()Ljava/lang/String;")
    field(VM, "mLyricsResult", "Landroidx/lifecycle/MutableLiveData;")
    getter = method(VM, "getLyricsResult")
    note("getLyricsResult_reads_mutable_result_field", getter is not None and "mLyricsResult" in body(getter))
    require("androidx/lifecycle/MutableLiveData", "setValue", "(Ljava/lang/Object;)V", inherited=True)
    for name in ("getTranslationSelectedLiveResult", "getPronunciationSelectedLiveResult",
                 "getTranslationAvailableLiveResult", "getPronunciationAvailableLiveResult"):
        note(VM + "." + name, method(VM, name) is not None)
    update = require(FRAGMENT, "R2", "(L" + PTR + ";)V")
    require(FRAGMENT, "F2", "(L" + PTR + ";)Z")
    require(FRAGMENT, "G2", "(L" + PTR + ";)Z")
    require(FRAGMENT, "N2", "(L" + PTR + ";Z)V")
    note("fragment_update_compares_system_and_source_language", "Ljava/util/Locale;.getDefault:" in body(update)
         and ".equalsIgnoreCase:" in body(update) and "L" + SONG + ";.getLanguage:" in body(update))
    note("fragment_update_selects_native_translation_and_pronunciation", ".setTranslation:" in body(update)
         and ".setPronunciation:" in body(update))
    field(FRAGMENT, "h1", "L" + VM + ";")
    adapter = field(FRAGMENT, "i0")
    binding = field(FRAGMENT, "g0")
    controls = field(FRAGMENT, "a", inherited=True)
    if adapter:
        field(adapter, "d", "Z"); field(adapter, "e", "Z")
        observable = field(adapter, "a", inherited=True)
        if observable:
            require(observable, "b", "()V")
    if binding:
        button = field(binding, "j0", inherited=True)
        cls = classes.get("L" + button + ";")
        ancestors = []
        while cls is not None:
            ancestors.append(cls.get_superclassname())
            cls = classes.get(cls.get_superclassname())
        note("translation_control_is_android_view", button in ("android/view/View", "android/widget/ImageView", "android/widget/ImageButton") or any(a in ancestors for a in ("Landroid/view/View;", "Landroid/widget/ImageView;", "Landroid/widget/ImageButton;")))
        field(binding,"Y","Landroidx/recyclerview/widget/RecyclerView;",inherited=True)
    if controls:
        field(controls, "a0", "Z", inherited=True); field(controls, "b0", "Z", inherited=True)
    static=MUSIC+"lyrics/StaticLyricsFragment"
    static_update=require(static,"w1","(L"+static+";L"+PTR+";)V")
    require(static,"onPrepareOptionsMenu","(Landroid/view/Menu;)V")
    require(static,"onResume","()V");require(static,"onDestroy","()V")
    field(static,"h","L"+VM+";");field(static,"j","L"+PTR+";")
    field(static,"e","L"+MUSIC+"lyrics/a;");field(static,"a","L"+MUSIC+"model/PlaybackItem;")
    require(MUSIC+"lyrics/a","p","(Landroidx/recyclerview/widget/RecyclerView$D;I)V")
    require(MUSIC+"utils/AppSharedPreferences","isLyricsTranslationSelected","()Z")
    require(MUSIC+"utils/AppSharedPreferences","setLyricsTranslationSelected","(Z)V")
    note("static_lyrics_selects_translation_through_local_viewmodel_getter", ".getCurrentSystemLyricsLanguage:" in body(static_update)
         and ".setTranslation:" in body(static_update) and ".generateLegacyLyricsLinesTranslations:" in body(static_update))
    plain=MUSIC+"player/"+("M" if PROFILES[sha]["version"]=="6.5.2" else "L")
    field(plain,"e","Ljava/lang/String;");field(plain,"g","J")
    require(plain,"l","()V",inherited=True)
    require("androidx/recyclerview/widget/RecyclerView","getAdapter","()Landroidx/recyclerview/widget/RecyclerView$f;")
    return dict(apkSha256=sha, hostVersion=PROFILES[sha]["version"], runtimeProven=False,
                checked=len(checks), passed=sum(c["passed"] for c in checks), checks=checks)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apks", type=Path, nargs="+")
    parser.add_argument("--dexdump", type=Path, default=None)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    dexdump = args.dexdump or shutil.which("dexdump")
    if not dexdump:
        for root in (Path("/home/canxin/Android/Sdk/build-tools"), Path("/opt/android-sdk/build-tools")):
            found = sorted(root.glob("*/dexdump"))
            if found:
                dexdump = found[-1]
                break
    if not dexdump:
        parser.error("Pass --dexdump to the installed Android SDK dexdump")
    report = dict(schema=1, verification="static-original-dex-only", runtimeProven=False,
                  results=[audit(path, dexdump) for path in args.apks])
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(report, indent=2, ensure_ascii=False) + "\n")
    print(json.dumps([{k: row[k] for k in ("hostVersion", "checked", "passed", "runtimeProven")} for row in report["results"]]))
    if any(row["checked"] != row["passed"] for row in report["results"]):
        raise SystemExit(1)


if __name__ == "__main__":
    main()
