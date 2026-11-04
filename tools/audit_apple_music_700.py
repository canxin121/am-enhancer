#!/usr/bin/env python3
"""Read-only Apple Music 7.0.0/1614 DEX ABI comparison.

Input is a locally extracted class/method/field inventory, NOT an APK or code
dump checked into the repository. Produces only bounded structural evidence.
An ABI match cannot establish actual LSPosed injection, UI, sound, or account
behaviour; the report therefore never declares full operational support.
"""
import argparse
import hashlib
import json
from pathlib import Path


APK_SHA256 = "0b063d70fc55b8a7a1f304ef8a1e8a60b59aa22cd18ab911034d8852a2278bbc"
L = lambda path: "L" + path + ";"


def methods(db, name):
    value = db.get(L(name)) or {}
    return {tuple(member) for member in value.get("methods", [])}


def fields(db, name):
    value = db.get(L(name)) or {}
    return {tuple(member) for member in value.get("fields", [])}


def presence(db, name, method, descriptor):
    return (method, descriptor) in methods(db, name)


def evaluate(old, new):
    sink = "com/google/android/exoplayer2/audio/AudioSink"
    renderer = "com/apple/android/music/playback/renderer/SVAudioRendererV2"
    vm = "com/apple/android/music/player/viewmodel/PlayerLyricsViewModel"
    frag = "com/apple/android/music/player/fragment/PlayerLyricsViewFragment"
    parser = "com/apple/android/music/ttml/javanative/TTMLParser$TTMLParserNative"
    native = "com/apple/android/music/ttml/javanative/model/SongInfo$SongInfoNative"
    song_ptr = "Lcom/apple/android/music/ttml/javanative/model/SongInfo$SongInfoPtr;"
    result = {}

    def record(key, status, facts):
        result[key] = {"status": status, "evidence": facts}

    audio_sink_unchanged = bool(methods(old, sink)) and methods(old, sink) == methods(new, sink)
    renderer_sink = ("audioSink", L(sink)) in fields(old, renderer) & fields(new, renderer)
    record("audio_sink", "structurally_compatible_not_device_validated" if audio_sink_unchanged and renderer_sink else "needs_adaptation",
           {"sink_methods_unchanged": audio_sink_unchanged, "sink_method_count": len(methods(new, sink)),
            "renderer_audio_sink_field_unchanged": renderer_sink,
            "renderer_constructor_changed": {x for x in methods(old, renderer) if x[0] == "<init>"} !=
                                           {x for x in methods(new, renderer) if x[0] == "<init>"}})
    native_parser = presence(new, parser, "songInfoFromTTML", "(Ljava/lang/String;)" + song_ptr)
    native_translation = all(presence(new, native, n, d) for n, d in (
        ("getLanguage", "()Ljava/lang/String;"), ("hasTranslation", "(Ljava/lang/String;)Z"),
        ("setTranslation", "(Ljava/lang/String;)Z"), ("getTranslationLanguages",
         "()Lcom/apple/android/mediaservices/javanative/common/StringVector$StringVectorNative;")))
    record("lyrics_native", "core_abi_stable_requires_new_ui_hooks" if native_parser and native_translation else "needs_adaptation",
           {"native_ttml_parser": native_parser, "translation_native_setters": native_translation,
            "old_fragment_update": presence(old, frag, "R2", "("+song_ptr+")V"),
            "old_fragment_update_in_v7": presence(new, frag, "R2", "("+song_ptr+")V"),
            "v7_fragment_update": presence(new, frag, "F2", "("+song_ptr+")V"),
            "v7_popup_field": ("l1", "Landroid/widget/PopupWindow;") in fields(new, frag),
            "v7_pointer_field": ("f1", song_ptr) in fields(new, frag)})
    menu = "com/apple/android/music/player/fragment/d0"
    record("lyrics_menu", "needs_v7_click_and_binding_adapter",
           {"legacy_on_click_removed": presence(old, menu, "onClick", "(Landroid/view/View;)V")
                                    and not presence(new, menu, "onClick", "(Landroid/view/View;)V"),
            "new_on_click_not_equivalent": presence(new, menu, "a", "()V"),
            "audited_v7_popup_on_click": presence(new,
                "com/apple/android/music/player/fragment/a0", "onClick", "(Landroid/view/View;)V"),
            "audited_v7_popup_fragment_owner": (
                "a", "Lcom/apple/android/music/player/fragment/PlayerLyricsViewFragment;")
                 in fields(new, "com/apple/android/music/player/fragment/a0"),
            "legacy_preferences_removed": L("com/apple/android/music/utils/AppSharedPreferences") not in new})
    record("settings", "needs_compose_settings_integration",
           {"settings2_fragment_present": L("com/apple/android/music/settings2/fragment/SettingsFragment") in new,
            "page_content_present": any(name == "PageContent" for name, _ in
              methods(new, "com/apple/android/music/settings2/fragment/SettingsFragment")),
            "old_settings_fragment_present": L("com/apple/android/music/settings/fragment/SettingsFragment") in new})
    media = "com/apple/android/medialibrary/library/a"
    record("catalog_and_library_sources", "needs_v7_authorized_client_and_query_adapter",
           {"v65_media_api_present": L("u8/E") in old,
            "v65_media_api_removed": L("u8/E") not in new,
            "v7_media_api_candidate": presence(new, "w9/Q", "F",
                "(Ljava/lang/String;Ljava/util/Map;Lkotlin/coroutines/Continuation;)Ljava/lang/Object;"),
            "v65_query_type_removed": L("H5/g") not in new,
            "v7_query_type_present": L("N6/g") in new,
            "v7_library_query_signature": presence(new, media, "g", "(LN6/g;)LAh/m;")})
    row = "com/apple/android/music/library2/j"
    record("library_and_now_playing_ui", "needs_v7_epoxy_and_binding_adapter",
           {"old_callback": presence(old, row, "onModelBound", "(Lcom/airbnb/epoxy/w;Ljava/lang/Object;I)V"),
            "new_callback": presence(new, row, "g", "(Lcom/airbnb/epoxy/w;Ljava/lang/Object;Landroid/view/View;I)V")})
    account = "com/apple/android/music/storeapi/stores/AccountStore"
    record("account_and_cache_lifecycle", "account_store_abi_stable_accessor_changes",
           {"account_store_methods_unchanged": bool(methods(old, account))
             and methods(old, account) == methods(new, account),
            "v7_store_proxy_present": L("com/apple/android/music/storeapi/stores/proxy/AccountStoreProxy") in new})
    for item in result.values():
        item["operationally_validated"] = False
    return result


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--old", type=Path, required=True, help="6.5.3 local DEX ABI inventory JSON")
    ap.add_argument("--new", type=Path, required=True, help="7.0.0 local DEX ABI inventory JSON")
    ap.add_argument("--host-apk", type=Path, help="optional locally pulled host APK to pin SHA-256")
    ap.add_argument("--output", type=Path, help="optional report path under ignored build directory")
    args = ap.parse_args()
    old = json.loads(args.old.read_text())
    new = json.loads(args.new.read_text())
    if args.host_apk:
        actual = hashlib.sha256(args.host_apk.read_bytes()).hexdigest()
        if actual != APK_SHA256:
            ap.error("Host APK SHA-256 is not the audited Apple Music 7.0.0 build")
    features = evaluate(old, new)
    report = {"audited_version": "7.0.0", "audited_version_code": 1614,
              "host_base_apk_sha256": APK_SHA256, "static_only": True,
              "fully_compatible": False,
              "requires_live_lsposed_and_ui_acceptance": True,
              "class_counts": {"v653": len(old), "v700": len(new)},
              "features": features}
    for name, info in features.items():
        print(f"{name}: {info['status']}")
        print("  " + ", ".join(f"{k}={v}" for k,v in info["evidence"].items()))
    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(json.dumps(report, ensure_ascii=False, indent=2, sort_keys=True) + "\n")
        print("report:", args.output)
    else:
        print(json.dumps(report, ensure_ascii=False, indent=2, sort_keys=True))


if __name__ == "__main__":
    main()
