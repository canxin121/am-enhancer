#!/usr/bin/env python3
"""Static DEX audit for language display/Media3 boundaries; no runtime acceptance.

Only compact signature/opcode facts are written. Apple implementation bodies,
credentials, installed app data and user labels are neither read nor exported.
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

MUSIC = "com/apple/android/music/"
MODEL = MUSIC + "model/"
ENTITY = MUSIC + "mediaapi/models/"
PLAYER = MUSIC + "player/"
MEDIA = MUSIC + "playback/model/"
CONTROLLER = MUSIC + "playback/controller/MediaPlayerController"
PROFILES = {
    "a05a36a5678015fd49d8c73aed2087e7a2f8f3232376733a2cf2f82623895736":
        dict(version="6.5.2", helper="O", manager="P", session="k0", update="I", timeline="W0", adapter="Y8/a", row="Z8/e", row_base="Z8/a"),
    "94265bb6f75c6f62e45148504af8c860d8fadeee0ff142e13e667c9069058733":
        dict(version="6.5.3", helper="P", manager="Q", session="m0", update="F", timeline="Y0", adapter="a9/a", row="b9/e", row_base="b9/a"),
}

def audit(path, dexdump):
    with path.open("rb") as stream:
        digest = hashlib.file_digest(stream, "sha256").hexdigest()
    if digest not in PROFILES:
        raise ValueError("Only the two SHA256-pinned reviewed APK inputs are supported")
    profile = PROFILES[digest]
    helper, manager, session = [PLAYER + profile[key] for key in ("helper", "manager", "session")]
    entity_names = ["Song", "LibrarySong", "Album", "LibraryAlbum", "Artist", "LibraryArtist", "Playlist", "LibraryPlaylist"]
    interesting = {"L" + value + ";" for value in [helper, manager, manager + "$g", manager + "$u", session,
        "v3/v", "v3/v$a", "v3/t", "v3/t$b", ENTITY + "MediaEntity", *[ENTITY + name for name in entity_names],
        profile["adapter"], profile["row"], "androidx/recyclerview/widget/v", "androidx/recyclerview/widget/RecyclerView$f"]}
    classes = {}
    with zipfile.ZipFile(path) as archive, tempfile.TemporaryDirectory(prefix="ame-display-audit-") as tmp:
        for name in sorted(archive.namelist()):
            if re.fullmatch(r"classes\d*\.dex", name):
                target = Path(tmp) / name
                with archive.open(name) as src, target.open("wb") as dst:
                    shutil.copyfileobj(src, dst)
                classes.update(read_dex(target, dexdump, interesting))
                target.unlink()
    checks = []
    def note(name, valid):
        checks.append(dict(check=name, passed=bool(valid)))
    def find(owner, name, signature, inherited=False):
        cls = classes.get("L" + owner + ";")
        while cls:
            for member in cls.get_methods():
                if member.get_name() == name and descriptor(member.get_descriptor()) == signature:
                    return member
            cls = classes.get(cls.get_superclassname()) if inherited else None
        return None
    def require(owner, name, signature, inherited=False):
        member = find(owner, name, signature, inherited)
        note(owner + "." + name + signature, member is not None)
        return member
    def field(owner, name, signature):
        cls = classes.get("L" + owner + ";")
        note(owner + "." + name + ":" + signature, cls and any(
            m.get_name() == name and m.get_descriptor() == signature and not m.get_access_flags() & 8
            for m in cls.get_fields()))
    def code(member):
        return "".join(member.lines) if member else ""
    string = "()Ljava/lang/String;"
    for owner, names in [(MODEL + "BaseContentItem", ["getId", "getTitle", "getArtistName"]),
                         (MODEL + "BasePlaybackItem", ["getSubscriptionStoreId", "getArtistName", "getCollectionName", "getNowPlayingTitle", "getNowPlayingSubtitle"]),
                         (MEDIA + "StoreMediaItem", ["getSubscriptionStoreId", "getTitle", "getArtistName", "getAlbumTitle", "getCloudLibraryUniversalId"]),
                         (MEDIA + "LibraryMediaItem", ["getTitle", "getArtistName", "getAlbumTitle"]),
                         (ENTITY + "MediaEntity", ["getId", "getType", "getTitle", "getUniversalCloudLibraryId"]),
                         (ENTITY + "internals/PlayParams", ["getCatalogId"])]:
        for name in names: require(owner, name, string, True)
    require(MODEL + "Song", "getSubTitle", string)
    require(MODEL + "AlbumCollectionItem", "getSubTitle", string)
    for name, signature in [("getPersistentId", "()J"), ("isInLibrary", "()Z"), ("getContentType", "()I"), ("notifyChange", "()V")]:
        require(MODEL + "BaseContentItem", name, signature, True)
    for kind in ["Album", "AlbumCollectionItem", "Artist", "ArtistCollectionItem", "Playlist", "PlaylistCollectionItem"]:
        require(MODEL + kind, "getLibraryPlaylistId" if kind.startswith("Playlist") else "getCloudId", string, True)
        require(MODEL + kind, "notifyChange", "()V", True)
    require(ENTITY + "MediaEntity", "getPersistentId", "()Ljava/lang/Long;")
    require(ENTITY + "MediaEntity", "isFromLibrary", "()Ljava/lang/Boolean;")
    require(ENTITY + "MediaEntity", "getAttributes", "()L" + ENTITY + "internals/Attributes;")
    require(ENTITY + "MediaEntity", "getRelationships", "()Ljava/util/Map;")
    require(ENTITY + "internals/Attributes", "getPlayParams", "()L" + ENTITY + "internals/PlayParams;")
    require(ENTITY + "internals/Attributes", "getArtistName", string)
    require(ENTITY + "internals/Attributes", "getAlbumName", string)
    require(ENTITY + "internals/Relationship", "getEntities", "()[L" + ENTITY + "MediaEntity;")
    for name in entity_names:
        require(ENTITY + name, "toCollectionItemView", "(Landroid/os/Bundle;Z)L" + MODEL + "CollectionItemView;", True)
        if name.endswith(("Song", "Album")): require(ENTITY + name, "getSubtitle", string, True)
    for kind, source in [("Song", "Song"), ("Album", "Album"), ("LibraryAlbum", "AlbumCollectionItem"),
                         ("Artist", "ArtistCollectionItem"), ("Playlist", "Playlist"), ("LibraryPlaylist", "PlaylistCollectionItem")]:
        require(ENTITY + kind, "<init>", "(L" + MODEL + source + ";)V")
    require(ENTITY + "LibrarySong", "<init>", "(L" + ENTITY + "Song;)V")
    for member in ["a", "b", "c"]:
        field("v3/v", member, "Ljava/lang/CharSequence;")
        field("v3/v$a", member, "Ljava/lang/CharSequence;")
    field("v3/v", "I", "Landroid/os/Bundle;")
    field("v3/v$a", "I", "Landroid/os/Bundle;")
    clone = require("v3/v", "a", "()Lv3/v$a;")
    require("v3/v", "<init>", "(Lv3/v$a;)V")
    clone_code = code(clone)
    note("metadata_clone_copies_three_labels_and_extras", all(term in clone_code for term in
        ["Lv3/v;.a:", "Lv3/v;.b:", "Lv3/v;.c:", "Lv3/v;.I:", "Lv3/v$a;.a:", "Lv3/v$a;.b:", "Lv3/v$a;.c:", "Lv3/v$a;.I:"]))
    f = require(helper, "f", "(L" + CONTROLLER + ";L" + MEDIA + "PlayerQueueItem;)Lv3/v;")
    b = require(helper, "b", "(Lv3/v;)L" + MODEL + "PlaybackItem;")
    f_code, b_code = code(f), code(b)
    note("metadata_builder_reads_exact_player_labels", all(term in f_code for term in [
        ".getItem:()L" + MEDIA + "PlayerMediaItem;", ".getTitle:()Ljava/lang/String;",
        ".getArtistName:()Ljava/lang/String;", ".getAlbumTitle:()Ljava/lang/String;",
        "Lv3/v$a;.a:", "Lv3/v$a;.b:", "Lv3/v$a;.c:", "Lv3/v;.<init>:(Lv3/v$a;)V"]))
    note("metadata_decode_copies_labels_into_host_models", all(term in b_code for term in
        ["Lv3/v;.a:", "Lv3/v;.b:", "Lv3/v;.c:", ".setTitle:", ".setArtistName:", ".setCollectionName:"]))
    for name, signature in [("getItem", "()L" + MEDIA + "PlayerMediaItem;"), ("getPlaybackQueueId", "()J")]:
        require(MEDIA + "PlayerQueueItem", name, signature)
    for name, signature in [("getType", "()I"), ("getSubscriptionStoreId", string), ("getPersistentId", "()J"), ("getCloudLibraryUniversalId", string)]:
        require(MEDIA + "PlayerMediaItem", name, signature)
    c = require(helper, "c", "(L" + MEDIA + "PlayerMediaItem;L" + CONTROLLER + ";)Landroid/os/Bundle;")
    c_code = code(c)
    note("metadata_extras_include_identity_fields", all(term in c_code for term in [
        '"com.apple.android.music.playback.metadata.METADATA_KEY_MEDIA_ID"',
        '"com.apple.android.music.playback.metadata.PERSISTENT_ID"',
        '"com.apple.android.music.playback.metadata.MEDIA_ITEM_TYPE"']))
    note("metadata_builder_includes_real_queue_id", '"com.apple.android.music.playback.metadata.ITEM_QUEUE_ID"' in f_code and ".getPlaybackQueueId:()J" in f_code)
    require(manager, "<init>", "(L" + session + ";Landroid/os/Handler;)V")
    field(manager, "a", "L" + session + ";")
    field(manager, "b", "Landroid/os/Handler;")
    field(manager, "j", "Lv3/t;")
    field(session, "h", "L" + CONTROLLER + ";")
    require(CONTROLLER, "getCurrentItem", "()L" + MEDIA + "PlayerQueueItem;")
    on_update = require(manager, "onMetadataUpdated", "(L" + CONTROLLER + ";L" + MEDIA + "PlayerQueueItem;)V")
    require(manager + "$g", "<init>", "(L" + MEDIA + "PlayerQueueItem;L" + manager + ";L" + CONTROLLER + ";Lkotlin/coroutines/Continuation;)V")
    require(manager + "$g", "create", "(Ljava/lang/Object;Lkotlin/coroutines/Continuation;)Lkotlin/coroutines/Continuation;")
    replace = require(manager, profile["update"], "(Lv3/t;I)V")
    require(manager + "$u", "<init>", "(L" + manager + ";ZL" + PLAYER + profile["timeline"] + ";Lv3/t;Lkotlin/coroutines/Continuation;)V")
    require(manager + "$u", "create", "(Ljava/lang/Object;Lkotlin/coroutines/Continuation;)Lkotlin/coroutines/Continuation;")
    notify = require(manager + "$u", "invokeSuspend", "(Ljava/lang/Object;)Ljava/lang/Object;")
    unit_class=classes.get("Lkotlin/Unit;")
    note("unique_kotlin_unit_instance_for_module_owned_callback_cancellation", unit_class and sum(
        field.get_descriptor()=="Lkotlin/Unit;" and bool(field.get_access_flags()&8) for field in unit_class.get_fields())==1)
    callback = require(manager + "$g", "invokeSuspend", "(Ljava/lang/Object;)Ljava/lang/Object;")
    note("metadata_callback_dispatches_reviewed_host_coroutine", "L" + manager + "$g;" in code(on_update))
    callback_code = code(callback)
    note("metadata_coroutine_calls_display_builder_and_metadata_replace", "L" + helper + ";.f:" in callback_code
        and "L" + manager + ";." + profile["update"] + ":(Lv3/t;I)V" in callback_code)
    note("metadata_refresh_clones_existing_manager_media", "L" + manager + ";.j:Lv3/t;" in callback_code
         and "Lv3/t;.a:()Lv3/t$b;" in callback_code)
    note("metadata_replace_sets_current_media_then_dispatches_notification", "L" + manager + ";.j:Lv3/t;" in code(replace)
         and "L" + manager + "$u;.<init>:" in code(replace))
    notification_code = code(notify)
    note("metadata_notification_updates_listener_display", ".onMediaMetadataChanged:(Lv3/v;)V" in notification_code
         and ".onTimelineChanged:" in notification_code)
    note("metadata_and_notification_coroutines_have_no_suspending_invoke", not any(
        "invoke-" in line and "Lkotlin/coroutines/Continuation;" in line
        for line in (callback_code + notification_code).splitlines()))
    note("metadata_callback_contains_no_play_pause_seek_call", not re.search(r"\.(?:play|pause|stop|seekTo|setPlayWhenReady|setVolume):", callback_code))
    note("metadata_replace_and_notify_contain_no_play_pause_seek_call", not re.search(r"\.(?:play|pause|stop|seekTo|setPlayWhenReady|setVolume):", code(replace) + notification_code))
    field("v3/t", "d", "Lv3/v;")
    field("v3/t$b", "k", "Lv3/v;")
    require("v3/t", "a", "()Lv3/t$b;")
    require("v3/t$b", "a", "()Lv3/t;")
    require(profile["row"], "<init>", "(Lv3/t;I)V")
    field(profile["row"], "b", "Lv3/t;")
    field(profile["row_base"], "a", "I")
    require(profile["adapter"], "A", "(I)Ljava/lang/Object;", True)
    require(profile["adapter"], "l", "()V", True)
    getter = require("androidx/recyclerview/widget/v", "A", "(I)Ljava/lang/Object;")
    note("queue_getter_is_a_read_of_existing_list", "Ljava/util/List;.get:(I)Ljava/lang/Object;" in code(getter))
    return dict(apk=path.name, sha256=digest, version=profile["version"], kind="STATIC_DEX_ONLY", runtimeProven=False,
                networkUsed=False, emulatorStarted=False, passed=sum(row["passed"] for row in checks), total=len(checks), checks=checks)

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apks",nargs="+",type=Path)
    parser.add_argument("--output",type=Path,required=True)
    parser.add_argument("--dexdump",type=Path,default=Path("/home/canxin/Programs/Android/build-tools/34.0.0/dexdump"))
    args=parser.parse_args()
    if not args.dexdump.is_file(): parser.error("dexdump not found")
    if args.output.resolve() in {path.resolve() for path in [*args.apks,args.dexdump]}: parser.error("Output must not overwrite input")
    reports=[audit(path,args.dexdump) for path in args.apks]
    args.output.parent.mkdir(parents=True,exist_ok=True)
    args.output.write_text(json.dumps(dict(schema=1,runtimeLocalizationProven=False,reports=reports),ensure_ascii=False,indent=2)+"\n")
    print(json.dumps([dict(version=r["version"],passed=r["passed"],total=r["total"],runtimeProven=False) for r in reports]))
    return 0 if all(r["passed"]==r["total"] for r in reports) else 1

if __name__=="__main__":raise SystemExit(main())
