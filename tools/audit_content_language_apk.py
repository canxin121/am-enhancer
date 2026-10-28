#!/usr/bin/env python3
"""Offline proof of the host's locale overwrite. No network, emulator, account or token access.

Only reports class/method identifiers and instruction-feature flags; never stores
Apple implementations in the repository. An unsupported APK is NOT treated as passing.
"""
from __future__ import annotations
import argparse
import hashlib
import json
import re
import subprocess
import tempfile
import zipfile
from pathlib import Path

PROFILES = {
    "6.5.2": ("Ls8/F;", "c0"),
    "6.5.3": ("Lu8/E;", "c0"),
}


def digest(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def read_method(dex: Path, tool: Path, descriptor: str, method: str) -> str:
    proc = subprocess.Popen([str(tool), "-d", str(dex)], stdout=subprocess.PIPE,
                            stderr=subprocess.DEVNULL, text=True, errors="replace")
    assert proc.stdout is not None
    owner = ""
    active = False
    lines: list[str] = []
    try:
        for line in proc.stdout:
            if "Class descriptor" in line:
                owner = line
            if active and (line.startswith("    #") or "Class descriptor" in line):
                break
            if f"'{descriptor}'" in owner and "name" in line and f"'{method}'" in line:
                active = True
            if active:
                lines.append(line)
    finally:
        proc.stdout.close()
        proc.terminate()
        try:
            proc.wait(timeout=5)
        except subprocess.TimeoutExpired:
            proc.kill()
            proc.wait(timeout=5)
    return "".join(lines)


def audit(apk: Path, aapt: Path, dexdump: Path) -> dict:
    info = subprocess.check_output([str(aapt), "dump", "badging", str(apk)],
                                   text=True, errors="replace", timeout=60)
    version_match = re.search(r"versionName='([^']+)'", info)
    package_match = re.search(r"package: name='([^']+)'", info)
    if not version_match or not package_match:
        raise ValueError(f"Cannot read package metadata for {apk.name}")
    version = version_match.group(1)
    record = {"apk": apk.name, "sha256": digest(apk), "bytes": apk.stat().st_size,
              "package": package_match.group(1), "version": version,
              "scope": "Static DEX instructions only; no runtime/server test"}
    if package_match.group(1) != "com.apple.android.music" or version not in PROFILES:
        return {**record, "result": "NOT_COVERED"}
    descriptor, method = PROFILES[version]
    with zipfile.ZipFile(apk) as archive, tempfile.TemporaryDirectory(prefix="ame-lang-audit-") as tmp:
        for name in archive.namelist():
            if not re.fullmatch(r"classes\d*\.dex", name):
                continue
            data = archive.read(name)
            if descriptor.encode() not in data:
                continue
            dex = Path(tmp) / name
            dex.write_bytes(data)
            body = read_method(dex, dexdump, descriptor, method)
            if not body:
                continue
            features = {
                "map_to_linkedhashmap_signature": "(Ljava/util/Map;)Ljava/util/LinkedHashMap;" in body,
                "reads_process_default_locale": "Ljava/util/Locale;.getDefault:" in body,
                "converts_to_language_tag": "Ljava/util/Locale;.toLanguageTag:" in body,
                "loads_l_key": bool(re.search(r'const-string[^\n]*"l"', body)),
                "writes_with_map_put": "Ljava/util/Map;.put:" in body,
                "no_contains_key_guard": "containsKey" not in body,
            }
            return {**record, "dex": name, "class": descriptor, "method": method,
                    "features": features,
                    "result": "LOCALE_OVERWRITE_CONFIRMED" if all(features.values()) else "REVIEW_REQUIRED"}
    return {**record, "result": "PROFILE_METHOD_NOT_FOUND"}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apks", type=Path, nargs="+")
    parser.add_argument("--build-tools", type=Path,
                        default=Path("/home/canxin/Programs/Android/build-tools/34.0.0"))
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    for path in [args.build_tools / "aapt", args.build_tools / "dexdump", *args.apks]:
        if not path.is_file():
            parser.error(f"Missing file: {path}")
    protected = {path.resolve() for path in [*args.apks, args.build_tools / "aapt", args.build_tools / "dexdump"]}
    if args.output and args.output.resolve() in protected:
        parser.error("Output must not overwrite an input APK or tool")
    records = [audit(path, args.build_tools / "aapt", args.build_tools / "dexdump") for path in args.apks]
    result = {"schema": 1, "networkUsed": False, "emulatorStarted": False,
              "accountAccessed": False, "runtimeLocalizationProven": False, "apks": records}
    text = json.dumps(result, ensure_ascii=False, indent=2) + "\n"
    print(text, end="")
    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(text, encoding="utf-8")
    return 0 if all(r["result"] == "LOCALE_OVERWRITE_CONFIRMED" for r in records) else 2


if __name__ == "__main__":
    raise SystemExit(main())
