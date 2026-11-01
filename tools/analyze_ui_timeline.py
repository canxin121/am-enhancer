#!/usr/bin/env python3
"""Analyze sanitized UI-observer JSONL and optional cumulative performance frames.

Usage:
  python3 analyze_ui_timeline.py --timeline ui.log --action-json action.json \
      --performance capture/events.jsonl --output analysis.json

action.json:
  {"actionWindowStartMs": 1234000, "actionWindowEndMs": 1234020,
   "expectedBuild": "<optional 64 hex>", "expectedCommit": "<optional 40 hex>",
   "run": "<optional observer run>"}

All times are Android elapsedRealtime milliseconds. No wall-clock conversion,
translation assertion, network-completion assertion or cross-process counter
aggregation is performed. Unknown text/fields are never copied to the report.
"""
import argparse
import collections
import hashlib
import json
import math
import os
import pathlib
import re
import statistics
import tempfile

MAX_FILE_BYTES = 128 * 1024 * 1024
MAX_LINE_BYTES = 65536
MAX_SAMPLES = 20000
UI_TAG = "AMEnhancerUIProbe"
PERFORMANCE_EVENT = "CONTENT_PERFORMANCE_SNAPSHOT"
HEX = re.compile(r"[a-f0-9]{16,64}\Z")
FP = re.compile(r"[a-f0-9]{24}\Z")
ID = re.compile(r"com\.apple\.android\.music:id/[a-z][a-z0-9_]{0,95}\Z")
STATES = {"READY", "NO_ROOT", "FOREIGN_WINDOW", "NO_ALLOWED_LIST", "READ_ERROR"}
FINISH_STATES = {"COMPLETE", "DEADLINE", "INVALID_ARGUMENTS", "OBSERVER_ERROR"}
HEADER_NUMBERS = (
    "sample", "sampleElapsedMs", "sampleEndElapsedMs", "readDurationMs",
    "listCount", "rowCount", "cjkRowCount", "fieldCount", "charCount", "cjkCount",
    "progressBarCount", "stableMs", "visitedNodes", "skippedIntervals",
)
PERF_NUMBERS = set("""snapshot_seq sample_start_ms sample_end_ms revision
policy_epoch display_epoch revision_end policy_epoch_end display_epoch_end
projection_hits loaded_records visible_running visible_lanes visible_queued
visible_fetches visible_activations visible_failures visible_lyrics_queued
visible_lyrics_fetches visible_lyrics_failures cache_bytes cache_quota source_requests
name_cache_hits foreground_transport_leases foreground_transport_peak
foreground_transport_limit visible_resource_limit source_captures source_pages
capability_responses inventory_validation_pages native_inventory_validations
baseline_probes baseline_incomplete inventory_reclaimed_directories http_created http_enqueued http_queued http_created_pending http_started
http_completed http_active http_peak http_async_started http_sync_started
http_tracking_dropped http_hook_errors http_pool_size http_client_pools
http_route_count http_route_failures""".split())
PERF_FLAGS = set("""audited storage_available storage_warning runtime_error
library_reset_pending reset_persistence_failed api_captured account_observer_ready
scope_unchanged http_ready http_pool_ready""".split())
CUMULATIVE = set("""projection_hits visible_fetches visible_activations
visible_failures visible_lyrics_fetches visible_lyrics_failures source_requests
name_cache_hits source_captures source_pages capability_responses
inventory_validation_pages native_inventory_validations baseline_probes
baseline_incomplete inventory_reclaimed_directories http_created http_enqueued http_started http_completed
http_async_started http_sync_started http_tracking_dropped http_hook_errors
http_route_count http_route_failures""".split())
GAUGES = ("http_active", "http_queued", "http_created_pending", "foreground_transport_leases", "visible_running", "visible_queued")
PEAKS = ("http_peak", "foreground_transport_peak")


class AnalysisError(Exception):
    pass


def integer(value, minimum=0, maximum=2**63 - 1):
    return type(value) is int and minimum <= value <= maximum


def finite_time(value):
    return type(value) in (int, float) and math.isfinite(value) and 0 <= value < 2**53


def canonical(value):
    return json.dumps(value, sort_keys=True, separators=(",", ":"), ensure_ascii=True)


def relative(window, action):
    if window is None:
        return None
    return [window[0] - action["windowMs"][1], window[1] - action["windowMs"][0]]


def read_action(path):
    try:
        raw = json.loads(path.read_text())
    except (OSError, ValueError):
        raise AnalysisError("ACTION_JSON_UNREADABLE")
    if not isinstance(raw, dict):
        raise AnalysisError("ACTION_JSON_MUST_BE_OBJECT")
    if "actionWindowStartMs" in raw or "actionWindowEndMs" in raw:
        start, end = raw.get("actionWindowStartMs"), raw.get("actionWindowEndMs")
        kind = "provided_action_window"
    else:
        start = end = raw.get("actionElapsedMs")
        kind = "provided_point_without_execution_window"
    if not finite_time(start) or not finite_time(end) or end < start:
        raise AnalysisError("ACTION_WINDOW_INVALID")
    result = {"windowMs": [math.floor(start), math.ceil(end)], "basis": kind,
              "clock": "Android elapsedRealtime; operator-provided /proc/uptime conversion"}
    for key, size in (("expectedBuild", 64), ("expectedCommit", 40)):
        value = raw.get(key)
        if value is not None:
            if not isinstance(value, str) or re.fullmatch("[a-f0-9]{%d}" % size, value) is None:
                raise AnalysisError("ACTION_EXPECTED_IDENTITY_INVALID")
            result[key] = value
    if "run" in raw:
        if not isinstance(raw["run"], str) or not HEX.fullmatch(raw["run"]):
            raise AnalysisError("ACTION_RUN_INVALID")
        result["run"] = raw["run"]
    resolution = raw.get("clockResolutionMs")
    if resolution is not None:
        if not finite_time(resolution) or resolution > 10000:
            raise AnalysisError("ACTION_CLOCK_RESOLUTION_INVALID")
        result["clockResolutionMs"] = resolution
        result["windowMs"] = [max(0, math.floor(start-resolution)), math.ceil(end+resolution)]
    return result


def decode_line(line):
    stripped = line.strip()
    if stripped.startswith("{"):
        try:
            value = json.loads(stripped)
            return value if isinstance(value, dict) else None
        except ValueError:
            return None
    if UI_TAG in line:
        start = line.find("{", line.find(UI_TAG))
        if start >= 0:
            try:
                value = json.loads(line[start:])
                return value if isinstance(value, dict) else None
            except ValueError:
                return None
    marker = "event=" + PERFORMANCE_EVENT + " "
    if marker in line and "AMEnhancer" in line:
        return {"event": PERFORMANCE_EVENT, "detail": line.split(marker, 1)[1].strip()}
    return None


def read_records(path):
    if path.is_dir():
        path = path / "events.jsonl"
    if not path.is_file() or path.stat().st_size > MAX_FILE_BYTES:
        raise AnalysisError("INPUT_MISSING_OR_EXCEEDS_LIMIT")
    stats = collections.Counter()
    digest = hashlib.sha256()
    records = []
    with path.open("rb") as source:
        for line in source:
            digest.update(line)
            stats["lines"] += 1
            if len(line) > MAX_LINE_BYTES:
                stats["oversizedLines"] += 1
                continue
            value = decode_line(line.decode("utf-8", "replace"))
            if value is None:
                stats["ignoredOrMalformedLines"] += 1
            else:
                records.append(value)
    stats["sha256"] = digest.hexdigest()
    stats["bytes"] = path.stat().st_size
    return records, dict(stats)


def bounds(value):
    return isinstance(value, list) and len(value) == 4 and all(
        integer(x, -100000, 100000) for x in value) and value[2] >= value[0] and value[3] >= value[1]


def sanitize_header(raw):
    out = {key: raw[key] for key in HEADER_NUMBERS if integer(raw.get(key))}
    out["partial"] = raw.get("partial") if type(raw.get("partial")) is bool else True
    out["state"] = raw.get("state") if raw.get("state") in STATES else "READ_ERROR"
    out["fingerprint"] = raw.get("fingerprint") if isinstance(raw.get("fingerprint"), str) and FP.fullmatch(raw["fingerprint"]) else None
    issues = []
    if any(key not in out for key in HEADER_NUMBERS):
        issues.append("MISSING_OR_INVALID_HEADER_COUNTER")
    if out.get("sampleEndElapsedMs", -1) < out.get("sampleElapsedMs", 0):
        issues.append("REVERSED_READ_WINDOW")
    if out.get("readDurationMs") != out.get("sampleEndElapsedMs", 0) - out.get("sampleElapsedMs", 0):
        issues.append("READ_DURATION_MISMATCH")
    if out["fingerprint"] is None:
        issues.append("INVALID_FINGERPRINT")
    if out.get("rowCount", 65) > 64 or out.get("cjkRowCount", 65) > out.get("rowCount", 0):
        issues.append("INVALID_ROW_COUNTS")
    return out, issues


def sanitize_row(raw):
    out = {key: raw[key] for key in ("row", "part", "parts", "list", "charCount", "cjkCount", "fieldCount", "progressBarCount")
           if integer(raw.get(key))}
    out["bounds"] = raw.get("bounds") if bounds(raw.get("bounds")) else None
    out["fingerprint"] = raw.get("fingerprint") if isinstance(raw.get("fingerprint"), str) and FP.fullmatch(raw["fingerprint"]) else None
    out["partial"] = raw.get("partial") if type(raw.get("partial")) is bool else True
    fields, issues = [], []
    for value in raw.get("fields", []) if isinstance(raw.get("fields"), list) else []:
        if not isinstance(value, dict):
            issues.append("INVALID_FIELD")
            continue
        valid_id = isinstance(value.get("id"), str) and ID.fullmatch(value["id"])
        valid_hash = isinstance(value.get("textHash"), str) and FP.fullmatch(value["textHash"])
        if not (valid_id and valid_hash and bounds(value.get("bounds")) and
                integer(value.get("charCount"), 0, 4096) and integer(value.get("cjkCount"), 0, value.get("charCount", 0)) and
                type(value.get("truncated")) is bool):
            issues.append("INVALID_FIELD")
            continue
        fields.append({key: value[key] for key in ("id", "bounds", "charCount", "cjkCount", "textHash", "truncated")})
    out["fields"] = fields
    if any(key not in out for key in ("row", "part", "parts", "list", "charCount", "cjkCount", "fieldCount", "progressBarCount")):
        issues.append("MISSING_ROW_COUNTER")
    if not integer(out.get("row"), 0, 63) or not integer(out.get("parts"), 1, 4) or not integer(out.get("part"), 0, out.get("parts", 0)-1):
        issues.append("INVALID_ROW_PART_INDEX")
    if out["bounds"] is None or out["fingerprint"] is None or len(fields) > 4:
        issues.append("INVALID_ROW_SHAPE")
    return out, issues


def collect_runs(records):
    runs = {}
    rejected = 0
    for raw in records:
        event, run = raw.get("event"), raw.get("run")
        if event not in {"start", "sample", "row", "sample_end", "finish"}:
            continue
        if not isinstance(run, str) or not HEX.fullmatch(run):
            rejected += 1
            continue
        target = runs.setdefault(run, {"samples": {}, "starts": [], "finishes": [], "duplicates": 0})
        if event in {"start", "finish"}:
            item = {key: raw[key] for key in ("sampleElapsedMs", "durationMs", "intervalMs", "samples", "errors", "skippedIntervals")
                    if integer(raw.get(key))}
            if event == "finish":
                item["state"] = raw.get("state") if raw.get("state") in FINISH_STATES else "UNKNOWN"
            target["starts" if event == "start" else "finishes"].append(item)
            continue
        number = raw.get("sample")
        if not integer(number, 1, MAX_SAMPLES):
            rejected += 1
            continue
        frame = target["samples"].setdefault(number, {"header": None, "end": None, "parts": {}, "issues": []})
        if event == "sample":
            value, problems = sanitize_header(raw)
            frame["issues"].extend(problems)
            key = "header"
        elif event == "sample_end":
            value = {key: raw[key] for key in ("sampleElapsedMs", "rows") if integer(raw.get(key))}
            value["fingerprint"] = raw.get("fingerprint") if isinstance(raw.get("fingerprint"), str) and FP.fullmatch(raw["fingerprint"]) else None
            key = "end"
        else:
            value, problems = sanitize_row(raw)
            frame["issues"].extend(problems)
            key = (value.get("row"), value.get("part"))
            if key in frame["parts"]:
                if canonical(frame["parts"][key]) != canonical(value):
                    frame["issues"].append("CONFLICTING_DUPLICATE_ROW_PART")
                else:
                    target["duplicates"] += 1
            else:
                frame["parts"][key] = value
            continue
        if frame[key] is not None:
            if canonical(frame[key]) != canonical(value):
                frame["issues"].append("CONFLICTING_DUPLICATE_" + key.upper())
            else:
                target["duplicates"] += 1
        else:
            frame[key] = value
    return runs, rejected


def finish_frame(number, raw):
    header = raw["header"]
    issues = list(raw["issues"])
    if header is None:
        return {"sample": number, "complete": False, "issues": sorted(set(issues + ["MISSING_SAMPLE_HEADER"]))}, {}
    header = dict(header)
    ending = raw["end"]
    if ending is None:
        issues.append("MISSING_SAMPLE_END")
    elif ending.get("rows") != header.get("rowCount") or ending.get("fingerprint") != header.get("fingerprint") or ending.get("sampleElapsedMs") != header.get("sampleElapsedMs"):
        issues.append("SAMPLE_END_MISMATCH")
    grouped = collections.defaultdict(list)
    for part in raw["parts"].values():
        grouped[part.get("row")].append(part)
    expected_rows = header.get("rowCount", 0)
    if set(grouped) != set(range(expected_rows)):
        issues.append("MISSING_OR_EXTRA_ROWS")
    row_totals = collections.Counter()
    field_map = {}
    for index in range(expected_rows):
        parts = sorted(grouped.get(index, []), key=lambda p: p.get("part", -1))
        if not parts:
            continue
        first = parts[0]
        if [p.get("part") for p in parts] != list(range(first.get("parts", 0))):
            issues.append("MISSING_ROW_PART")
        invariant = ("parts", "list", "bounds", "fingerprint", "charCount", "cjkCount", "fieldCount", "progressBarCount", "partial")
        if any(any(p.get(k) != first.get(k) for k in invariant) for p in parts):
            issues.append("ROW_PART_METADATA_CONFLICT")
        fields = [field for part in parts for field in part.get("fields", [])]
        if len(fields) != first.get("fieldCount") or sum(x["charCount"] for x in fields) != first.get("charCount") or sum(x["cjkCount"] for x in fields) != first.get("cjkCount"):
            issues.append("ROW_FIELD_TOTAL_MISMATCH")
        if first.get("partial") or any(x["truncated"] for x in fields):
            header["partial"] = True
        row_totals["fieldCount"] += len(fields)
        row_totals["charCount"] += sum(x["charCount"] for x in fields)
        row_totals["cjkCount"] += sum(x["cjkCount"] for x in fields)
        row_totals["cjkRowCount"] += int(sum(x["cjkCount"] for x in fields) > 0)
        occurrences = collections.Counter()
        for field in fields:
            occurrence = occurrences[field["id"]]
            occurrences[field["id"]] += 1
            field_map[(first.get("list"), index, field["id"], occurrence)] = (field["textHash"], tuple(field["bounds"]))
    for key in ("fieldCount", "charCount", "cjkCount", "cjkRowCount"):
        if row_totals[key] != header.get(key):
            issues.append("HEADER_" + key.upper() + "_MISMATCH")
    header["complete"] = not issues
    header["issues"] = sorted(set(issues))
    return header, field_map


def useful(frame, require_fields=False):
    return (frame.get("complete") is True and frame.get("partial") is False and frame.get("state") == "READY" and
            frame.get("listCount", 0) > 0 and (not require_fields or frame.get("fieldCount", 0) > 0))


def window(frame):
    return [frame["sampleElapsedMs"], frame["sampleEndElapsedMs"]]


def observation(frame, action):
    return {"sample": frame["sample"], "windowMs": window(frame), "relativeToActionMs": relative(window(frame), action),
            "rowCount": frame.get("rowCount"), "fieldCount": frame.get("fieldCount"), "cjkRowCount": frame.get("cjkRowCount"),
            "fingerprint": frame.get("fingerprint")}


def transition(previous, current, action, fields_changed=None, gap=False):
    bracket = [previous["sampleElapsedMs"], current["sampleEndElapsedMs"]]
    result = {"previousSample": previous["sample"], "currentSample": current["sample"],
              "previousReadWindowMs": window(previous), "currentReadWindowMs": window(current),
              "observationBracketMs": bracket, "relativeToActionMs": relative(bracket, action),
              "gapOrInvalidSampleBetween": gap}
    if fields_changed is not None:
        result["changedMatchedFields"] = fields_changed
    return result


def analyze_run(run, raw, action, stable_threshold):
    frames, field_maps = [], {}
    for number, value in sorted(raw["samples"].items()):
        frame, fields = finish_frame(number, value)
        frames.append(frame); field_maps[number] = fields
    frames.sort(key=lambda f: (f.get("sampleElapsedMs", 2**63-1), f["sample"]))
    timed = [f for f in frames if "sampleElapsedMs" in f and "sampleEndElapsedMs" in f]
    start, end = action["windowMs"]
    baseline = next((f for f in reversed(timed) if useful(f) and f["sampleEndElapsedMs"] <= start), None)
    positive = next((f for f in timed if useful(f) and f["sampleElapsedMs"] >= end and f.get("cjkRowCount", 0) > 0), None)
    first = {"status": "NOT_OBSERVED", "meaning": "First sampled Han presence in approved fields; never a translation assertion"}
    if positive:
        first["firstWhollyPostActionPositiveObservation"] = observation(positive, action)
        zeros = [f for f in timed if useful(f) and f.get("cjkRowCount") == 0 and f["sampleEndElapsedMs"] <= positive["sampleElapsedMs"]]
        if baseline and baseline.get("cjkRowCount", 0) > 0:
            first["status"] = "ALREADY_PRESENT_BEFORE_ACTION"
            first["reason"] = "Existing pre-action Han text prevents calling the first post-action positive sample a new appearance."
        elif zeros:
            first["status"] = "OBSERVED_ZERO_TO_HAN_TRANSITION"
            first["bracket"] = transition(zeros[-1], positive, action, gap=positive["sample"] != zeros[-1]["sample"]+1)
            first["reason"] = "Bracket uses the start of the last zero read and end of the positive read; unsampled transient states remain unknown."
        else:
            first["status"] = "LEFT_CENSORED"
            first["reason"] = "No complete zero-Han observation before the first positive sample; the appearance time is not established."
    changes, text_changes, bounds_changes = [], [], []
    previous = None
    invalid_between = False
    stable_segment, last_stable_segment = [], []
    for frame in timed:
        if not useful(frame):
            invalid_between = True
            if frame["sampleEndElapsedMs"] >= end:
                stable_segment = []
            continue
        if previous and frame["sampleEndElapsedMs"] >= start:
            gap = invalid_between or frame["sample"] != previous["sample"]+1 or frame.get("skippedIntervals", 0) > previous.get("skippedIntervals", 0)
            old, new = field_maps[previous["sample"]], field_maps[frame["sample"]]
            shared = old.keys() & new.keys()
            text_count = sum(old[k][0] != new[k][0] for k in shared)
            bounds_count = sum(old[k][1] != new[k][1] for k in shared)
            if previous["fingerprint"] != frame["fingerprint"]:
                change = transition(previous, frame, action, gap=gap)
                change["addedFieldPositions"] = len(new.keys()-old.keys())
                change["removedFieldPositions"] = len(old.keys()-new.keys())
                changes.append(change)
            if text_count:
                text_changes.append(transition(previous, frame, action, text_count, gap))
            if bounds_count:
                bounds_changes.append(transition(previous, frame, action, bounds_count, gap))
        if frame["sampleElapsedMs"] >= end and useful(frame, True):
            contiguous = (stable_segment and frame["sample"] == stable_segment[-1]["sample"]+1 and
                          frame["fingerprint"] == stable_segment[-1]["fingerprint"] and
                          frame.get("skippedIntervals", 0) == stable_segment[-1].get("skippedIntervals", 0) and not invalid_between)
            stable_segment = stable_segment+[frame] if contiguous else [frame]
            last_stable_segment = stable_segment
        elif frame["sampleEndElapsedMs"] >= end:
            stable_segment = []
        previous, invalid_between = frame, False
    stable = {"status": "NOT_OBSERVED", "thresholdMs": stable_threshold,
              "meaning": "Repeated unchanged visible hashes/bounds only; no continuous-state or network-completion proof"}
    if last_stable_segment:
        left, right = last_stable_segment[0], last_stable_segment[-1]
        conservative = max(0, right["sampleElapsedMs"]-left["sampleEndElapsedMs"])
        stable.update({"status": "OBSERVED", "sampleCount": len(last_stable_segment),
                       "firstReadWindowMs": window(left), "lastReadWindowMs": window(right),
                       "observedSpanMs": right["sampleEndElapsedMs"]-left["sampleElapsedMs"],
                       "conservativeStableSpanMs": conservative, "meetsThreshold": conservative >= stable_threshold,
                       "trailingFrameIsThisSegment": bool(timed and right["sample"] == timed[-1]["sample"] and stable_segment),
                       "allProgressBarsAbsent": all(f.get("progressBarCount") == 0 for f in last_stable_segment),
                       "fingerprint": right["fingerprint"], "reportedStableMsAtLastRead": right.get("stableMs")})
    durations = [f["readDurationMs"] for f in timed if integer(f.get("readDurationMs"))]
    intervals = [b["sampleElapsedMs"]-a["sampleElapsedMs"] for a, b in zip(timed, timed[1:])]
    sequences = sorted(raw["samples"])
    gaps = sum(max(0,b-a-1) for a,b in zip(sequences,sequences[1:]))
    def percentile(values, fraction):
        return sorted(values)[max(0, math.ceil(len(values)*fraction)-1)] if values else None
    return {
        "run": run, "hashScope": "This observer run only; salts are not exported",
        "baseline": observation(baseline, action) if baseline else None,
        "firstObservedCjk": first,
        "lastVisibleFingerprintChange": changes[-1] if changes else None,
        "lastMatchedFieldTextHashChange": text_changes[-1] if text_changes else None,
        "lastMatchedFieldBoundsChange": bounds_changes[-1] if bounds_changes else None,
        "visibleFingerprintTransitions": changes, "finalStableObservation": stable,
        "sampling": {"samples": len(frames), "readDurationMsMin": min(durations) if durations else None,
                     "readDurationMsMedian": statistics.median(durations) if durations else None,
                     "readDurationMsP95": percentile(durations, .95), "readDurationMsMax": max(durations) if durations else None,
                     "sampleStartIntervalMsMax": max(intervals) if intervals else None,
                     "declaredSkippedIntervals": max((f.get("skippedIntervals", 0) for f in timed), default=0),
                     "missingSampleNumbers": gaps,
                     "overlappingActionReads": sum(f["sampleElapsedMs"] < end and f["sampleEndElapsedMs"] > start for f in timed)},
        "integrity": {"startRecords": len(raw["starts"]), "finishRecords": len(raw["finishes"]),
                      "finishes": raw["finishes"], "duplicateRecords": raw["duplicates"],
                      "incompleteSamples": sum(not f.get("complete") for f in frames),
                      "partialSamples": sum(bool(f.get("partial")) for f in frames),
                      "missingHeaderSamples": sum("sampleElapsedMs" not in f for f in frames),
                      "nonmonotonicSequenceByReadTime": any(b["sample"] <= a["sample"] for a,b in zip(timed,timed[1:])),
                      "observerReportedErrors": max((f.get("errors", 0) for f in raw["finishes"]), default=0)},
        "timeRangeMs": [timed[0]["sampleElapsedMs"], timed[-1]["sampleEndElapsedMs"]] if timed else None,
        "observations": frames,
    }


def parse_performance(records):
    groups = collections.defaultdict(dict)
    invalid = duplicates = conflicts = 0
    for record in records:
        if record.get("event") != PERFORMANCE_EVENT or not isinstance(record.get("detail"), str):
            continue
        parts, used = {}, set()
        for key, value in re.findall(r"(?:^|\s)([a-z][a-z0-9_]*)=([^\s]+)", record["detail"][:8192]):
            if key in used:
                continue
            used.add(key)
            if key in PERF_NUMBERS and re.fullmatch(r"-?[0-9]{1,20}", value):
                number = int(value)
                if -2**63 <= number <= 2**63-1:
                    parts[key] = number
            elif key in PERF_FLAGS and value in ("true", "false"):
                parts[key] = value == "true"
            elif key == "session" and HEX.fullmatch(value):
                parts[key] = value
            elif (key == "build" and re.fullmatch("[a-f0-9]{64}", value)) or (key == "commit" and re.fullmatch("[a-f0-9]{40}", value)):
                parts[key] = value
        if not all(k in parts for k in ("session","build","commit","snapshot_seq","sample_start_ms","sample_end_ms")) or not (
                integer(parts["snapshot_seq"],1) and integer(parts["sample_start_ms"]) and
                integer(parts["sample_end_ms"], parts["sample_start_ms"])):
            invalid += 1
            continue
        key = (parts["session"], parts["build"], parts["commit"])
        seq = parts["snapshot_seq"]
        if seq in groups[key]:
            if canonical(groups[key][seq]) == canonical(parts):
                duplicates += 1
            else:
                conflicts += 1
                groups[key][seq]["conflictingDuplicate"] = True
        else:
            groups[key][seq] = parts
    return groups, {"invalidFrames":invalid,"duplicateFrames":duplicates,"conflictingFrames":conflicts}


def analyze_performance(groups, action, ui):
    results = []
    start, end = action["windowMs"]
    ui_end = ui["timeRangeMs"][1] if ui and ui["timeRangeMs"] else None
    for (session, build, commit), values in sorted(groups.items()):
        frames = sorted((f for f in values.values() if not f.get("conflictingDuplicate")), key=lambda f:f["sample_start_ms"])
        match = (("expectedBuild" not in action or action["expectedBuild"] == build) and
                 ("expectedCommit" not in action or action["expectedCommit"] == commit))
        before = next((f for f in reversed(frames) if f["sample_end_ms"] <= start), None)
        candidates = [f for f in frames if f["sample_start_ms"] >= end and (ui_end is None or f["sample_end_ms"] <= ui_end)]
        after = candidates[-1] if candidates else None
        deltas, resets = {}, []
        if before and after:
            for key in sorted(CUMULATIVE):
                if key in before and key in after:
                    delta = after[key]-before[key]
                    if delta < 0:
                        resets.append(key)
                    else:
                        deltas[key] = delta
        active = [f for f in frames if f["sample_start_ms"] >= start and (ui_end is None or f["sample_end_ms"] <= ui_end)]
        latest = next((f for f in reversed(frames) if ui_end is not None and f["sample_end_ms"] <= ui_end), None)
        age = ui_end-latest["sample_end_ms"] if latest and ui_end is not None else None
        zero_keys = ("http_active","visible_running","visible_queued")
        zero = (all(latest.get(k) == 0 for k in zero_keys) if latest and all(k in latest for k in zero_keys) else None)
        stable = ui.get("finalStableObservation", {}) if ui else {}
        def identity_sample(frame):
            if frame is None:
                return None
            return {"snapshotSeq":frame["snapshot_seq"],"windowMs":[frame["sample_start_ms"],frame["sample_end_ms"]],
                    "scopeUnchanged":frame.get("scope_unchanged")}
        results.append({
            "session":session,"build":build,"commit":commit,"matchesExpectedIdentity":match,
            "samples":len(frames),"baseline":identity_sample(before),"lastWithinUiWindow":identity_sample(after),
            "baselineAgeBeforeActionMs":start-before["sample_end_ms"] if before else None,
            "endSampleGapToLastUiReadMs":ui_end-after["sample_end_ms"] if after and ui_end is not None else None,
            "counterDeltasBetweenSamples":deltas,"decreasedOrResetCounters":resets,
            "scopeChangesInWindow":sum(f.get("scope_unchanged") is False for f in active),
            "maxObservedGauges":{k:max(f[k] for f in active if k in f) for k in GAUGES if any(k in f for f in active)},
            "processHighWaterMarks":{k:{"before":before.get(k) if before else None,"after":after.get(k) if after else None} for k in PEAKS},
            "coverageAtLastSample":{k:after.get(k) if after else None for k in ("http_ready","http_tracking_dropped","http_hook_errors","http_pool_ready","http_pool_size","http_client_pools","http_route_count","http_route_failures")},
            "jointObservation":{
                "uiStableThresholdObserved":bool(stable.get("meetsThreshold") and stable.get("trailingFrameIsThisSegment")),
                "progressBarsAbsentInStableSegment":stable.get("allProgressBarsAbsent"),
                "nearbyPerformanceSample":identity_sample(latest),"ageMsAtLastUiRead":age,
                "within4500Ms":age is not None and age <= 4500,
                "zeroHttpAndVisibleTaskGauges":zero,
                "meaning":"Co-observations only; gauges sampled separately from UI and do not prove all page work is complete",
            },
        })
    return results


def analyze(timeline, action_path, performance=None, stable_ms=600):
    records, input_stats = read_records(timeline)
    action = read_action(action_path)
    runs, rejected = collect_runs(records)
    reports = [analyze_run(run, raw, action, stable_ms) for run,raw in sorted(runs.items())]
    selected = None
    if "run" in action:
        selected = next((r for r in reports if r["run"] == action["run"]), None)
        reason = "explicit_run" if selected else "requested_run_missing"
    else:
        intersecting = [r for r in reports if r["timeRangeMs"] and r["timeRangeMs"][0] <= action["windowMs"][1] and r["timeRangeMs"][1] >= action["windowMs"][0]]
        if len(intersecting) == 1:
            selected, reason = intersecting[0], "unique_read_timeline_overlapping_action"
        elif len(reports) == 1:
            selected, reason = reports[0], "only_run_action_overlap_not_established"
        else:
            reason = "multiple_or_missing_runs_no_automatic_merge"
    perf_records = records
    perf_stats = None
    if performance:
        additional, perf_stats = read_records(performance)
        perf_records = records+additional
    groups, perf_integrity = parse_performance(perf_records)
    return {
        "schema":1,"action":action,"selectedRun":selected["run"] if selected else None,
        "selectionReason":reason,"input":input_stats,"performanceInput":perf_stats,
        "rejectedUiRecords":rejected,"runs":reports,
        "performance":{"integrity":perf_integrity,"groups":analyze_performance(groups,action,selected),
                       "cacheHitRate":"NOT_DERIVED: source_requests is legacy/incomplete and is not a valid total-request denominator",
                       "counterMeaning":"http_* is scoped dispatcher-run/synchronous-execute lifetime; continuation peaks are separate; neither is a wire/socket or HTTP/2-stream peak",
                       "peakMeaning":"High-water marks are process cumulative. They are not a per-page peak and must not be subtracted or merged across process/build identities."},
        "limitations":[
            "Han presence does not prove official translation, simplified/traditional selection or causation by the action.",
            "Appearance brackets are conservative observation brackets; unsampled transient UI states cannot be excluded.",
            "Elapsed intervals include each accessibility read window and the operator-provided action window.",
            "Visible hashes/bounds remaining unchanged does not prove network, cache, or entire-page completion.",
            "Counters and UI are sampled independently. Deltas cover their own baseline/end windows, not an exact action boundary.",
            "Hashes are comparable only within one observer run; incomplete/partial frames are excluded from primary timing conclusions.",
        ],
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--timeline",type=pathlib.Path,required=True)
    parser.add_argument("--action-json",type=pathlib.Path,required=True)
    parser.add_argument("--performance",type=pathlib.Path,help="Optional sanitized events.jsonl, logcat file, or capture directory")
    parser.add_argument("--output",type=pathlib.Path,required=True)
    parser.add_argument("--stable-ms",type=int,default=600,help="Repeated-observation threshold; never a network-completion threshold")
    args = parser.parse_args()
    if not 150 <= args.stable_ms <= 90000:
        parser.error("--stable-ms must be 150..90000")
    inputs = {args.timeline.resolve(),args.action_json.resolve()}
    if args.performance:
        inputs.add((args.performance/"events.jsonl" if args.performance.is_dir() else args.performance).resolve())
    if args.output.resolve() in inputs:
        parser.error("output must not overwrite an input")
    try:
        result = analyze(args.timeline,args.action_json,args.performance,args.stable_ms)
        args.output.parent.mkdir(parents=True,exist_ok=True)
        with tempfile.NamedTemporaryFile("w",dir=args.output.parent,prefix=".ui-analysis-",delete=False,encoding="utf-8") as target:
            temporary = pathlib.Path(target.name)
            json.dump(result,target,ensure_ascii=True,indent=2)
            target.write("\n")
        os.replace(temporary,args.output)
    except (AnalysisError,OSError) as error:
        raise SystemExit("Analysis failed: "+str(error))
    print(json.dumps({"output":str(args.output),"runs":len(result["runs"]),"selectedRun":result["selectedRun"],
                      "performanceGroups":len(result["performance"]["groups"])}))


if __name__ == "__main__":
    main()
