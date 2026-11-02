#!/usr/bin/env python3
"""Audit the reviewed Apple 6.5.3 lyric-menu DEX contract without executing it.

Requires the exact reviewed APK. An optional extracted classes2.dex must also
match that APK entry. Only named boolean facts and input hashes are reported;
Apple implementation text, lyric content and account data are never exported.
Static success does not prove injection, native material availability or UI behavior.
"""
from pathlib import Path
import argparse
import hashlib
import json
import re
import shutil
import tempfile
import zipfile

from audit_content_language_host_source import read_dex, descriptor


APK_SHA256 = "94265bb6f75c6f62e45148504af8c860d8fadeee0ff142e13e667c9069058733"
MUSIC = "com/apple/android/music/"
FRAGMENT = MUSIC + "player/fragment/PlayerLyricsViewFragment"
MENU = MUSIC + "player/fragment/d0"
PRONUNCIATION_CALLBACK = MUSIC + "player/fragment/f0"
TRANSLATION_CALLBACK = MUSIC + "player/fragment/g0"
VM = MUSIC + "player/viewmodel/PlayerLyricsViewModel"
LOCALE = MUSIC + "playback/util/LocaleUtil"
PTR = MUSIC + "ttml/javanative/model/SongInfo$SongInfoPtr"
SONG = MUSIC + "ttml/javanative/model/SongInfo$SongInfoNative"
VECTOR = "com/apple/android/mediaservices/javanative/common/StringVector$StringVectorNative"
ITEM = "n7/La"
PREFERENCES = MUSIC + "utils/AppSharedPreferences"
POPUP = "android/widget/PopupWindow"
CALLBACK_INTERFACE = "Pg/l"
REQUIRED = {"L" + owner + ";" for owner in (
    MENU, FRAGMENT, VM, LOCALE, PTR, SONG, VECTOR, ITEM,
    PRONUNCIATION_CALLBACK, TRANSLATION_CALLBACK, PREFERENCES,
)}
INTERESTING = {"L" + owner + ";" for owner in (
    MENU, PRONUNCIATION_CALLBACK, TRANSLATION_CALLBACK,
)}


def sha256_file(path):
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1 << 20), b""):
            digest.update(chunk)
    return digest.hexdigest()


def statements(member):
    result = []
    if member is not None:
        for line in member.lines:
            match = re.search(r"\|[0-9a-fA-F]+:\s+(.+)", line)
            if match:
                result.append(match.group(1).strip())
    return result


def calls(code):
    result = []
    pattern = re.compile(r"\binvoke-([a-z/-]+)\s+\{([^}]*)\},\s*(L[^;]+;)\.([^\s:]+):(\([^)]*\)\S+)")
    for index, line in enumerate(code):
        match = pattern.search(line)
        if match:
            registers = re.findall(r"v\d+", match.group(2))
            if ".." in match.group(2) and len(registers) == 2:
                registers = ["v" + str(n) for n in range(int(registers[0][1:]), int(registers[1][1:]) + 1)]
            result.append(dict(index=index, kind=match.group(1), owner=match.group(3),
                               name=match.group(4), signature=descriptor(match.group(5)), registers=registers))
    return result


def invoked(invocations, owner, name, signature=None, kind=None):
    return [call for call in invocations if call["owner"] == "L" + owner + ";"
            and call["name"] == name and (signature is None or call["signature"] == signature)
            and (kind is None or call["kind"].split("/")[0] == kind)]


def result_register(code, call):
    if call is None or call["index"] + 1 >= len(code):
        return None
    match = re.match(r"move-result(?:-object|-wide)?\s+(v\d+)\b", code[call["index"] + 1])
    return None if match is None else match.group(1)


def direct_result_argument(code, producer, consumer, argument):
    """Require the immediate DEX result register to feed the later exact call.

    This intentionally declines to infer equivalent data flow through unknown
    instruction sequences. The reviewed menu uses these direct register flows.
    """
    if producer is None or consumer is None or producer["index"] >= consumer["index"]:
        return False
    register = result_register(code, producer)
    if register is None or len(consumer["registers"]) <= argument or consumer["registers"][argument] != register:
        return False
    # Reject a register overwrite between the producer result and its use.
    write = re.compile(r"(?:move(?:-object|-wide)?(?:/\S+)?|const(?:-\S+|/\S+)?|iget(?:-\S+)?|sget(?:-\S+)?|aget(?:-\S+)?)\s+" + register + r"\b")
    return not any(write.match(line) for line in code[producer["index"] + 2:consumer["index"]])


def guarded_before(code, lookup, enabled):
    if lookup is None or enabled is None or lookup["index"] >= enabled["index"]:
        return False
    register = result_register(code, lookup)
    if register is None:
        return False
    branch = re.compile(r"if-(?:eqz|nez)\s+" + register + r"\b")
    return any(branch.match(line) for line in code[lookup["index"] + 2:enabled["index"]])


def audit(apk, dexdump, extracted_dex=None):
    apk_sha = sha256_file(apk)
    if apk_sha != APK_SHA256:
        raise ValueError("Unreviewed APK digest; only the pinned Apple Music 6.5.3 / 1599 input is supported")
    classes, dex_hashes = {}, {}
    with zipfile.ZipFile(apk) as archive, tempfile.TemporaryDirectory(prefix="ame-lyrics-menu-") as temporary:
        entries = [name for name in archive.namelist() if re.fullmatch(r"classes\d*\.dex", name)]
        if len(entries) != len(set(entries)):
            raise ValueError("Duplicate DEX entries")
        entries.sort(key=lambda name: (name != "classes2.dex", 1 if name == "classes.dex" else int(name[7:-4])))
        if extracted_dex is not None:
            if "classes2.dex" not in entries:
                raise ValueError("The pinned APK does not contain classes2.dex")
            expected = hashlib.sha256(archive.read("classes2.dex")).hexdigest()
            if sha256_file(extracted_dex) != expected:
                raise ValueError("Extracted DEX does not match the pinned APK classes2.dex entry")
        for name in entries:
            if name == "classes2.dex" and extracted_dex is not None:
                target = extracted_dex
            else:
                target = Path(temporary) / name
                with archive.open(name) as source, target.open("wb") as destination:
                    shutil.copyfileobj(source, destination)
            dex_hashes[name] = sha256_file(target)
            parsed = read_dex(target, dexdump, INTERESTING)
            classes.update({name: value for name, value in parsed.items() if name in REQUIRED})
            if target.parent == Path(temporary):
                target.unlink()
            if REQUIRED.issubset(classes):
                break

    checks = {"reviewed_653_1599_apk_digest": apk_sha == APK_SHA256,
              "all_required_classes_found": REQUIRED.issubset(classes)}

    def method(owner, name, signature, static=False, native=None):
        cls = classes.get("L" + owner + ";")
        found = [] if cls is None else [member for member in cls.get_methods()
            if member.get_name() == name and descriptor(member.get_descriptor()) == signature]
        if len(found) != 1:
            return None
        member = found[0]
        if bool(member.get_access_flags() & 0x8) != static:
            return None
        if native is not None and bool(member.get_access_flags() & 0x100) != native:
            return None
        return member

    def field(owner, name, signature):
        cls = classes.get("L" + owner + ";")
        found = [] if cls is None else [member for member in cls.get_fields()
            if member.get_name() == name and descriptor(member.get_descriptor()) == signature]
        return len(found) == 1 and not bool(found[0].get_access_flags() & 0x8)

    checks["menu_owner_is_exact_instance_fragment_field"] = field(MENU, "a", "L" + FRAGMENT + ";")
    checks["fragment_pointer_is_exact_instance_a1_field"] = field(FRAGMENT, "a1", "L" + PTR + ";")
    checks["fragment_viewmodel_is_exact_instance_h1_field"] = field(FRAGMENT, "h1", "L" + VM + ";")
    click = method(MENU, "onClick", "(Landroid/view/View;)V", native=False)
    checks["menu_onclick_exact_instance_method"] = click is not None
    checks["system_script_match_exact_static_method"] = method(LOCALE, "matchToSystemLyricsScript", "(L" + VECTOR + ";)Ljava/lang/String;", static=True, native=False) is not None
    checks["viewmodel_language_lookup_exact_instance_method"] = method(VM, "getCurrentSystemLyricsLanguage", "()Ljava/lang/String;", native=False) is not None
    checks["song_pointer_get_exact_instance_native_method"] = method(PTR, "get", "()L" + SONG + ";", native=True) is not None
    checks["pronunciation_candidates_exact_instance_native_method"] = method(SONG, "getPronunciationLanguages", "()L" + VECTOR + ";", native=True) is not None
    checks["translation_availability_exact_instance_native_method"] = method(SONG, "hasTranslation", "(Ljava/lang/String;)Z", native=True) is not None
    checks["menu_enabled_setter_exact_instance_boolean_method"] = method(ITEM, "n0", "(Z)V") is not None
    checks["menu_callback_setter_exact_instance_function_method"] = method(ITEM, "o0", "(L" + CALLBACK_INTERFACE + ";)V") is not None

    code = statements(click)
    invocations = calls(code)
    candidates = invoked(invocations, SONG, "getPronunciationLanguages", "()L" + VECTOR + ";", "virtual")
    pronunciation = invoked(invocations, LOCALE, "matchToSystemLyricsScript", "(L" + VECTOR + ";)Ljava/lang/String;", "static")
    languages = invoked(invocations, VM, "getCurrentSystemLyricsLanguage", "()Ljava/lang/String;", "virtual")
    translations = invoked(invocations, SONG, "hasTranslation", "(Ljava/lang/String;)Z", "virtual")
    enabled = invoked(invocations, ITEM, "n0", "(Z)V", "virtual")
    single = lambda values: values[0] if len(values) == 1 else None
    checks["menu_reads_its_exact_fragment_pointer_and_viewmodel"] = all(any(
        "iget-object" in line and ("L" + owner + ";." + name + ":" + signature) in line for line in code)
        for owner, name, signature in ((MENU, "a", "L" + FRAGMENT + ";"),
            (FRAGMENT, "a1", "L" + PTR + ";"), (FRAGMENT, "h1", "L" + VM + ";")))
    checks["menu_directly_calls_each_scoped_lookup_once"] = len(pronunciation) == len(languages) == 1
    checks["menu_passes_native_pronunciation_candidates_to_script_lookup"] = direct_result_argument(code, single(candidates), single(pronunciation), 0)
    checks["menu_passes_viewmodel_language_to_native_has_translation"] = direct_result_argument(code, single(languages), single(translations), 1)
    checks["menu_directly_sets_two_native_item_enabled_states"] = len(enabled) == 2
    checks["pronunciation_lookup_has_null_guard_before_first_enabled_setter"] = len(enabled) == 2 and guarded_before(code, single(pronunciation), enabled[0])
    checks["translation_availability_has_boolean_guard_before_second_enabled_setter"] = len(enabled) == 2 and guarded_before(code, single(translations), enabled[1])
    checks["lookup_and_enabled_calls_are_synchronous_in_menu_onclick"] = (
        len(pronunciation) == len(languages) == len(translations) == 1 and len(enabled) == 2
        and pronunciation[0]["index"] < enabled[0]["index"] < languages[0]["index"]
        < translations[0]["index"] < enabled[1]["index"])
    callbacks = invoked(invocations, ITEM, "o0", "(L" + CALLBACK_INTERFACE + ";)V", "virtual")
    checks["menu_retains_two_native_callback_bindings"] = len(callbacks) == 2

    for label, owner, selected, setter in (
        ("pronunciation", PRONUNCIATION_CALLBACK, "getPronunciationSelectedLiveResult", "setLyricsPronunciationSelected"),
        ("translation", TRANSLATION_CALLBACK, "getTranslationSelectedLiveResult", "setLyricsTranslationSelected"),
    ):
        signature = "(L" + FRAGMENT + ";L" + POPUP + ";)V"
        checks[label + "_callback_exact_instance_constructor"] = method(owner, "<init>", signature, native=False) is not None
        checks["menu_constructs_native_" + label + "_callback"] = len(invoked(invocations, owner, "<init>", signature, "direct")) == 1
        invoke = method(owner, "invoke", "(Ljava/lang/Object;)Ljava/lang/Object;", native=False)
        checks[label + "_callback_exact_instance_invoke_method"] = invoke is not None
        delegate = calls(statements(invoke))
        checks[label + "_callback_reads_current_native_selection"] = len(invoked(delegate, VM, selected, kind="virtual")) == 1
        checks[label + "_callback_calls_native_preference_setter"] = len(invoked(delegate, PREFERENCES, setter, "(Z)V", "static")) == 1
        checks[label + "_preference_setter_exact_static_method"] = method(PREFERENCES, setter, "(Z)V", static=True, native=False) is not None
        checks[label + "_callback_dismisses_original_popup"] = len(invoked(delegate, POPUP, "dismiss", "()V", "virtual")) == 1
        checks[label + "_callback_does_not_directly_replace_lyric_result"] = invoke is not None and not any(
            call["name"] in ("copy", "setLyricsResult", "songInfoFromTTML", "buildTimeRangeToLyricsMap")
            or (call["owner"].startswith("Landroidx/lifecycle/") and call["name"] in ("setValue", "postValue"))
            for call in delegate)

    return dict(schema=1, apkSha256=apk_sha, dexSha256=dex_hashes,
                runtimeProven=False, checks=checks, allPassed=all(checks.values()))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--dexdump", type=Path)
    parser.add_argument("--dex", type=Path, help="Optional already extracted classes2.dex; its entry hash is verified")
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    dexdump = args.dexdump or shutil.which("dexdump")
    if not dexdump:
        parser.error("Pass --dexdump to an installed Android SDK dexdump executable")
    report = audit(args.apk, dexdump, args.dex)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(report, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    print(json.dumps(report, ensure_ascii=False))
    if not report["allPassed"]:
        raise SystemExit(1)


if __name__ == "__main__":
    main()
