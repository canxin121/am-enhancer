#!/usr/bin/env python3
"""Bounded, read-only AM Enhancer content-language diagnostics.

Default source is tag-filtered logcat; provider reads bounded module history
through a shell-only ContentProvider call without su. Export reads an existing user-selected SAF
ZIP. Private rolling logs require explicit --source private and an already
authorized su policy. Denial stops immediately; no privilege fallback is used.
Raw phone output is parsed in memory, never saved. The events file and bounded
manifest are private, Git-ignored artifacts. Collection is not runtime acceptance.
"""
import argparse
import collections
import datetime
import hashlib
import hmac
import io
import json
import os
from pathlib import Path
import re
import selectors
import shlex
import stat
import subprocess
import sys
import time
import zipfile
import zlib

ROOT = Path(__file__).resolve().parents[1]
LOG_ROOT = "/data/user/0/cn.cxits.amenhancer/no_backup/amhifi-diagnostics"
MAX_LINE = 16384
MAX_MANIFEST = 65536
READ_LIMIT = 8 * 1024 * 1024
TOTAL_LIMIT = 64 * 1024 * 1024
ZIP_FILE_LIMIT = 4 * 1024 * 1024
ZIP_TOTAL_LIMIT = 2 * 1024 * 1024
IDENTITY_EVENTS = {
    "HOOK_LOADED", "RUNTIME_BOUND", "RUNTIME_MISMATCH", "RUNTIME_RELOAD_REQUIRED",
    "SESSION_START", "HOST_EVENTS_DROPPED", "CONFIG_REFRESH_FAILED",
}
EVENT = re.compile(r"CONTENT_[A-Z0-9_]{1,48}\Z")
PAIRS = re.compile(r"(?:^|\s)([a-z][a-z0-9_]*)=([^\s]+)")
REFS = {"request", "resource", "job_ref", "cursor", "model", "job"}
TOKENS = set("""stage reason state action scope source outcome type field profile
method cause root_cause owner selection""".split())
NUMBERS = set("""revision policy_epoch display_epoch epoch scope_revision
account_generation duration_ms count total loaded conflicts scanned processed
verified responses gaps failed lyric_failed metadata_failed pending queued coalesced rejected bytes quota attempt phase page offset limit http_status
l_count query_count changed_mask baseline_mask status_code native_selections
translation_count script_count pronunciation_count origin_elapsed_ms accepted
delivered suppressed queue_dropped sink_failures event_types seen queued
critical_seen critical_accepted critical_delivered critical_suppressed
critical_queue_dropped critical_sink_failures critical_queued protocol api pid""".split())
FLAGS = set("""ready audited permitted current complete force wifi_only network
network_required network_allowed observed cache_hit downloaded preserved
identity_match baseline_match changed marker body eligible closed namespace_ready
final_ready translation_available script_available pronunciation_available
visual_verified server_verified offline""".split())
LANGUAGES = set("""language selected_language requested_language negotiated_language
actual_language prior_language final_language lyrics_language script_language""".split())
LANGUAGE_MARKERS = {"original", "unknown", "absent", "unspecified", "unavailable",
                    "invalid", "redacted", "lyrics-only"}
BUILD_FIELDS = {"installed", "build", "commit"}
CLASSES = {"cause_class", "root_cause_class"}
STOREFRONTS = {"source_storefront", "display_storefront", "actual_storefront"}
# Exact cumulative host observations. source_requests is the existing legacy
# source counter; shared_transport_peak counts retained host continuations shared
# by visible and automatic maintenance reads, not HTTP sockets. Historical
# foreground_transport_* fields remain aliases. A process/build change starts a
# different measurement.
PERFORMANCE_NUMBERS = set("""snapshot_seq sample_start_ms sample_end_ms
revision_end policy_epoch_end display_epoch_end projection_hits loaded_records
visible_running visible_lanes visible_queued visible_fetches visible_activations
visible_failures visible_host_waits auto_library_active auto_library_scanned auto_library_pages auto_library_fetches auto_library_cache_hits auto_library_aliases auto_library_activations auto_library_failures auto_library_host_waits source_archive_association_hits source_archive_representative_hits source_archive_misses source_archive_revision_rejects source_archive_row_rejects source_archive_writes source_archive_read_failures source_archive_write_failures native_revision_probes visible_lyrics_queued visible_lyrics_fetches visible_lyrics_failures
cache_bytes cache_quota cache_snapshot_hits cache_snapshot_fallbacks cache_snapshot_builds cache_restore_ms source_requests name_cache_hits foreground_transport_leases
foreground_transport_peak foreground_transport_limit shared_transport_leases shared_transport_peak shared_transport_limit visible_resource_limit
source_captures source_pages capability_responses inventory_validation_pages
native_inventory_validations baseline_probes baseline_incomplete inventory_reclaimed_directories
http_created http_enqueued http_queued http_created_pending http_started http_completed http_active http_peak http_async_started http_sync_started
http_tracking_dropped http_hook_errors http_pool_size http_client_pools http_route_count
http_route_failures""".split())
PERFORMANCE_FLAGS = set("""storage_available storage_warning runtime_error
library_reset_pending reset_persistence_failed api_captured account_observer_ready
scope_unchanged http_ready http_pool_ready auto_library_running auto_library_complete auto_library_waiting_host auto_library_waiting_foreground""".split())
FIELDS = TOKENS | NUMBERS | FLAGS | LANGUAGES | REFS | BUILD_FIELDS | CLASSES | STOREFRONTS | PERFORMANCE_NUMBERS | PERFORMANCE_FLAGS | {
    "session", "path", "at", "process", "module", "suppressed_by_event", "counters"}
PATH = re.compile(
    r"unknown|/v1/me/storefront|/v1/storefronts/\{storefront\}|"
    r"/v1/(?:catalog/\{storefront\}|me/library)/"
    r"(?:songs|albums|artists|playlists|search|charts|recommendations)"
    r"(?:/\{resource\}(?:/(?:tracks|albums|artists|songs|equivalents|syllable-lyrics|lyrics))?)?|"
    r"/v1/editorial/\{storefront\}/(?:groupings(?:/\{resource\})?|editorial-items|"
    r"(?:rooms|multirooms|multiplex)/\{resource\})")
HEX = re.compile(r"[a-f0-9]{40}|[a-f0-9]{64}")
BROKER_SESSION = re.compile(r"[a-fA-F0-9-]{8,64}\Z")
# Fixed fields in unauthenticated exports can still contain credential-shaped
# values. Match at least the project's staged PAT/private-key patterns, plus
# common bearer/JWT/service tokens. Never emit a matched fragment.
SECRET_VALUE = re.compile(
    r"(?:gh[pousr]_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{30,}|"
    r"eyJ[A-Za-z0-9_-]*\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+|"
    r"sk-(?:proj-)?[A-Za-z0-9_-]{16,}|(?:sk|rk)_(?:live|test)_[A-Za-z0-9]{12,}|"
    r"xox[baprs]-[A-Za-z0-9-]{10,}|AIza[A-Za-z0-9_-]{25,}|"
    r"(?:AKIA|ASIA)[A-Z0-9]{16}|MII[A-Za-z0-9+/=]{40,}|"
    r"-{3,}BEGIN|(?:^|[^A-Za-z])Bearer(?:$|[._:-]))",
    re.IGNORECASE)
LOGCAT = re.compile(
    r"(?P<stamp>\d{2}-\d{2} \d{2}:\d{2}:\d{2}\.\d{3,6})\s+"
    r"(?P<pid>\d{1,10})\s+(?P<tid>\d{1,10})\s+(?P<level>[IWEF])\s+"
    r"AMEnhancer\s*: event=(?P<event>[A-Z0-9_]{1,64})(?: (?P<detail>[^\r\n]*))?\Z")
ZIP_LIMITS = {
    "summary.txt": 32768, "environment.json": 16384, "state.json": 262144,
    "first_error.json": 16384, "README.txt": 8192, "manifest.json": 32768,
    **{"events/events-%d.jsonl" % i: 256 * 1024 + 16384 for i in range(4)},
}


class CaptureError(Exception):
    def __init__(self, code):
        self.code = code
        super().__init__(code)


class Privacy:
    """Collector key is never persisted; collector refs differ across captures."""
    def __init__(self, key=None):
        self._key = os.urandom(32) if key is None else key
        self.capture_id = os.urandom(12).hex()

    def ref(self, kind, value):
        material = kind.encode("ascii") + b"\0" + value.encode("utf-8", "replace")
        return hmac.new(self._key, material, hashlib.sha256).hexdigest()[:24]


def integer(value, minimum=0):
    return type(value) is int and minimum <= value <= 2**63 - 1


def build_value(value):
    return isinstance(value, str) and (HEX.fullmatch(value) is not None or
                                      value in ("unknown", "legacy-unidentified"))


def language(value, multiple=False):
    values = value.split(",") if multiple else [value]
    return 1 <= len(values) <= 8 and all(
        part in LANGUAGE_MARKERS or
        (len(part) <= 48 and re.fullmatch(r"[A-Za-z]{2,8}(?:-[A-Za-z0-9]{1,8}){0,5}", part))
        for part in values)


def safe_detail(value, event=""):
    if not isinstance(value, str):
        return ""
    if event == "HOST_EVENTS_DROPPED":
        dropped = re.fullmatch(r"(?:origin_elapsed_ms=-?[0-9]+ )?bounded host queue dropped ([0-9]{1,20}) events", value)
        if dropped:
            value += " queue_dropped=" + dropped[1]
    bounded = value[:8192]
    if len(value) > 8192 and bounded and not bounded[-1].isspace():
        bounded = re.sub(r"\S+\Z", "", bounded)
    kept, used, size = [], set(), 0
    for key, item in PAIRS.findall(bounded):
        if key not in FIELDS or key in used:
            continue
        if key in (PERFORMANCE_NUMBERS | PERFORMANCE_FLAGS) and event != "CONTENT_PERFORMANCE_SNAPSHOT":
            continue
        used.add(key)
        valid = False
        if key in REFS:
            valid = re.fullmatch(r"[a-f0-9]{24}|none|unavailable|redacted", item) is not None
        elif key in BUILD_FIELDS or (key == "loaded" and event in IDENTITY_EVENTS):
            valid = build_value(item)
        elif key in NUMBERS or key in PERFORMANCE_NUMBERS:
            valid = re.fullmatch(r"-?[0-9]{1,20}", item) is not None and -2**63 <= int(item) <= 2**63 - 1
        elif key in FLAGS or key in PERFORMANCE_FLAGS:
            valid = item in ("true", "false")
        elif key in LANGUAGES:
            valid = language(item, key in ("lyrics_language", "script_language"))
        elif key in STOREFRONTS:
            valid = item == "unavailable" or re.fullmatch(r"[a-z]{2}", item) is not None
        elif key in CLASSES:
            valid = (len(item) <= 160 and re.fullmatch(
                r"[A-Za-z_$][A-Za-z0-9_$]*(?:\.[A-Za-z_$][A-Za-z0-9_$]*){0,15}", item) is not None)
        elif key in TOKENS:
            valid = re.fullmatch(r"[A-Za-z0-9_.-]{1,96}", item) is not None
        elif key == "session":
            valid = re.fullmatch(r"[a-f0-9]{16,64}", item) is not None
        elif key == "path":
            valid = PATH.fullmatch(item) is not None
        elif key == "at":
            valid = len(item) <= 600 and re.fullmatch(r"[A-Za-z0-9_.$:<>-]+", item) is not None
        elif key == "process":
            valid = (re.fullmatch(r"[0-9]{1,10}", item) is not None or
                     re.fullmatch(r"com\.apple\.android\.music(?::[A-Za-z0-9_.-]{1,64})?", item) is not None)
        elif key == "module":
            valid = re.fullmatch(r"[0-9]{1,4}(?:\.[0-9]{1,4}){1,3}", item) is not None
        elif key == "counters":
            valid = item == "process_total"
        elif key == "suppressed_by_event":
            valid = (len(item) <= 1800 and len(item.split(",")) <= 96 and all(
                re.fullmatch(r"CONTENT_[A-Z0-9_]{1,48}:[0-9]{1,20}", part)
                for part in item.split(",")))
        pair = key + "=" + (item if valid and not SECRET_VALUE.search(item) else "redacted")
        if size + len(pair) + bool(kept) > 4096:
            break
        kept.append(pair)
        size += len(pair) + bool(len(kept) > 1)
        if len(kept) == (112 if event == "CONTENT_PERFORMANCE_SNAPSHOT" else 64):
            break
    return " ".join(kept)


def strict_json(value):
    def unique(pairs):
        result = {}
        for key, item in pairs:
            if key in result:
                raise ValueError("duplicate JSON member")
            result[key] = item
        return result
    return json.loads(value, object_pairs_hook=unique,
                      parse_constant=lambda _: (_ for _ in ()).throw(ValueError("nonfinite JSON")))


def accepted_event(event):
    return isinstance(event, str) and (EVENT.fullmatch(event) is not None or event in IDENTITY_EVENTS)


def selected_record(line, source="private", privacy=None):
    if not isinstance(line, str) or len(line.encode("utf-8", "replace")) > MAX_LINE:
        return None
    try:
        row = strict_json(line)
    except (ValueError, TypeError, RecursionError):
        return None
    if not isinstance(row, dict) or not accepted_event(row.get("event")):
        return None
    session = row.get("session", "")
    if not isinstance(session, str) or not BROKER_SESSION.fullmatch(session) or not integer(row.get("seq")):
        return None
    result = {"schema": 2, "capture_source": source, "event": row["event"],
              "detail": safe_detail(row.get("detail", ""), row["event"]),
              "session": privacy.ref("broker-session", session) if privacy else session}
    for key in ("wall_ms", "elapsed_ms", "seq", "pid", "queue_dropped_total"):
        if integer(row.get(key)):
            result[key] = row[key]
    result["source"] = row.get("source") if row.get("source") in ("host", "module") else "unknown"
    result["level"] = row.get("level") if row.get("level") in ("I", "W", "E", "D") else "I"
    return result


def selected_logcat(line, privacy):
    if not isinstance(line, str) or len(line.encode("utf-8", "replace")) > MAX_LINE:
        return None
    match = LOGCAT.fullmatch(line.rstrip("\r"))
    if not match or not accepted_event(match["event"]):
        return None
    try:
        datetime.datetime.strptime("2000-" + match["stamp"], "%Y-%m-%d %H:%M:%S.%f")
    except ValueError:
        return None
    pid, tid = int(match["pid"]), int(match["tid"])
    if not (0 < pid < 2**31 and 0 < tid < 2**31):
        return None
    row = {"schema": 2, "capture_source": "logcat", "source": "unknown",
           "event": match["event"], "detail": safe_detail(match["detail"] or "", match["event"]),
           "log_time": match["stamp"], "pid": pid, "tid": tid, "level": match["level"]}
    return row, privacy.ref("logcat-frame", line)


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


class LogcatOverlap:
    """Ordered snapshot overlap preserves repeated identical frames in one read.

    logcat lacks a device sequence. Identical entire windows cannot prove whether
    new indistinguishable frames replaced old ones; report that ambiguity.
    """
    def __init__(self, limit=1200):
        self.previous = []
        self.limit = limit
        self.discontinuities = self.ambiguous = self.duplicates = 0

    def accept(self, frames):
        if len(frames) > self.limit:
            raise CaptureError("INPUT_RECORD_LIMIT")
        keys = [key for _, key in frames]
        if not keys:
            self.previous = []
            return []
        if keys == self.previous:
            self.ambiguous += 1
        # KMP: longest prefix of the new window matching a suffix of the old one.
        combined = keys + [None] + self.previous
        prefix = [0] * len(combined)
        for i in range(1, len(combined)):
            j = prefix[i - 1]
            while j and combined[i] != combined[j]:
                j = prefix[j - 1]
            if combined[i] == combined[j]:
                j += 1
            prefix[i] = j
        overlap = min(prefix[-1], len(keys), len(self.previous))
        if self.previous and not overlap:
            self.discontinuities += 1
        self.duplicates += overlap
        self.previous = keys
        return [row for row, _ in frames[overlap:]]


class Result:
    def __init__(self, code=0, stdout=b"", stderr=b"", error="", read_bytes=None):
        self.code, self.stdout, self.stderr, self.error = code, stdout, stderr, error
        self.read_bytes = len(stdout) + len(stderr) if read_bytes is None else read_bytes


def command(args, timeout=12, max_bytes=READ_LIMIT):
    """Bound both pipes during reading; do not buffer unlimited communicate()."""
    process = None
    streams = [bytearray(), bytearray()]
    total, error = 0, ""
    deadline = time.monotonic() + timeout
    try:
        process = subprocess.Popen(args, stdout=subprocess.PIPE, stderr=subprocess.PIPE, bufsize=0)
        with selectors.DefaultSelector() as selector:
            selector.register(process.stdout, selectors.EVENT_READ, 0)
            selector.register(process.stderr, selectors.EVENT_READ, 1)
            while selector.get_map():
                remaining = deadline - time.monotonic()
                if remaining <= 0:
                    error = "TIMEOUT"
                    break
                ready = selector.select(remaining)
                if not ready:
                    error = "TIMEOUT"
                    break
                for key, _ in ready:
                    chunk = os.read(key.fileobj.fileno(), min(65536, max_bytes - total + 1))
                    if not chunk:
                        selector.unregister(key.fileobj)
                        continue
                    allowed = max(0, max_bytes - total)
                    streams[key.data].extend(chunk[:allowed])
                    total += len(chunk)
                    if total > max_bytes:
                        error = "INPUT_LIMIT"
                        break
                if error:
                    break
        if not error:
            try:
                process.wait(timeout=max(0.001, deadline - time.monotonic()))
            except subprocess.TimeoutExpired:
                error = "TIMEOUT"
    except OSError:
        error = "START_FAILED"
    finally:
        if process is not None:
            if process.poll() is None:
                process.kill()
                try:
                    process.wait(timeout=2)
                except subprocess.TimeoutExpired:
                    pass
            for stream in (process.stdout, process.stderr):
                if stream is not None:
                    stream.close()
    return Result(None if process is None else process.returncode, bytes(streams[0]),
                  bytes(streams[1]), error, total)


def failure_state(response, source):
    if response.error:
        return {"TIMEOUT": "READ_TIMEOUT", "INPUT_LIMIT": "INPUT_LIMIT_REACHED",
                "START_FAILED": "COMMAND_UNAVAILABLE"}.get(response.error, "READ_FAILED")
    # Successful log payload is data, not a transport error. A legitimate event
    # may itself describe a denied host operation.
    stdout = response.stdout[:4096].strip().lower()
    text = response.stderr.lower()
    if response.code or re.fullmatch(
            rb"(?:su:\s*)?(?:permission denied|access denied|not permitted|not allowed|"
            rb"superuser request denied|root access is disabled)[^\r\n]*", stdout):
        text += b"\n" + stdout
    denied = any(marker in text for marker in (
        b"permission denied", b"access denied", b"not permitted", b"not allowed",
        b"superuser request denied", b"root access is disabled"))
    if denied:
        return "PRIVATE_ACCESS_DENIED" if source == "private" else "PROVIDER_ACCESS_DENIED" if source == "provider" else "LOGCAT_ACCESS_DENIED"
    if response.code:
        if any(marker in text for marker in (b"device offline", b"device not found",
                                            b"no devices", b"device disconnected")):
            return "DEVICE_DISCONNECTED"
        if b"unauthorized" in text:
            return "DEVICE_UNAUTHORIZED"
        if source == "private" and response.code == 44:
            return "PRIVATE_LOGS_NOT_CREATED"
        return "PRIVATE_READ_FAILED" if source == "private" else "PROVIDER_READ_FAILED" if source == "provider" else "LOGCAT_READ_FAILED"
    if source == "private" and stdout and not stdout.startswith(b"{"):
        return "PRIVATE_INVALID_OUTPUT"
    if source == "provider":
        payload = response.stdout.decode("utf-8", "replace")
        if "AM_ENHANCER_CONTENT_BEGIN\n" not in payload:
            if "SecurityException" in payload or "Permission Denial" in payload:
                return "PROVIDER_ACCESS_DENIED"
            return "PROVIDER_PROTOCOL_UNAVAILABLE"
    return ""


def physical_devices(adb):
    response = command([adb, "devices"], max_bytes=65536)
    failed = failure_state(response, "logcat")
    if failed:
        return [], failed
    devices, unauthorized = [], False
    for line in response.stdout.decode("utf-8", "replace").splitlines()[1:]:
        parts = line.split()
        if len(parts) != 2:
            continue
        unauthorized |= parts[1] == "unauthorized"
        if (parts[1] == "device" and ":" not in parts[0] and
                not parts[0].startswith("emulator-") and valid_serial(parts[0])):
            devices.append(parts[0])
    return devices, "DEVICE_UNAUTHORIZED" if unauthorized and not devices else ""


def valid_serial(value):
    return re.fullmatch(r"[A-Za-z0-9_.:-]{1,128}", value or "") is not None and not value.startswith("emulator-")


def provider_lines(payload):
    """Unwrap only our bounded protocol. Never save provider errors or raw bundles."""
    begin, end = "AM_ENHANCER_CONTENT_BEGIN\n", "\nAM_ENHANCER_CONTENT_END"
    if payload.count(begin) != 1 or payload.count(end) != 1:
        raise CaptureError("PROVIDER_PROTOCOL_UNAVAILABLE")
    first = payload.index(begin) + len(begin)
    last = payload.index(end, first - 1)
    if last < first - 1 or last - first > 192 * 1024:
        raise CaptureError("PROVIDER_INVALID_OUTPUT")
    return payload[first:last].splitlines()


def device_command(args, serial):
    if args.source == "provider":
        return [args.adb, "-s", serial, "shell", "content", "call", "--uri",
                "content://cn.cxits.amenhancer.config/control", "--method", "contentDiagnostics"]
    if args.source == "logcat":
        return [args.adb, "-s", serial, "logcat", "-d", "-t", "1200", "-v",
                "threadtime", "-s", "AMEnhancer:I", "*:S"]
    if args.source != "private":
        raise CaptureError("INVALID_SOURCE")
    files = " ".join(shlex.quote(LOG_ROOT + "/events-%d.jsonl" % i) for i in (3, 2, 1, 0))
    script = ("[ -d " + shlex.quote(LOG_ROOT) + " ] || exit 44; for f in " + files +
              '; do if [ -f "$f" ]; then cat "$f" || exit $?; fi; done')
    return [args.adb, "-s", serial, "shell", shlex.join(["su", "-c", script])]


def identity_metadata(environment, state):
    output = {"environment": {}, "runtime": {}}
    if isinstance(environment, dict):
        for key in ("module_build_id", "module_source_commit"):
            if build_value(environment.get(key)):
                output["environment"][key] = environment[key]
        for key in ("runtime_protocol", "module_version_code", "android_api"):
            if integer(environment.get(key)):
                output["environment"][key] = environment[key]
    runtime = state.get("runtime") if isinstance(state, dict) else None
    if not isinstance(runtime, dict):
        return output
    for key in ("installedBuildId", "installedCommit", "installedApkSha256"):
        if build_value(runtime.get(key)):
            output["runtime"][key] = runtime[key]
    if integer(runtime.get("protocol")):
        output["runtime"]["protocol"] = runtime["protocol"]
    output["runtime"]["hosts"] = []
    peers = runtime.get("hosts", [])
    if not isinstance(peers, list) or len(peers) > 8:
        raise CaptureError("EXPORT_IDENTITY_INVALID")
    for peer in peers:
        if not isinstance(peer, dict):
            continue
        kept = {}
        for key in ("buildId", "commit"):
            if build_value(peer.get(key)):
                kept[key] = peer[key]
        for key in ("pid", "protocol", "seenElapsedMs"):
            if integer(peer.get(key)):
                kept[key] = peer[key]
        if type(peer.get("matchesInstalled")) is bool:
            kept["matchesInstalledReported"] = peer["matchesInstalled"]
        if kept:
            output["runtime"]["hosts"].append(kept)
    return output


def read_export(path, privacy, max_bytes=READ_LIMIT):
    """Only fixed SAF members, no extraction, bounded decompression, checked hashes."""
    fd = None
    try:
        fd = os.open(path, os.O_RDONLY | getattr(os, "O_NOFOLLOW", 0) | getattr(os, "O_NONBLOCK", 0))
        info = os.fstat(fd)
        if not stat.S_ISREG(info.st_mode):
            raise CaptureError("EXPORT_NOT_REGULAR_FILE")
        if info.st_size > min(ZIP_FILE_LIMIT, max_bytes):
            raise CaptureError("INPUT_LIMIT_REACHED")
        with os.fdopen(fd, "rb") as source:
            fd = None
            archive_limit = min(ZIP_FILE_LIMIT, max_bytes)
            archive_bytes = source.read(archive_limit + 1)
            if len(archive_bytes) > archive_limit:
                raise CaptureError("INPUT_LIMIT_REACHED")
            with zipfile.ZipFile(io.BytesIO(archive_bytes)) as archive:
                infos = archive.infolist()
                if len(infos) > len(ZIP_LIMITS):
                    raise CaptureError("ZIP_MEMBER_REJECTED")
                names, total = set(), 0
                for entry in infos:
                    mode = stat.S_IFMT(entry.external_attr >> 16)
                    if (entry.filename not in ZIP_LIMITS or entry.filename in names or
                            entry.is_dir() or mode not in (0, stat.S_IFREG) or entry.flag_bits & 1 or
                            entry.compress_type not in (zipfile.ZIP_STORED, zipfile.ZIP_DEFLATED)):
                        raise CaptureError("ZIP_MEMBER_REJECTED")
                    names.add(entry.filename)
                    if not 0 <= entry.file_size <= ZIP_LIMITS[entry.filename]:
                        raise CaptureError("ZIP_MEMBER_LIMIT")
                    total += entry.file_size
                if total > min(ZIP_TOTAL_LIMIT, max_bytes - len(archive_bytes)):
                    raise CaptureError("INPUT_LIMIT_REACHED")
                if not {"manifest.json", "state.json", "environment.json"}.issubset(names):
                    raise CaptureError("EXPORT_MANIFEST_INVALID")
                data = {}
                for entry in infos:
                    with archive.open(entry) as member:
                        content = member.read(ZIP_LIMITS[entry.filename] + 1)
                    if len(content) != entry.file_size or len(content) > ZIP_LIMITS[entry.filename]:
                        raise CaptureError("ZIP_MEMBER_LIMIT")
                    data[entry.filename] = content
        manifest = strict_json(data["manifest.json"])
        if not isinstance(manifest, dict) or manifest.get("schema") != 1 or type(manifest.get("schema")) is not int:
            raise CaptureError("EXPORT_MANIFEST_INVALID")
        declared = manifest.get("entries")
        if not isinstance(declared, list) or len(declared) != len(names) - 1:
            raise CaptureError("EXPORT_MANIFEST_INVALID")
        checked = set()
        for item in declared:
            if not isinstance(item, dict):
                raise CaptureError("EXPORT_MANIFEST_INVALID")
            name = item.get("name")
            if not isinstance(name, str) or name == "manifest.json" or name not in data or name in checked:
                raise CaptureError("EXPORT_MANIFEST_INVALID")
            checked.add(name)
            if (not integer(item.get("bytes")) or item["bytes"] != len(data[name]) or
                    not isinstance(item.get("sha256"), str) or
                    not re.fullmatch(r"[a-f0-9]{64}", item["sha256"]) or
                    not hmac.compare_digest(item["sha256"], hashlib.sha256(data[name]).hexdigest())):
                raise CaptureError("EXPORT_INTEGRITY_FAILED")
        metadata = identity_metadata(strict_json(data["environment.json"]), strict_json(data["state.json"]))
        metadata["archiveIntegrityVerified"] = True
        metadata["archiveAuthenticityVerified"] = False
        metadata["archiveBytes"] = len(archive_bytes)
        metadata["decompressedBytes"] = total
        metadata["inputBytes"] = len(archive_bytes) + total
        metadata["archiveRef"] = privacy.ref("export", manifest.get("export_id", "")
                                             if isinstance(manifest.get("export_id"), str) else "")
        rows = []
        for i in (3, 2, 1, 0):
            for line in data.get("events/events-%d.jsonl" % i, b"").decode("utf-8", "replace").splitlines():
                row = selected_record(line, "export", privacy)
                if row is not None:
                    rows.append(row)
        return rows, metadata
    except CaptureError:
        raise
    except (OSError, ValueError, TypeError, zipfile.BadZipFile, RuntimeError, RecursionError, EOFError, zlib.error):
        raise CaptureError("EXPORT_INVALID") from None
    finally:
        if fd is not None:
            os.close(fd)


def secure_open(path):
    return os.fdopen(os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600), "w", encoding="utf-8")


def write_manifest(output, manifest):
    data = json.dumps(manifest, ensure_ascii=False, sort_keys=True, indent=2) + "\n"
    if len(data.encode()) > MAX_MANIFEST:
        raise CaptureError("MANIFEST_LIMIT_REACHED")
    temp = output / "manifest.tmp"
    with secure_open(temp) as file:
        file.write(data)
    os.replace(temp, output / "manifest.json")


class Destination:
    def __init__(self, file, manifest, max_bytes):
        self.file, self.manifest, self.max_bytes = file, manifest, max_bytes
        self.counts = collections.Counter()

    def write(self, row):
        row = dict(row)
        row["capture_seq"] = self.manifest["records"] + 1
        encoded = json.dumps(row, ensure_ascii=False, separators=(",", ":")) + "\n"
        size = len(encoded.encode())
        if self.manifest["bytes"] + size > self.max_bytes:
            raise CaptureError("CAPTURE_LIMIT_REACHED")
        self.file.write(encoded)
        self.manifest["records"] += 1
        self.manifest["bytes"] += size
        event = row["event"] if row["event"] in self.counts or len(self.counts) < 128 else "OTHER_SELECTED"
        self.counts[event] += 1
        self.manifest["events"] = dict(sorted(self.counts.items()))


def prepare_output(args):
    output = args.output.resolve()
    if output == ROOT or ROOT not in output.parents:
        raise CaptureError("OUTPUT_MUST_BE_WITHIN_REPOSITORY")
    check = command(["git", "-C", str(ROOT), "check-ignore", "-q", str(output / "events.jsonl")], max_bytes=4096)
    if check.error or check.code:
        raise CaptureError("OUTPUT_MUST_BE_GIT_IGNORED")
    commit = command(["git", "-C", str(ROOT), "rev-parse", "HEAD"], max_bytes=4096)
    value = commit.stdout.decode("ascii", "replace").strip()
    output.mkdir(mode=0o700, parents=True, exist_ok=False)
    os.chmod(output, 0o700)
    return output, value if not commit.error and commit.code == 0 and HEX.fullmatch(value) else "unknown"


def capture(args):
    output, commit = prepare_output(args)
    privacy, seen, overlap = Privacy(), Seen(), LogcatOverlap()
    start = time.monotonic()
    manifest = {"schema": 2, "captureId": privacy.capture_id, "captureSource": args.source,
                "startedUtc": datetime.datetime.now(datetime.timezone.utc).isoformat(),
                "sourceCommit": commit, "runtimeAcceptancePassed": False,
                "readOnlyPhoneOperations": True, "records": 0, "bytes": 0, "inputBytes": 0,
                "maxEventsBytes": args.max_bytes, "maxManifestBytes": MAX_MANIFEST,
                "maxReadBytes": args.max_input_bytes, "maxTotalInputBytes": args.max_total_input_bytes,
                "readFailures": 0, "timeouts": 0, "captures": 0, "emptyReads": 0, "deviceRef": None,
                "hashScope": "collector device/broker-session/frame HMAC refs are capture-local; key not persisted",
                "traceReferenceScope": "source-process pseudonyms preserved; may correlate captures of that injected process",
                "state": "STARTING", "events": {}, "duplicateRecords": 0}
    selected, next_report = args.serial, start
    if args.source == "logcat":
        manifest["deduplication"] = "ordered snapshot overlap; no device sequence"
    try:
        with secure_open(output / "events.jsonl") as file:
            destination = Destination(file, manifest, args.max_bytes)
            if args.source == "export":
                rows, metadata = read_export(args.input, privacy, min(args.max_input_bytes, args.max_total_input_bytes))
                manifest["inputBytes"] = metadata.pop("inputBytes")
                manifest["export"] = metadata
                manifest["captures"] = 1
                for row in rows:
                    if seen.accept(row):
                        destination.write(row)
                    else:
                        manifest["duplicateRecords"] += 1
                manifest["state"] = "EXPORTED" if rows else "NO_MATCHING_EVENTS"
            else:
                while True:
                    if selected is None:
                        devices, error = physical_devices(args.adb)
                        if error:
                            raise CaptureError(error)
                        if len(devices) > 1:
                            raise CaptureError("MULTIPLE_PHONES_REQUIRE_SELECTION")
                        if devices:
                            selected = devices[0]
                    if selected is None:
                        manifest["state"] = "WAITING_DEVICE"
                    else:
                        manifest["deviceRef"] = privacy.ref("device", selected)
                        remaining = args.max_total_input_bytes - manifest["inputBytes"]
                        if remaining <= 0:
                            raise CaptureError("INPUT_LIMIT_REACHED")
                        response = command(device_command(args, selected),
                                           max_bytes=min(args.max_input_bytes, remaining))
                        manifest["inputBytes"] += response.read_bytes
                        error = failure_state(response, args.source)
                        if error:
                            manifest["readFailures"] += 1
                            manifest["timeouts"] += int(error == "READ_TIMEOUT")
                            # In particular, private denial/nonzero status is terminal.
                            raise CaptureError(error)
                        manifest["captures"] += 1
                        payload = response.stdout.decode("utf-8", "replace")
                        lines = provider_lines(payload) if args.source == "provider" else payload.splitlines()
                        if args.source == "logcat":
                            frames = [frame for line in lines if (frame := selected_logcat(line, privacy)) is not None]
                            rows = overlap.accept(frames)
                            manifest["duplicateRecords"] = overlap.duplicates
                            manifest["logcatDiscontinuities"] = overlap.discontinuities
                            manifest["logcatAmbiguousSnapshots"] = overlap.ambiguous
                        else:
                            rows = []
                            for line in lines:
                                row = selected_record(line, args.source, privacy)
                                if row is not None:
                                    if seen.accept(row):
                                        rows.append(row)
                                    else:
                                        manifest["duplicateRecords"] += 1
                        if not rows:
                            manifest["emptyReads"] += 1
                        for row in rows:
                            destination.write(row)
                        manifest["state"] = "CAPTURING" if manifest["records"] else "NO_MATCHING_EVENTS"
                        file.flush()
                    manifest["elapsedSeconds"] = round(time.monotonic() - start, 3)
                    write_manifest(output, manifest)
                    now = time.monotonic()
                    if now >= next_report:
                        print(json.dumps({"state": manifest["state"], "records": manifest["records"],
                                          "source": args.source, "output": str(output)}), flush=True)
                        next_report = now + 20
                    if now - start >= args.seconds:
                        if manifest["state"] == "CAPTURING":
                            manifest["state"] = "COMPLETE"
                        break
                    time.sleep(min(args.interval, max(0, args.seconds - (now - start))))
    except KeyboardInterrupt:
        manifest["state"] = "STOPPED_BY_OPERATOR"
    except CaptureError as error:
        manifest["state"] = error.code
    except OSError:
        manifest["state"] = "LOCAL_IO_FAILED"
    finally:
        manifest["finishedUtc"] = datetime.datetime.now(datetime.timezone.utc).isoformat()
        manifest["elapsedSeconds"] = round(time.monotonic() - start, 3)
        write_manifest(output, manifest)
    print(json.dumps(manifest, ensure_ascii=False, sort_keys=True), flush=True)
    return 0 if manifest["state"] in ("COMPLETE", "EXPORTED", "STOPPED_BY_OPERATOR") and manifest["records"] else 2


def parser():
    result = argparse.ArgumentParser(description=__doc__)
    result.add_argument("--source", choices=("logcat", "provider", "export", "private"), default="logcat",
                        help="provider and logcat need no su; private is explicit and never a fallback")
    result.add_argument("--input", type=Path, help="Existing user-exported SAF ZIP; export mode only")
    result.add_argument("--adb", default="adb")
    result.add_argument("--serial", help="Explicit authorized physical phone; never saved as text")
    result.add_argument("--seconds", type=float, default=300)
    result.add_argument("--interval", type=float, default=5)
    result.add_argument("--max-bytes", type=int, default=64 * 1024 * 1024,
                        help="Maximum events.jsonl bytes; manifest has a separate fixed 64 KiB cap")
    result.add_argument("--max-input-bytes", type=int, default=READ_LIMIT,
                        help="Maximum input bytes per read / archive")
    result.add_argument("--max-total-input-bytes", type=int, default=TOTAL_LIMIT)
    result.add_argument("--output", type=Path, default=ROOT / "build/device-live" /
                        datetime.datetime.now(datetime.timezone.utc).strftime("capture-%Y%m%dT%H%M%SZ"))
    return result


def main(argv=None):
    cli = parser()
    args = cli.parse_args(argv)
    if ((args.source == "export") != (args.input is not None) or
            (args.source == "export" and args.serial is not None)):
        cli.error("Only --source export requires --input and forbids --serial")
    if args.serial is not None and not valid_serial(args.serial):
        cli.error("Choose an explicit physical phone serial")
    if not (0 <= args.seconds <= 3600 and 1 <= args.interval <= 30 and
            4096 <= args.max_bytes <= 128 * 1024 * 1024 and
            4096 <= args.max_input_bytes <= 16 * 1024 * 1024 and
            args.max_input_bytes <= args.max_total_input_bytes <= 256 * 1024 * 1024):
        cli.error("Use bounded time, interval, output, per-read input and total input limits")
    try:
        return capture(args)
    except CaptureError as error:
        print("Capture stopped: " + error.code, file=sys.stderr)
        return 2
    except OSError:
        print("Capture stopped: LOCAL_IO_FAILED", file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
