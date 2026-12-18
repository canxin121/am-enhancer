#!/usr/bin/env python3
"""Generate and sign update.json for both the LSPosed module APK and the patched Apple Music APK."""
from pathlib import Path
import argparse
import base64
import hashlib
import io
import json
import os
import re
import subprocess
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[1]
REPO = "canxin121/am-enhancer"


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def read_module_build_info(apk: Path) -> dict:
    with zipfile.ZipFile(apk) as z:
        return json.loads(z.read("assets/build-info.json").decode("utf-8"))


def read_patched_build_info(apk: Path) -> dict:
    with zipfile.ZipFile(apk) as z:
        if "assets/lspatch/config.json" not in z.namelist():
            raise SystemExit(f"Patched APK missing assets/lspatch/config.json: {apk}")
        mod_bytes = z.read("assets/lspatch/modules/cn.cxits.amenhancer.apk")
    with zipfile.ZipFile(io.BytesIO(mod_bytes)) as mod:
        return json.loads(mod.read("assets/build-info.json").decode("utf-8"))


def read_badging(apk: Path) -> tuple[str, str, int]:
    sdk = os.environ.get("ANDROID_SDK_ROOT") or os.environ.get("ANDROID_HOME") or str(Path.home() / "Android/Sdk")
    bt_dir = Path(sdk) / "build-tools"
    aapt2 = sorted(bt_dir.glob("*/aapt2"))[-1]
    out = subprocess.check_output([str(aapt2), "dump", "badging", str(apk)], text=True, stderr=subprocess.DEVNULL)
    m = re.search(r"package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", out)
    if not m:
        raise SystemExit(f"Could not parse package badging for {apk}")
    return m.group(1), m.group(3), int(m.group(2))


def sign_payload(payload_bytes: bytes, keystore: Path, pass_file: Path, cert_der: Path) -> str:
    with tempfile.TemporaryDirectory() as tmpdir:
        tmp = Path(tmpdir)
        payload_path = tmp / "payload.json"
        key_pem = tmp / "key.pem"
        pub_pem = tmp / "pub.pem"
        sig_bin = tmp / "sig.bin"
        payload_path.write_bytes(payload_bytes)
        subprocess.run(
            ["openssl", "pkcs12", "-in", str(keystore), "-passin", f"file:{pass_file}",
             "-nocerts", "-nodes", "-out", str(key_pem)],
            check=True, stdout=subprocess.DEVNULL, stderr=subprocess.PIPE,
        )
        subprocess.run(
            ["openssl", "dgst", "-sha256", "-sign", str(key_pem), "-out", str(sig_bin), str(payload_path)],
            check=True,
        )
        subprocess.run(
            ["openssl", "x509", "-inform", "DER", "-in", str(cert_der), "-pubkey", "-noout"],
            check=True, stdout=pub_pem.open("wb"),
        )
        subprocess.run(
            ["openssl", "dgst", "-sha256", "-verify", str(pub_pem), "-signature", str(sig_bin), str(payload_path)],
            check=True, stdout=subprocess.DEVNULL,
        )
        return base64.b64encode(sig_bin.read_bytes()).decode("ascii")


def main() -> None:
    version = (ROOT / "VERSION").read_text().strip()
    parser = argparse.ArgumentParser()
    parser.add_argument("--tag", default=f"v{version}")
    parser.add_argument("--module-apk", type=Path, default=ROOT / "dist" / f"am-enhancer-{version}.apk")
    parser.add_argument("--patched-apk", type=Path, default=ROOT / "dist" / f"AppleMusic-7.1.0-am-enhancer-{version}.apk")
    parser.add_argument("--notes", default=f"AM Enhancer {version}：适配 Apple Music 7.1.0（1635），新增 Apple Music 7.0 风格独立更新与简介启动界面。")
    parser.add_argument("--patched-notes", default=f"Apple Music 7.1.0 免 Root 便携版（内嵌 AM Enhancer {version}），更新将直接覆盖安装新版便携包。")
    parser.add_argument("--out", type=Path, default=ROOT / "update.json")
    args = parser.parse_args()

    mod_info = read_module_build_info(args.module_apk)
    payload: dict = {
        "schema": 1,
        "available": True,
        "versionName": mod_info["versionName"],
        "versionCode": int(mod_info["versionCode"]),
        "buildEpoch": int(mod_info["buildEpoch"]),
        "buildId": mod_info["buildId"],
        "apkUrl": f"https://github.com/{REPO}/releases/download/{args.tag}/{args.module_apk.name}",
        "sha256": sha256_file(args.module_apk),
        "sizeBytes": args.module_apk.stat().st_size,
        "notes": args.notes,
    }

    if args.patched_apk and args.patched_apk.is_file():
        pkg, host_ver, host_code = read_badging(args.patched_apk)
        if pkg != "com.apple.android.music":
            raise SystemExit(f"Unexpected patched APK package: {pkg}")
        emb = read_patched_build_info(args.patched_apk)
        payload["patchedHost"] = {
            "available": True,
            "packageName": pkg,
            "hostVersionName": host_ver,
            "hostVersionCode": host_code,
            "moduleVersionName": emb["versionName"],
            "moduleVersionCode": int(emb["versionCode"]),
            "buildEpoch": int(emb["buildEpoch"]),
            "buildId": emb["buildId"],
            "apkUrl": f"https://github.com/{REPO}/releases/download/{args.tag}/{args.patched_apk.name}",
            "sha256": sha256_file(args.patched_apk),
            "sizeBytes": args.patched_apk.stat().st_size,
            "notes": args.patched_notes,
        }

    signing_dir = Path(os.environ.get("AMHIFI_SIGNING_DIR", str(Path.home() / ".config/am-enhancer/signing")))
    keystore = Path(os.environ.get("AMHIFI_KEYSTORE", str(signing_dir / "module-signing.p12")))
    pass_file = Path(os.environ.get("AMHIFI_SIGNING_PASSWORD_FILE", str(signing_dir / "keystore-password.txt")))
    cert_der = ROOT / "app/src/main/assets/update-certificate.der"

    payload_bytes = json.dumps(payload, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    sig_b64 = sign_payload(payload_bytes, keystore, pass_file, cert_der)
    envelope = {
        "schema": 1,
        "payload": base64.b64encode(payload_bytes).decode("ascii"),
        "signature": sig_b64,
    }
    args.out.write_text(json.dumps(envelope, separators=(",", ":")) + "\n", encoding="utf-8")
    print("Signed and verified:", args.out)
    print(json.dumps(payload, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
