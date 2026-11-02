#!/usr/bin/env python3
"""Read-only, SHA-pinned DEX ABI audit for the 6.5.3 owned Top Songs rows.

Uses only Python's standard library. Reads DEX identifier/class-data tables in
memory; does not extract, disassemble, execute or export Apple implementations.
Static ABI success does not establish binding-variable semantics, runtime hook
execution, live owner identity, localization, or preservation of scroll position.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import re
import struct
import zipfile
from pathlib import Path


APK_SHA256 = "94265bb6f75c6f62e45148504af8c860d8fadeee0ff142e13e667c9069058733"
PUBLIC, PRIVATE, STATIC, FINAL, NATIVE, INTERFACE, ABSTRACT = 1, 2, 8, 16, 256, 512, 1024
NO_INDEX = 0xFFFFFFFF


class DexError(ValueError):
    pass


class DexTables:
    """Only table metadata is retained. Method code offsets are never followed."""

    def __init__(self, data):
        self.data = data
        if len(data) < 112 or not re.fullmatch(rb"dex\n0(?:35|37|38|39|40)\x00", data[:8]):
            raise DexError("UNSUPPORTED_DEX_HEADER")
        if self.u32(32) != len(data) or self.u32(36) != 112 or self.u32(40) != 0x12345678:
            raise DexError("INVALID_DEX_HEADER")
        self.strings = [self.string(self.u32(at)) for at in self.table(56, 4)]
        self.types = [self.index(self.strings, self.u32(at)) for at in self.table(64, 4)]
        self.protos = []
        for at in self.table(72, 12):
            result = self.index(self.types, self.u32(at + 4))
            parameters = self.type_list(self.u32(at + 8))
            self.protos.append("(" + "".join(parameters) + ")" + result)
        self.fields = []
        for at in self.table(80, 8):
            self.fields.append((self.index(self.types, self.u16(at)),
                                self.index(self.strings, self.u32(at + 4)),
                                self.index(self.types, self.u16(at + 2))))
        self.methods = []
        for at in self.table(88, 8):
            self.methods.append((self.index(self.types, self.u16(at)),
                                 self.index(self.strings, self.u32(at + 4)),
                                 self.index(self.protos, self.u16(at + 2))))

    def bounds(self, offset, size):
        if offset < 0 or size < 0 or offset > len(self.data) - size:
            raise DexError("DEX_OFFSET_OUT_OF_RANGE")

    def u16(self, offset):
        self.bounds(offset, 2)
        return struct.unpack_from("<H", self.data, offset)[0]

    def u32(self, offset):
        self.bounds(offset, 4)
        return struct.unpack_from("<I", self.data, offset)[0]

    def table(self, header_offset, width):
        count, offset = self.u32(header_offset), self.u32(header_offset + 4)
        if count and not offset:
            raise DexError("MISSING_DEX_TABLE")
        self.bounds(offset, count * width)
        return range(offset, offset + count * width, width)

    @staticmethod
    def index(values, index):
        if index >= len(values):
            raise DexError("DEX_INDEX_OUT_OF_RANGE")
        return values[index]

    def uleb(self, offset):
        result = 0
        for shift in range(0, 35, 7):
            self.bounds(offset, 1)
            value = self.data[offset]
            offset += 1
            if shift == 28 and value & 0xF0:
                raise DexError("INVALID_DEX_ULEB128")
            result |= (value & 127) << shift
            if not value & 128:
                return result, offset
        raise DexError("INVALID_DEX_ULEB128")

    def string(self, offset):
        _, start = self.uleb(offset)
        end = self.data.find(b"\0", start)
        if end < 0:
            raise DexError("UNTERMINATED_DEX_STRING")
        try:
            return self.data[start:end].replace(b"\xc0\x80", b"\0").decode("utf-8", "surrogatepass")
        except UnicodeDecodeError as error:
            raise DexError("INVALID_DEX_STRING") from error

    def type_list(self, offset):
        if not offset:
            return []
        count = self.u32(offset)
        self.bounds(offset + 4, count * 2)
        return [self.index(self.types, self.u16(offset + 4 + index * 2)) for index in range(count)]

    def class_data(self, owner, offset):
        fields, methods = {}, {}
        if not offset:
            return fields, methods
        counts = []
        for _ in range(4):
            count, offset = self.uleb(offset)
            counts.append(count)
        for section, count in enumerate(counts):
            is_method = section >= 2
            identifiers = self.methods if is_method else self.fields
            if count > len(identifiers):
                raise DexError("INVALID_DEX_MEMBER_COUNT")
            index = 0
            for _ in range(count):
                delta, offset = self.uleb(offset)
                access, offset = self.uleb(offset)
                index += delta
                declaring, name, signature = self.index(identifiers, index)
                if declaring != owner:
                    raise DexError("DEX_MEMBER_OWNER_MISMATCH")
                metadata = {"access": access}
                if is_method:
                    code_offset, offset = self.uleb(offset)
                    if code_offset:
                        self.bounds(code_offset, 16)
                    metadata["hasCode"] = bool(code_offset)
                elif bool(access & STATIC) != (section == 0):
                    raise DexError("DEX_FIELD_SECTION_MISMATCH")
                members = methods if is_method else fields
                key = (name, signature)
                if key in members:
                    raise DexError("DUPLICATE_DEX_MEMBER")
                members[key] = metadata
        return fields, methods

    def classes(self, member_owners):
        result = {}
        for at in self.table(96, 32):
            owner = self.index(self.types, self.u32(at))
            if owner in result:
                raise DexError("DUPLICATE_DEX_CLASS")
            superclass = self.u32(at + 8)
            fields, methods = self.class_data(owner, self.u32(at + 24)) if owner in member_owners else ({}, {})
            result[owner] = {
                "access": self.u32(at + 4),
                "superclass": None if superclass == NO_INDEX else self.index(self.types, superclass),
                "interfaces": self.type_list(self.u32(at + 12)),
                "fields": fields, "methods": methods,
            }
        return result


def desc(name):
    return "L" + name.replace(".", "/") + ";"


def contracts():
    result = []

    def cls(label, owner, parent=None, required=0, forbidden=0, implements=None):
        result.append(dict(id=label, kind="class", owner=desc(owner), required=required,
                           forbidden=forbidden, parent=desc(parent) if parent else None,
                           implements=desc(implements) if implements else None))

    def fld(label, owner, name, signature, final=False):
        result.append(dict(id=label, kind="field", owner=desc(owner), name=name, descriptor=signature,
                           required=FINAL if final else 0, forbidden=STATIC))

    def met(label, owner, name, signature, static=False, final=False, abstract=False, declared=None):
        result.append(dict(id=label, kind="method", owner=desc(owner), name=name, descriptor=signature,
                           required=PUBLIC | (STATIC if static else 0) | (FINAL if final else 0) | (ABSTRACT if abstract else 0),
                           forbidden=NATIVE | (0 if static else STATIC) | (0 if abstract else ABSTRACT),
                           concrete=not abstract, declared=desc(declared or owner)))

    music = "com.apple.android.music."
    media = music + "mediaapi.models.MediaEntity"
    relationship = music + "mediaapi.models.internals.Relationship"
    binding = "androidx.databinding.ViewDataBinding"
    epoxy = "com.airbnb.epoxy."
    profile = music + "profiles.BaseProfileEpoxyController"
    artist = music + "profiles.ArtistEpoxyController"
    page = music + "room.epoxy.PaginatedPathRoomEpoxyController"
    paged = epoxy + "paging.PagedListEpoxyController"
    recycler = "androidx.recyclerview.widget.RecyclerView"
    string = "Ljava/lang/String;"
    view = "Landroid/view/View;"
    bind_arg = desc(binding)

    cls("shared_callback_interface", epoxy + "b0", required=INTERFACE | ABSTRACT)
    cls("shared_data_binding_class", binding, required=ABSTRACT, forbidden=INTERFACE)
    fld("shared_binding_root", binding, "d", view)
    met("shared_binding_variable_dispatch", binding, "h0", "(ILjava/lang/Object;)Z", abstract=True)
    met("shared_credit_formatter", "f9.d$a", "c", "(" + desc(media) + ")" + string, static=True)
    met("shared_credit_year_formatter", "f9.d$a", "l", "(" + desc(media) + ")" + string, static=True)

    cls("carousel_exact_model", music + "e1", epoxy + "l", required=FINAL, forbidden=INTERFACE | ABSTRACT)
    cls("carousel_exact_binding", "n7.Hf", "n7.Gf", required=FINAL, forbidden=INTERFACE | ABSTRACT)
    cls("carousel_binding_properties", "n7.Gf", binding, required=ABSTRACT)
    cls("carousel_callback_identity", music + "profiles.d", required=FINAL, implements=epoxy + "b0")
    cls("carousel_current_artist_controller", artist, profile, required=FINAL)
    fld("carousel_frozen_title", music + "e1", "L", string)
    fld("carousel_frozen_credit", music + "e1", "N", string)
    fld("carousel_model_callback", music + "e1", "k", desc(epoxy + "b0"))
    fld("carousel_callback_owner", music + "profiles.d", "c", desc(media), final=True)
    fld("carousel_callback_controller", music + "profiles.d", "a", desc(profile), final=True)
    fld("carousel_callback_section", music + "profiles.d", "b", string, final=True)
    fld("carousel_binding_title_property", "n7.Gf", "h0", string)
    fld("carousel_binding_credit_property", "n7.Gf", "j0", string)
    met("carousel_current_profile_data", profile, "getCurrentData", "()" + desc(media), final=True)
    met("carousel_current_relationships", media, "getViews", "()Ljava/util/Map;", final=True)
    met("carousel_relationship_entities", relationship, "getEntities", "()[" + desc(media))
    met("carousel_full_bind", music + "e1", "J", "(" + bind_arg + ")V", final=True)
    met("carousel_differential_bind", music + "e1", "K", "(" + desc(epoxy + "w") + bind_arg + ")V", final=True)
    met("carousel_holder_unbind", music + "e1", "H", "(" + desc(epoxy + "u") + ")V", final=True)
    met("carousel_object_unbind", music + "e1", "z", "(Ljava/lang/Object;)V", final=True)
    met("carousel_execute_binding", "n7.Hf", "l", "()V", final=True)
    met("carousel_set_variable", "n7.Hf", "h0", "(ILjava/lang/Object;)Z", final=True)

    cls("paged_exact_model", music + "F0", epoxy + "l", required=FINAL, forbidden=INTERFACE | ABSTRACT)
    cls("paged_binding_properties", "n7.Vc", binding, required=ABSTRACT)
    cls("paged_wide_binding", "n7.Wc", "n7.Vc", required=FINAL, forbidden=INTERFACE | ABSTRACT)
    cls("paged_compact_binding", "n7.Xc", "n7.Vc", required=FINAL, forbidden=INTERFACE | ABSTRACT)
    cls("paged_callback_identity", "t9.u", required=FINAL, implements=epoxy + "b0")
    cls("paged_factory_identity", "t9.x", required=FINAL)
    cls("paged_current_controller", page, paged, required=FINAL)
    cls("paged_controller_parent", paged, epoxy + "r", required=ABSTRACT)
    cls("paged_current_adapter", epoxy + "s", required=FINAL)
    cls("paged_recycler_platform_parent", recycler, "android.view.ViewGroup")
    fld("paged_frozen_title", music + "F0", "y", string)
    fld("paged_frozen_credit", music + "F0", "L", string)
    fld("paged_model_callback", music + "F0", "k", desc("t9.u"))
    fld("paged_callback_owner", "t9.u", "a", desc(media), final=True)
    fld("paged_callback_factory", "t9.u", "d", desc("t9.x"), final=True)
    fld("paged_factory_song_mode", "t9.x", "h", "Z", final=True)
    fld("paged_factory_credit_mode", "t9.x", "i", "Z", final=True)
    fld("paged_controller_factory", page, "mAccumulatorFactory", desc("t9.x"), final=True)
    fld("paged_adapter_controller", epoxy + "s", "k", desc(epoxy + "r"), final=True)
    fld("paged_binding_title_property", "n7.Vc", "k0", string)
    fld("paged_binding_credit_property", "n7.Vc", "m0", string)
    fld("paged_holder_binding", epoxy + "l$a", "a", bind_arg)
    met("paged_full_bind", music + "F0", "J", "(" + bind_arg + ")V", final=True)
    met("paged_differential_bind", music + "F0", "K", "(" + desc(epoxy + "w") + bind_arg + ")V", final=True)
    met("paged_holder_unbind", music + "F0", "H", "(" + desc(epoxy + "u") + ")V", final=True)
    met("paged_object_unbind", music + "F0", "z", "(Ljava/lang/Object;)V", final=True)
    for label, owner in (("wide", "n7.Wc"), ("compact", "n7.Xc")):
        met("paged_" + label + "_execute_binding", owner, "l", "()V", final=True)
        met("paged_" + label + "_set_variable", owner, "h0", "(ILjava/lang/Object;)Z", final=True)
    met("paged_recycler_adapter", recycler, "getAdapter", "()" + desc(recycler + "$f"))
    met("paged_controller_adapter", page, "getAdapter", "()" + desc(epoxy + "s"), declared=epoxy + "r")
    met("paged_adapter_model_at", epoxy + "s", "L", "(I)" + desc(epoxy + "w"), final=True)
    met("paged_adapter_item_count", epoxy + "s", "i", "()I", final=True)
    met("paged_child_adapter_position", recycler, "M", "(" + view + ")I", static=True)
    return result


def assignable(classes, owner, ancestor):
    pending, seen = [owner], set()
    while pending:
        current = pending.pop()
        if current == ancestor:
            return True
        if current in seen:
            continue
        seen.add(current)
        definition = classes.get(current)
        if definition:
            pending.extend(definition["interfaces"])
            if definition["superclass"]:
                pending.append(definition["superclass"])
    return False


def evaluate(classes, expected):
    records = []
    for contract in expected:
        owner = contract["owner"]
        definition = classes.get(owner)
        metadata, declaring = None, None
        if contract["kind"] == "class":
            metadata, declaring = definition, owner if definition else None
        elif contract["kind"] == "field":
            metadata = definition["fields"].get((contract["name"], contract["descriptor"])) if definition else None
            declaring = owner if metadata is not None else None
        else:
            seen, candidate = set(), owner
            while candidate and candidate not in seen:
                seen.add(candidate)
                current = classes.get(candidate)
                if current is None:
                    break
                metadata = current["methods"].get((contract["name"], contract["descriptor"]))
                if metadata is not None:
                    declaring = candidate
                    break
                candidate = current["superclass"]
        facts = {"declaredSignaturePresent": metadata is not None}
        access = None if metadata is None else metadata["access"]
        facts["requiredModifiersMatch"] = access is not None and access & contract["required"] == contract["required"]
        facts["forbiddenModifiersAbsent"] = access is not None and not access & contract["forbidden"]
        if contract["kind"] == "class":
            if contract["parent"]:
                facts["directSuperclassMatches"] = bool(definition and definition["superclass"] == contract["parent"])
            if contract["implements"]:
                facts["interfaceAncestryMatches"] = bool(definition and assignable(classes, owner, contract["implements"]))
        elif contract["kind"] == "method":
            facts["declaringClassMatches"] = declaring == contract["declared"]
            if contract["concrete"]:
                facts["concreteMethodBodyPresent"] = bool(metadata and metadata["hasCode"])
        record = {"id": contract["id"], "kind": contract["kind"], "owner": owner,
                  "passed": all(facts.values()), "facts": facts,
                  "requiredAccessMask": contract["required"], "forbiddenAccessMask": contract["forbidden"],
                  "observedAccess": access}
        for key in ("name", "descriptor", "parent", "implements", "declared"):
            if contract.get(key) is not None:
                record[key] = contract[key]
        records.append(record)
    return records


def digest(path):
    result = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1 << 20), b""):
            result.update(chunk)
    return result.hexdigest()


def audit(apk):
    sha = digest(apk)
    report = {"schemaVersion": 1, "hostVersionName": "6.5.3", "hostVersionCode": 1599,
              "versionBasis": "PINNED_APK_SHA256", "apkSha256": sha,
              "reviewedApkDigestMatches": sha == APK_SHA256, "runtimeProven": False,
              "deviceAcceptance": "USER_TEST_PENDING", "networkUsed": False,
              "vendorCodeExported": False, "parser": "PYTHON_DEX_TABLES"}
    if sha != APK_SHA256:
        return {**report, "passed": False, "error": "UNREVIEWED_APK_DIGEST", "checks": 0, "contracts": []}
    expected = contracts()
    owners = {value["owner"] for value in expected}
    owners.update(value["declared"] for value in expected if value.get("declared"))
    classes, dex_hashes = {}, {}
    with zipfile.ZipFile(apk) as archive:
        entries = [name for name in archive.namelist() if re.fullmatch(r"classes(?:[2-9]|[1-9][0-9]+)?\.dex", name)]
        if not entries or len(entries) != len(set(entries)):
            raise DexError("INVALID_APK_DEX_ENTRIES")
        for name in sorted(entries, key=lambda item: 1 if item == "classes.dex" else int(item[7:-4])):
            data = archive.read(name)
            dex_hashes[name] = hashlib.sha256(data).hexdigest()
            parsed = DexTables(data).classes(owners)
            if set(classes).intersection(parsed):
                raise DexError("DUPLICATE_APK_CLASS_DEFINITIONS")
            classes.update(parsed)
    records = evaluate(classes, expected)
    return {**report, "dexSha256": dex_hashes, "checks": len(records),
            "passed": all(record["passed"] for record in records), "contracts": records,
            "scope": "Exact app-bundled reflection ABI for carousel e1 and paged F0 owned labels; no implementation bodies exported.",
            "notVerified": [
                "Android platform ViewGroup.getChildCount/getChildAt definitions are supplied by the device framework, not this APK.",
                "Meaning of binding variable IDs 420/402 and getter/setter instruction semantics.",
                "Runtime injection, live adapter/owner identity, official localization, or visible scroll-position preservation."
            ]}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path, help="Exact reviewed original 6.5.3 / 1599 APK")
    parser.add_argument("--output", type=Path, help="Optional sanitized JSON report; stdout always receives the report")
    args = parser.parse_args()
    if args.output and args.output.resolve() in {args.apk.resolve(), Path(__file__).resolve()}:
        parser.error("Output must not overwrite an input or the audit tool")
    try:
        report = audit(args.apk)
    except (OSError, ValueError, zipfile.BadZipFile, struct.error) as error:
        report = {"schemaVersion": 1, "passed": False, "runtimeProven": False,
                  "deviceAcceptance": "USER_TEST_PENDING", "networkUsed": False, "vendorCodeExported": False,
                  "error": str(error) if isinstance(error, DexError) else type(error).__name__}
    output = json.dumps(report, ensure_ascii=False, indent=2) + "\n"
    print(output, end="")
    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(output, encoding="utf-8")
    return 0 if report["passed"] else 2


if __name__ == "__main__":
    raise SystemExit(main())
