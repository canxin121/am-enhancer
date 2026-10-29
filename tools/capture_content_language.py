#!/usr/bin/env python3
"""Read bounded AM Enhancer diagnostics from one authorized physical phone.

No settings, playback, accounts, log buffers, or app data are changed. Raw device
log segments are parsed in memory; only selected, structured diagnostic fields
are written. Run from the repository with an ignored build/ output directory.
"""
import argparse
import collections
import datetime
import hashlib
import json
import os
from pathlib import Path
import re
import shlex
import subprocess
import sys
import time


ROOT = Path(__file__).resolve().parents[1]
LOG_ROOT = "/data/user/0/cn.cxits.amenhancer/no_backup/amhifi-diagnostics"
IDENTITY_EVENTS = {
    "HOOK_LOADED", "RUNTIME_BOUND", "RUNTIME_MISMATCH", "RUNTIME_RELOAD_REQUIRED",
    "SESSION_START", "HOST_EVENTS_DROPPED", "CONFIG_REFRESH_FAILED",
}
FIELDS = set("""session revision policy_epoch display_epoch job selected_language
stage reason state action scope source outcome type field profile method cause
root_cause owner selection epoch scope_revision account_generation duration_ms
count total loaded conflicts scanned processed verified responses gaps bytes
quota attempt phase page offset limit http_status l_count query_count changed_mask
baseline_mask status_code native_selections translation_count script_count
pronunciation_count ready audited permitted current complete force wifi_only
network observed cache_hit downloaded preserved identity_match baseline_match
changed marker body eligible closed namespace_ready final_ready
translation_available script_available pronunciation_available visual_verified
offline language requested_language negotiated_language actual_language
prior_language final_language lyrics_language script_language request resource
job_ref cursor model path at origin_elapsed_ms accepted delivered suppressed
queue_dropped sink_failures event_types suppressed_by_event installed build
commit protocol process module api pid""".split())
REFS = {"request", "resource", "job_ref", "cursor", "model", "job"}
PAIRS = re.compile(r"(?:^|\s)([a-z][a-z0-9_]*)=([^\s]+)")
SAFE = re.compile(r"[A-Za-z0-9_.:/{}<>,$+\-]{1,600}\Z")
EVENT = re.compile(r"CONTENT_[A-Z0-9_]{1,48}\Z")
PATH = re.compile(
    r"unknown|/v1/me/storefront|/v1/storefronts/\{storefront\}|"
    r"/v1/(?:catalog/\{storefront\}|me/library)/"
    r"(?:songs|albums|artists|playlists|search|charts|recommendations)"
    r"(?:/\{resource\}(?:/(?:tracks|albums|artists|songs|equivalents|syllable-lyrics|lyrics))?)?"
)


def safe_detail(value):
    if not isinstance(value, str):
        return ""
    kept = []
    for key, item in PAIRS.findall(value[:8192]):
        if key not in FIELDS:
            continue
        if key in REFS and not re.fullmatch(r"[a-f0-9]{24}|none|unavailable", item):
            item = "redacted"
        elif key == "path":
            if not PATH.fullmatch(item):
                item = "redacted"
        elif not SAFE.fullmatch(item) or "://" in item or "@" in item:
            item = "redacted"
        kept.append(key + "=" + item)
        if len(kept) == 48:
            break
    return " ".join(kept)[:4096]


def selected_record(line):
    if len(line) > 16384:
        return None
    try:
        row = json.loads(line)
    except (ValueError, TypeError):
        return None
    if not isinstance(row, dict):
        return None
    event = row.get("event", "")
    if not isinstance(event, str) or (not EVENT.fullmatch(event) and event not in IDENTITY_EVENTS):
        return None
    result = {"schema": 1, "event": event, "detail": safe_detail(row.get("detail", ""))}
    for key in ("wall_ms", "elapsed_ms", "seq", "pid", "queue_dropped_total"):
        value = row.get(key)
        if type(value) is int and 0 <= value <= 2**63 - 1:
            result[key] = value
    session = row.get("session", "")
    if not isinstance(session, str) or not re.fullmatch(r"[0-9a-fA-F-]{8,64}", session):
        return None
    if "seq" not in result:
        return None
    result["session"] = session
    result["source"] = row.get("source") if row.get("source") in ("host", "module") else "unknown"
    result["level"] = row.get("level") if row.get("level") in ("I", "W", "E", "D") else "I"
    return result


class Seen:
    def __init__(self, limit=20000):
        self.keys = collections.OrderedDict()
        self.limit = limit

    def accept(self, row):
        key = (row["session"], row["seq"])
        if key in self.keys:
            return False
        self.keys[key] = None
        if len(self.keys) > self.limit:
            self.keys.popitem(last=False)
        return True


def command(args, timeout=12):
    try:
        return subprocess.run(args, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                              text=True, errors="replace", timeout=timeout)
    except subprocess.TimeoutExpired:
        return None


def physical_devices(adb):
    response = command([adb, "devices"])
    if response is None or response.returncode:
        return []
    devices = []
    for line in response.stdout.splitlines()[1:]:
        parts = line.split()
        if len(parts) == 2 and parts[1] == "device" and not parts[0].startswith("emulator-"):
            # A physical USB device must be selected. Network transports require
            # an explicit --serial selection so another phone is never assumed.
            if ":" not in parts[0]:
                devices.append(parts[0])
    return devices


def capture(args):
    output = args.output.resolve()
    if output == ROOT or ROOT not in output.parents:
        raise ValueError("Choose an ignored output directory within this repository")
    check = command(["git", "-C", str(ROOT), "check-ignore", "-q", str(output / "events.jsonl")])
    if check is None or check.returncode:
        raise ValueError("Capture output must be ignored by Git")
    output.mkdir(parents=True, exist_ok=False)
    os.chmod(output, 0o700)
    manifest = {"schema": 1, "startedUtc": datetime.datetime.now(datetime.timezone.utc).isoformat(),
                "sourceCommit": command(["git", "-C", str(ROOT), "rev-parse", "HEAD"]).stdout.strip(),
                "runtimeAcceptancePassed": False, "readOnlyPhoneOperations": True,
                "records": 0, "bytes": 0, "readFailures": 0, "timeouts": 0,
                "captures": 0, "deviceHash": None, "state": "WAITING_DEVICE", "events": {}}
    selected = args.serial
    if selected and selected.startswith("emulator-"):
        raise ValueError("This task permits a physical phone only")
    seen = Seen()
    counts = collections.Counter()
    started = time.monotonic()
    next_report = started
    read_command = shlex.join(["su", "-c", "cat " + " ".join(
        shlex.quote(LOG_ROOT + "/events-" + str(index) + ".jsonl") for index in (3, 2, 1, 0))])
    try:
        with (output / "events.jsonl").open("x", encoding="utf-8") as destination:
            os.chmod(output / "events.jsonl", 0o600)
            while True:
                if selected is None:
                    devices = physical_devices(args.adb)
                    if len(devices) > 1:
                        manifest["state"] = "MULTIPLE_PHONES_REQUIRE_SELECTION"
                        break
                    if devices:
                        selected = devices[0]
                if selected:
                    manifest["deviceHash"] = hashlib.sha256(selected.encode()).hexdigest()[:16]
                    response = command([args.adb, "-s", selected, "shell", read_command])
                    if response is None:
                        manifest["timeouts"] += 1
                        manifest["state"] = "READ_TIMEOUT"
                    elif not response.stdout:
                        manifest["readFailures"] += 1
                        manifest["state"] = "NO_DATA_OR_DEVICE_DISCONNECTED"
                    else:
                        manifest["captures"] += 1
                        manifest["state"] = "CAPTURING"
                        for line in response.stdout.splitlines():
                            row = selected_record(line)
                            if row is None or not seen.accept(row):
                                continue
                            encoded = json.dumps(row, ensure_ascii=False, separators=(",", ":")) + "\n"
                            size = len(encoded.encode())
                            if manifest["bytes"] + size > args.max_bytes:
                                manifest["state"] = "CAPTURE_LIMIT_REACHED"
                                break
                            destination.write(encoded)
                            manifest["records"] += 1
                            manifest["bytes"] += size
                            counts[row["event"]] += 1
                        destination.flush()
                manifest["events"] = dict(sorted(counts.items()))
                manifest["elapsedSeconds"] = round(time.monotonic() - started, 3)
                (output / "manifest.json").write_text(json.dumps(manifest, indent=2) + "\n")
                now = time.monotonic()
                if now >= next_report:
                    print(json.dumps({"state": manifest["state"], "records": manifest["records"],
                                      "readFailures": manifest["readFailures"], "output": str(output)}), flush=True)
                    next_report = now + 20
                if manifest["state"] == "CAPTURE_LIMIT_REACHED" or now - started >= args.seconds:
                    break
                time.sleep(min(args.interval, max(0, args.seconds - (now - started))))
    except KeyboardInterrupt:
        manifest["state"] = "STOPPED_BY_OPERATOR"
    finally:
        manifest["events"] = dict(sorted(counts.items()))
        manifest["finishedUtc"] = datetime.datetime.now(datetime.timezone.utc).isoformat()
        manifest["elapsedSeconds"] = round(time.monotonic() - started, 3)
        (output / "manifest.json").write_text(json.dumps(manifest, indent=2) + "\n")
        os.chmod(output / "manifest.json", 0o600)
    print(json.dumps(manifest, ensure_ascii=False), flush=True)
    return 0 if manifest["records"] and manifest["state"] in ("CAPTURING", "STOPPED_BY_OPERATOR") else 2


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--serial", help="Explicit authorized physical phone; never written to output")
    parser.add_argument("--seconds", type=float, default=300)
    parser.add_argument("--interval", type=float, default=5)
    parser.add_argument("--max-bytes", type=int, default=64 * 1024 * 1024)
    parser.add_argument("--output", type=Path, default=ROOT / "build/device-live" /
                        datetime.datetime.now(datetime.timezone.utc).strftime("capture-%Y%m%dT%H%M%SZ"))
    args = parser.parse_args()
    if not 0 <= args.seconds <= 3600 or not 1 <= args.interval <= 30 or not 4096 <= args.max_bytes <= 128 * 1024 * 1024:
        parser.error("Use 0–3600 seconds, a 1–30 second interval and a 4 KiB–128 MiB bound")
    try:
        return capture(args)
    except (OSError, ValueError) as error:
        print("Capture stopped: " + type(error).__name__, file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
