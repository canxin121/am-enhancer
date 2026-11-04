#!/usr/bin/env python3
"""Synthetic regression: an ABI report must never claim live 7.0 acceptance."""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "tools"))
from audit_apple_music_700 import evaluate


def add(target, owner, methods=(), fields=()):
    target["L" + owner + ";"] = {
        "methods": list(methods), "fields": list(fields), "super": "Ljava/lang/Object;"
    }


def run():
    old, new = {}, {}
    sink = "com/google/android/exoplayer2/audio/AudioSink"
    renderer = "com/apple/android/music/playback/renderer/SVAudioRendererV2"
    frag = "com/apple/android/music/player/fragment/PlayerLyricsViewFragment"
    menu = "com/apple/android/music/player/fragment/d0"
    p = "Lcom/apple/android/music/ttml/javanative/model/SongInfo$SongInfoPtr;"
    sink_api = [("configure", "(IIII[III)V"), ("handleBuffer", "(Ljava/nio/ByteBuffer;J)Z")]
    for destination in (old, new):
        add(destination, sink, sink_api)
        add(destination, renderer, [("<init>", "()V")], [("audioSink", "L" + sink + ";")])
        add(destination, "com/apple/android/music/ttml/javanative/TTMLParser$TTMLParserNative",
            [("songInfoFromTTML", "(Ljava/lang/String;)" + p)])
        add(destination, "com/apple/android/music/ttml/javanative/model/SongInfo$SongInfoNative",
            [("getLanguage", "()Ljava/lang/String;"), ("hasTranslation", "(Ljava/lang/String;)Z"),
             ("setTranslation", "(Ljava/lang/String;)Z"),
             ("getTranslationLanguages",
              "()Lcom/apple/android/mediaservices/javanative/common/StringVector$StringVectorNative;")])
        add(destination, "com/apple/android/music/storeapi/stores/AccountStore",
            [("activeAccount", "()Lcom/apple/android/music/storeapi/model/Account;")])
    add(old, frag, [("R2", "(" + p + ")V")], [("a1", p)])
    add(new, frag, [("F2", "(" + p + ")V")], [("f1", p), ("l1", "Landroid/widget/PopupWindow;")])
    add(old, menu, [("onClick", "(Landroid/view/View;)V")])
    add(new, menu, [("a", "()V")])
    add(new, "com/apple/android/music/player/fragment/a0",
        [("onClick", "(Landroid/view/View;)V")],
        [("a", "Lcom/apple/android/music/player/fragment/PlayerLyricsViewFragment;")])
    add(old, "com/apple/android/music/utils/AppSharedPreferences")
    add(old, "u8/E")
    add(old, "H5/g")
    add(new, "w9/Q", [("F", "(Ljava/lang/String;Ljava/util/Map;Lkotlin/coroutines/Continuation;)Ljava/lang/Object;")])
    add(new, "N6/g")
    add(new, "com/apple/android/medialibrary/library/a", [("g", "(LN6/g;)LAh/m;")])
    add(new, "com/apple/android/music/settings2/fragment/SettingsFragment", [("PageContent", "(Lz0/m;I)V")])
    add(new, "com/apple/android/music/storeapi/stores/proxy/AccountStoreProxy")
    add(old, "com/apple/android/music/library2/j",
        [("onModelBound", "(Lcom/airbnb/epoxy/w;Ljava/lang/Object;I)V")])
    add(new, "com/apple/android/music/library2/j",
        [("g", "(Lcom/airbnb/epoxy/w;Ljava/lang/Object;Landroid/view/View;I)V")])
    result = evaluate(old, new)
    assert result["audio_sink"]["status"] == "structurally_compatible_not_device_validated"
    assert result["lyrics_native"]["status"] == "core_abi_stable_requires_new_ui_hooks"
    assert result["lyrics_menu"]["status"] == "needs_v7_click_and_binding_adapter"
    assert result["lyrics_menu"]["evidence"]["audited_v7_popup_on_click"]
    assert result["lyrics_menu"]["evidence"]["audited_v7_popup_fragment_owner"]
    assert result["settings"]["status"] == "needs_compose_settings_integration"
    assert result["catalog_and_library_sources"]["status"] == "needs_v7_authorized_client_and_query_adapter"
    assert result["library_and_now_playing_ui"]["status"] == "needs_v7_epoxy_and_binding_adapter"
    assert not any(section["operationally_validated"] for section in result.values())
    # Negative guard: one changed AudioSink method is not safe to auto-adapt.
    new["L" + sink + ";"]["methods"] = [("handleBuffer", "(Ljava/nio/ByteBuffer;J)Z")]
    assert evaluate(old, new)["audio_sink"]["status"] == "needs_adaptation"
    print("Apple Music 7.0.0 static ABI classifier: 9 synthetic checks passed; no host injection")


if __name__ == "__main__":
    run()
