#!/usr/bin/env python3
"""Read-only DEX ABI/evidence audit for the content rebuild host source.

Uses only Python standard library and Android SDK dexdump. Reports compact facts, never Apple implementations. Signature
and opcode checks establish a static contract only; they do not execute LSPosed,
native library queries, account requests, display binding, or offline playback.
"""
from pathlib import Path
import argparse
import hashlib
import json
import re
import shutil
import subprocess
import tempfile
import zipfile

PROFILES = {
    "a05a36a5678015fd49d8c73aed2087e7a2f8f3232376733a2cf2f82623895736":
        dict(version="6.5.2", api="s8/F", custom="x", storefront="N", raw="s8/p1", query="G5", rx="Sf/o", inventory="g", download_setter="c",
             consumer="Wf/e", disposable="ag/f", dispose="f", context="yg/g", suspended="zg/a", helper="ug/r",
             stores="f1/c", stores_type="aa/e", operation="y5/e", network="t8/D", custom_net="b", raw_net="t8/N0", raw_method="h", assembler="u8/k", converter="v5/a", cache_schema="l8/j", db_util="Gc/C", db_read="j", function="Ig/l", stmt_text="F0", stmt_null="Q", stmt_long="z"),
    "94265bb6f75c6f62e45148504af8c860d8fadeee0ff142e13e667c9069058733":
        dict(version="6.5.3", api="u8/E", custom="v", storefront="Q", raw="u8/o1", query="H5", rx="Zf/o", inventory="v", download_setter="d",
             consumer="dg/e", disposable="hg/f", dispose="e", context="Fg/i", suspended="Gg/a", helper="Bg/s",
             stores="A0/h", stores_type="da/c", operation="z5/e", network="v8/D", custom_net="d", raw_net="v8/N0", raw_method="o", assembler="w8/k", converter="w5/a", cache_schema="n8/i", db_util="Vi/d", db_read="i", function="Pg/l", stmt_text="A0", stmt_null="O", stmt_long="y"),
}

LIB = "com/apple/android/medialibrary/library/"
NATIVE = "com/apple/android/medialibrary/javanative/medialibrary/"
MUSIC = "com/apple/android/music/"
CONT = "Lkotlin/coroutines/Continuation;"

def descriptor(value):
    return value.replace(" ", "")

def converter_facts(body):
    """Narrow facts at manually reviewed offsets in the two SHA-pinned converters.

    This does not infer native property semantics from a Java method name. Both
    converter instruction streams were reviewed, including the UNKNOWN fallback.
    Only booleans are emitted; Apple instruction bodies are never written out.
    """
    instructions = {}
    for line in body.splitlines():
        match = re.search(r"\|([0-9a-f]+): (.*)", line)
        if match: instructions[int(match.group(1), 16)] = match.group(2)
    def has(offset, *terms):
        return all(term in instructions.get(offset, "") for term in terms)
    return {
        "converter_native_endpoint_comes_from_property32_200":
            has(0x1d, "const/16 v3", "#int 200 ") and has(0x1f, "{v1, v3}", ".get32BitNumericProperty:(I)I")
            and has(0x22, "move-result v1"),
        "converter_subscription_id_comes_from_property64_1":
            has(0x27, "const/4 v4", "#int 1 ") and has(0x28, "{v3, v4}", ".get64BitNumericProperty:(I)J")
            and has(0x2b, "move-result-wide v5") and has(0x88, "{v5, v6}", ".valueOf:(J)Ljava/lang/String;")
            and has(0x8b, "move-result-object v5") and has(0x8c, "{v0, v5}", ".setSubscriptionStoreId:(Ljava/lang/String;)V"),
        "converter_selector3_selects_subscription_identity":
            has(0x40, "const/4 v3", "#int 3 ") and has(0x47, "if-eq v1, v3, 004a")
            and has(0x4a, "{v5, v6}", ".valueOf:(J)Ljava/lang/String;") and has(0x4e, "{v0, v8}", ".setId:(Ljava/lang/String;)V"),
        "converter_unknown_may_fall_back_to_subscription":
            has(0x41, "if-eqz v1, 0062") and has(0x83, "move v1, v3")
            and has(0x170, "{v0, v1}", ".setPlaybackEndPointType:(I)V"),
    }

class DexMember:
    def __init__(self):
        self.name = ""
        self.signature = ""
        self.access = 0
        self.lines = []
    def get_name(self): return self.name
    def get_descriptor(self): return self.signature
    def get_access_flags(self): return self.access

class DexClass:
    def __init__(self):
        self.methods = []
        self.fields = []
        self.superclass = ""
    def get_methods(self): return self.methods
    def get_fields(self): return self.fields
    def get_superclassname(self): return self.superclass

def read_dex(dex, dexdump, interesting):
    proc = subprocess.Popen([str(dexdump), "-d", str(dex)], stdout=subprocess.PIPE,
                            stderr=subprocess.DEVNULL, text=True, errors="replace")
    classes = {}
    owner = ""
    cls = None
    section = ""
    member = None
    descriptor_re = re.compile(r"Class descriptor\s*:\s*'([^']+)'")
    super_re = re.compile(r"Superclass\s*:\s*'([^']+)'")
    name_re = re.compile(r"\s+name\s*:\s*'([^']+)'")
    type_re = re.compile(r"\s+type\s*:\s*'([^']+)'")
    flags_re = re.compile(r"\s+access\s*:\s*0x([0-9a-fA-F]+)")
    try:
        for line in proc.stdout:
            match = descriptor_re.search(line)
            if match:
                owner = match.group(1); cls = DexClass(); classes[owner] = cls
                section = ""; member = None
                continue
            if cls is None:
                continue
            match = super_re.search(line)
            if match:
                cls.superclass = match.group(1)
                continue
            stripped = line.strip()
            if stripped.startswith(("Static fields", "Instance fields")):
                section = "field"; member = None
                continue
            if stripped.startswith(("Direct methods", "Virtual methods")):
                section = "method"; member = None
                continue
            if line.startswith("    #") and section:
                member = DexMember()
                (cls.methods if section == "method" else cls.fields).append(member)
                continue
            if member is None:
                continue
            match = name_re.match(line)
            if match: member.name = match.group(1)
            match = type_re.match(line)
            if match: member.signature = match.group(1)
            match = flags_re.match(line)
            if match: member.access = int(match.group(1), 16)
            if section == "method" and owner in interesting:
                member.lines.append(line)
    finally:
        proc.stdout.close()
        status = proc.wait()
    if status:
        raise RuntimeError("dexdump failed")
    return classes

def audit(path, dexdump):
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1 << 20), b""):
            digest.update(chunk)
    sha = digest.hexdigest()
    if sha not in PROFILES:
        raise ValueError("Unsupported APK digest; this audit only covers the two reviewed input files")
    profile = PROFILES[sha]
    classes = {}
    interesting = {"L" + LIB + "a;", "L" + profile["network"] + ";", "L" + profile["raw_net"] + ";", "L" + profile["converter"] + ";"}
    interesting.update({"L"+profile["cache_schema"]+";", "L"+profile["db_util"]+";", "Lc4/a;", "Lc4/a$a;", "Lc4/a$a$a;"})
    with zipfile.ZipFile(path) as archive, tempfile.TemporaryDirectory(prefix="ame-source-audit-") as tmp:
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

    def methods(owner, name):
        cls = classes.get("L" + owner + ";")
        return [] if cls is None else [m for m in cls.get_methods() if m.get_name() == name]

    def method(owner, name, signature, inherited=False):
        cls = classes.get("L" + owner + ";")
        while cls is not None:
            for candidate in cls.get_methods():
                if candidate.get_name() == name and descriptor(candidate.get_descriptor()) == signature:
                    return candidate
            cls = classes.get(cls.get_superclassname()) if inherited else None
        return None

    def require(owner, name, signature, inherited=False):
        found = method(owner, name, signature, inherited)
        note(owner + "." + name + signature, found is not None)
        return found

    def field(owner, name, typ, static=None):
        cls = classes.get("L" + owner + ";")
        found = False
        if cls:
            for candidate in cls.get_fields():
                if candidate.get_name() == name and candidate.get_descriptor() == typ:
                    is_static = bool(candidate.get_access_flags() & 0x8)
                    found = static is None or is_static == static
        note(owner + "." + name + ":" + typ, found)

    def code(found):
        if found is None:
            return ""
        return "".join(found.lines)

    api, q, rx = profile["api"], profile["query"], profile["rx"]
    require(api, profile["custom"], "(Ljava/lang/String;Ljava/util/Map;" + CONT + ")Ljava/lang/Object;")
    require(api, profile["storefront"], "(" + CONT + ")Ljava/lang/Object;")
    require(profile["raw"], "<init>", "(Ljava/lang/String;" + CONT + "L" + api + ";)V")
    # DEX preserves only the erased Function1 bridge, despite JADX's typed view.
    require(profile["raw"], "invoke", "(Ljava/lang/Object;)Ljava/lang/Object;")
    require(profile["helper"], "b", "(Ljava/lang/Object;)V")
    field(profile["context"], "a", "L" + profile["context"] + ";", True)
    field(profile["suspended"], "COROUTINE_SUSPENDED", "L" + profile["suspended"] + ";", True)
    # Source intentionally obtains an existing singleton via its typed static field.
    singleton = classes.get("L" + profile["stores"] + ";")
    note("existing_store_singleton_field", singleton is not None and any(
        f.get_descriptor() == "L" + profile["stores_type"] + ";" and f.get_access_flags() & 0x8 for f in singleton.get_fields()))
    require(profile["stores_type"], "a", "()L" + MUSIC + "storeapi/stores/interfaces/AccountStoreInterface;")
    store, account = MUSIC + "storeapi/stores/AccountStore", MUSIC + "storeapi/model/Account"
    require(store, "activeAccount", "()L" + account + ";")
    require(store, "isLoggedIn", "()Z")
    require(account, "getDsid", "()J")
    require(account, "getStoreFront", "()Ljava/lang/String;")
    for name in ("markActive", "addAccount", "removeAccount"):
        require(store, name, "(L" + account + ";)V")
    require(store, "clearActive", "()V")
    require(store, "setSignedOutDsid", "(J)V")
    require(store, "loadJsonPreferenceFile", "()Z")

    require(LIB + "a", "W", "()L" + LIB + "MediaLibrary;")
    require(LIB + "a", "isReady", "()Z")
    query_method = require(LIB + "a", profile["inventory"], "(L" + q + "/g;)L" + rx + ";")
    text = code(query_method)
    note("library_query_selects_ITEMS_FROM_LIBRARY", "ITEMS_FROM_LIBRARY" in text)
    note("library_query_uses_host_operation_manager", "L" + profile["operation"] + ";.x:" in text)
    require(q + "/f$a", "<init>", "()V")
    require(q + "/f$a", "c", "(L" + q + "/g$c;)V")
    require(q + "/f$a", "a", "()L" + q + "/g;")
    require(q + "/h", profile["download_setter"], "(L" + q + "/g$a;)V")
    require(q + "/h", "h", "()L" + q + "/j;")
    field(q + "/j", "b", "L" + NATIVE + "query/params/SVQueryRange;", False)
    for owner, name in ((q + "/g$c", "MediaTypeSong"), (q + "/g$a", "Downloaded"), (q + "/g$a", "None")):
        field(owner, name, "L" + owner + ";", True)
    require(NATIVE + "query/params/SVQueryRange", "<init>", "(II)V")
    native = require(NATIVE + "library/SVMediaLibrary$SVMediaLibraryNative", "queryItemsFromLibrary",
        "(L" + NATIVE + "query/params/SVMediaLibraryQueryParams$SVMediaLibraryQueryParamsPtr;)L" + NATIVE + "svqueryresults/SVQueryResultsNative$SVMediaLibraryQueryResultsPtr;")
    note("inventory_query_is_native_read_entry", native is not None and bool(native.get_access_flags() & 0x100))
    require(NATIVE + "library/SVMediaLibrary$SVMediaLibraryNative", "reset", "()L" + NATIVE + "editLibrary/MediaErr$MediaError;")
    require(rx, "k", "(L" + profile["consumer"] + ";L" + profile["consumer"] + ";)L" + profile["disposable"] + ";")
    require(profile["consumer"], "accept", "(Ljava/lang/Object;)V")
    require(profile["disposable"], profile["dispose"], "()V", inherited=True)
    for name in ("getItemCount", "k", "l"):
        require("com/apple/android/medialibrary/results/l", name, "()I")
    require("com/apple/android/medialibrary/results/l", "g", "()Z")
    require("com/apple/android/medialibrary/results/l", "release", "()V")
    result_ptr = NATIVE + "svqueryresults/SVQueryResultsNative$SVMediaLibraryQueryResultsPtr"
    native_result = NATIVE + "svqueryresults/SVQueryResultsNative$SVMediaLibraryQueryResults"
    entity_ref = NATIVE + "svmodel/SVEntityNative$SVEntitySRef"
    entity = NATIVE + "svmodel/SVEntityNative$SVEntityNativeInstance"
    require("com/apple/android/medialibrary/results/l", "m", "()L" + result_ptr + ";")
    require(result_ptr, "get", "()L" + native_result + ";")
    require(native_result, "getItemAtIdx", "(I)L" + entity_ref + ";")
    require(entity_ref, "get", "()L" + entity + ";")
    require(entity, "persistentID", "()J")
    require(entity, "get32BitNumericProperty", "(I)I")
    require(entity, "get64BitNumericProperty", "(I)J")
    require("com/apple/android/medialibrary/results/i", "getItemAtIndex", "(I)L" + MUSIC + "model/CollectionItemView;")
    for name, signature in (("getSubscriptionStoreId", "()Ljava/lang/String;"), ("getTitle", "()Ljava/lang/String;"),
                            ("getArtistName", "()Ljava/lang/String;"), ("getCollectionName", "()Ljava/lang/String;"),
                            ("getPersistentId", "()J"), ("getContentType", "()I"), ("isDownloaded", "()Z"), ("hasCustomLyrics", "()Z"), ("isArtistUploadedContent", "()Z")):
        require(MUSIC + "model/Song", name, signature, inherited=True)
    require(MUSIC + "model/Song", "getCloudLibraryUniversalId", "()Ljava/lang/String;", inherited=True)
    cache_owner=MUSIC+"mediaapi/cache/MediaApiCache"
    cache_class=classes.get("L"+cache_owner+";")
    database=cache_class.get_superclassname() if cache_class else "Lmissing;"
    field(MUSIC+"mediaapi/repository/MediaApiRepositoryHolder", "instance", "L"+MUSIC+"mediaapi/repository/MediaApiRepository;", True)
    field(MUSIC+"mediaapi/repository/MediaApiRepositoryImpl", "cache", "L"+cache_owner+";", False)
    blocking=require(profile["db_util"], profile["db_read"], "("+database+"ZZL"+profile["function"]+";)Ljava/lang/Object;")
    blocking_code=code(blocking)
    note("room_existing_database_enforces_not_main_thread", ".assertNotMainThread:()V" in blocking_code)
    note("room_read_bridge_passes_two_boolean_arguments", "Lc4/a;.<init>:(L"+profile["function"]+";"+database+CONT+"ZZ)V" in blocking_code)
    require(profile["function"], "invoke", "(Ljava/lang/Object;)Ljava/lang/Object;")
    require("h4/a", "L0", "(Ljava/lang/String;)Lh4/c;")
    require("h4/c", "J0", "()Z")
    require("h4/c", profile["stmt_text"], "(I)Ljava/lang/String;")
    require("h4/c", profile["stmt_null"], "(I)Z")
    require("h4/c", profile["stmt_long"], "(IJ)V")
    bridge=require("c4/a", "invokeSuspend", "(Ljava/lang/Object;)Ljava/lang/Object;")
    note("room_read_bridge_uses_owned_connection", ".useConnection$room_runtime_release:" in code(bridge))
    transaction=require("c4/a$a", "invokeSuspend", "(Ljava/lang/Object;)Ljava/lang/Object;")
    note("room_transaction_bridge_has_read_deferred_branch", ".DEFERRED:" in code(transaction) and ".IMMEDIATE:" in code(transaction))
    schema=require(profile["cache_schema"], "createAllTables", "(Lh4/a;)V")
    schema_code=code(schema)
    note("cache_schema_v5_entity_columns_and_identity", "eac697c005f5bee97e6bf50de12f65db" in schema_code and "CREATE TABLE IF NOT EXISTS `cached_entity`" in schema_code and "`data` TEXT" in schema_code)
    note("cache_schema_v5_recommendation_parent_key", "CREATE TABLE IF NOT EXISTS `cached_recommendation`" in schema_code and "PRIMARY KEY(`id`, `type`, `parentId`)" in schema_code)
    converter = require(profile["converter"], "n", "(L" + MUSIC + "model/BasePlaybackItem;L" + entity_ref + ";)V")
    for name, valid in converter_facts(code(converter)).items(): note(name, valid)
    for name, signature in (("getHttpStatusCode", "()Ljava/lang/Integer;"), ("getData", "()[L" + MUSIC + "mediaapi/models/MediaEntity;"),
                            ("getErrors", "()[L" + MUSIC + "mediaapi/models/Error;")):
        require(MUSIC + "mediaapi/repository/MediaApiResponse", name, signature)
    require(MUSIC + "mediaapi/models/Error", "getStatus", "()Ljava/lang/Integer;")
    for name in ("getName", "getArtistName", "getAlbumName"):
        require(MUSIC + "mediaapi/models/internals/Attributes", name, "()Ljava/lang/String;")

    custom_methods = methods(profile["network"], profile["custom_net"])
    note("custom_network_unique_method", len(custom_methods) == 1)
    custom_code = code(custom_methods[0] if len(custom_methods) == 1 else None)
    note("custom_network_adds_catalog_prefix", '"/v1/catalog/"' in custom_code)
    note("custom_network_has_GET_literal", '"GET"' in custom_code)
    note("custom_network_calls_final_assembler", "L" + profile["assembler"] + ";.a:" in custom_code)
    raw_methods = methods(profile["raw_net"], profile["raw_method"])
    note("raw_network_unique_method", len(raw_methods) == 1)
    raw_code = code(raw_methods[0] if len(raw_methods) == 1 else None)
    note("raw_network_has_GET_literal", '"GET"' in raw_code)
    note("raw_network_calls_final_assembler", "L" + profile["assembler"] + ";.a:" in raw_code)
    # These opcode-presence facts do not replace a register/branch audit. The latter is
    # separately documented for the raw GET arguments and the custom catalog prefix.
    return dict(apk=path.name, sha256=sha, version=profile["version"], kind="STATIC_DEX_ONLY",
                runtimeProven=False, networkUsed=False, emulatorStarted=False,
                passed=sum(c["passed"] for c in checks), total=len(checks), checks=checks)

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apks", nargs="+", type=Path)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--dexdump", type=Path, default=Path("/home/canxin/Programs/Android/build-tools/34.0.0/dexdump"))
    args = parser.parse_args()
    if not args.dexdump.is_file(): parser.error("dexdump not found")
    protected = {path.resolve() for path in [*args.apks, args.dexdump]}
    if args.output.resolve() in protected: parser.error("Output must not overwrite input or tool")
    reports = [audit(path, args.dexdump) for path in args.apks]
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(dict(schema=1, runtimeLocalizationProven=False, reports=reports), ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps([dict(version=r["version"], passed=r["passed"], total=r["total"], runtimeProven=False) for r in reports]))
    return 0 if all(r["passed"] == r["total"] for r in reports) else 1

if __name__ == "__main__":
    raise SystemExit(main())
