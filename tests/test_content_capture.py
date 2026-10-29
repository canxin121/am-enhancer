#!/usr/bin/env python3
"""Offline privacy, bounded I/O and source-semantics checks. Never contacts adb/su."""
import contextlib
import hashlib
import importlib.util
import io
import json
import os
from pathlib import Path
import stat
import sys
import tempfile
import unittest
from unittest import mock
import warnings
import zipfile

root = Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location("capture", root / "tools/capture_content_language.py")
capture = importlib.util.module_from_spec(spec)
spec.loader.exec_module(capture)
TEMP = root / "build/content-capture-tests"
TEMP.mkdir(parents=True, exist_ok=True)
SESSION = "aabbccdd-1234-5678-9abc-0123456789ab"
BUILD, COMMIT = "b" * 64, "c" * 40
SECRET = "synthetic-private-value-never-save"


def broker(**changes):
    row = {"schema": 1, "event": "CONTENT_REQUEST_OBSERVED", "session": SESSION, "seq": 1,
           "source": "host", "pid": 456, "wall_ms": 123, "detail": "language=ja stage=client"}
    row.update(changes)
    return json.dumps(row)


def logline(detail="language=ja stage=client", event="CONTENT_REQUEST_OBSERVED",
            stamp="10-29 13:24:56.123", pid=456, tid=457, level="I"):
    return "%s %5d %5d %s AMEnhancer: event=%s %s" % (stamp, pid, tid, level, event, detail)


class Workspace(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(dir=TEMP)
        self.work = Path(self.temp.name)
        self.addCleanup(self.temp.cleanup)

    def archive(self, changes=None, corrupt_hash=False, entries_extra=None):
        state = {"account": SECRET, "runtime": {
            "installedBuildId": BUILD, "installedCommit": COMMIT, "installedApkSha256": "d" * 64,
            "protocol": 7, "credential": SECRET, "hosts": [
                {"buildId": BUILD, "commit": COMMIT, "pid": 456, "uid": 12345,
                 "matchesInstalled": True, "seenElapsedMs": 42, "account": SECRET}]}}
        environment = {"module_build_id": BUILD, "module_source_commit": COMMIT,
                       "module_version_code": 4008, "runtime_protocol": 7, "android_api": 30,
                       "manufacturer": SECRET, "model": SECRET}
        files = {"summary.txt": SECRET.encode(),
                 "environment.json": json.dumps(environment).encode(),
                 "state.json": json.dumps(state).encode(), "first_error.json": b"{}",
                 "README.txt": b"synthetic export",
                 "events/events-0.jsonl": (broker() + "\n").encode()}
        if changes:
            files.update(changes)
        manifest = {"schema": 1, "export_id": "synthetic-export-id", "entries": [
            {"name": name, "bytes": len(value), "sha256": hashlib.sha256(value).hexdigest()}
            for name, value in files.items()]}
        if corrupt_hash:
            manifest["entries"][0]["sha256"] = "0" * 64
        files["manifest.json"] = json.dumps(manifest).encode()
        target = self.work / "export.zip"
        with zipfile.ZipFile(target, "w", zipfile.ZIP_DEFLATED) as archive:
            for name, value in files.items():
                archive.writestr(name, value)
            if entries_extra:
                with warnings.catch_warnings():
                    warnings.simplefilter("ignore", UserWarning)
                    for name, value in entries_extra:
                        archive.writestr(name, value)
        return target

    def assert_capture_error(self, path, codes):
        with self.assertRaises(capture.CaptureError) as caught:
            capture.read_export(path, capture.Privacy())
        self.assertIn(caught.exception.code, codes)


class CaptureTests(unittest.TestCase):
    def test_only_relevant_events_and_allowlisted_fields(self):
        row = capture.selected_record(broker(password=SECRET, uid=10001, account=SECRET))
        self.assertNotIn(SECRET, json.dumps(row))
        self.assertNotIn("uid", row)
        self.assertIsNone(capture.selected_record(broker(event="USER_LIBRARY_DUMP")))

    def test_detail_does_not_export_credentials_content_or_raw_ids(self):
        detail = capture.safe_detail(
            "stage=client token=secret authorization=Bearer Cookie=secret "
            "title=private-name lyrics=private-lyrics resource=12345678 "
            "path=https://host/v1/me/library/songs?token=secret owner=user@example.org "
            "request=0123456789abcdef01234567 language=ja")
        for forbidden in ("secret", "private-name", "private-lyrics", "12345678 ", "https:", "example.org"):
            self.assertNotIn(forbidden, detail)
        self.assertIn("language=ja", detail)
        self.assertIn("request=0123456789abcdef01234567", detail)

    def test_fixed_path_templates_and_stack_location_survive(self):
        value = "path=/v1/catalog/{storefront}/songs/{resource}/syllable-lyrics at=ContentLanguageHostSource.call:84"
        self.assertEqual(value, capture.safe_detail(value))
        self.assertEqual("path=redacted", capture.safe_detail("path=/v1/catalog/us/songs/12345678"))

    def test_editorial_route_templates_survive_the_real_normalizer(self):
        routes = ("groupings", "groupings/{resource}", "rooms/{resource}",
                  "multirooms/{resource}", "multiplex/{resource}", "editorial-items")
        for route in routes:
            value = "path=/v1/editorial/{storefront}/" + route
            with self.subTest(route=route):
                self.assertEqual(value, capture.safe_detail(value, "CONTENT_CLIENT_REQUEST_OBSERVED"))

    def test_editorial_storefront_fields_are_strict_and_do_not_override(self):
        value = "source_storefront=tr display_storefront=cn actual_storefront=cn"
        self.assertEqual(value, capture.safe_detail(value, "CONTENT_EDITORIAL_REQUEST_PREPARED"))
        for field in ("source_storefront", "display_storefront", "actual_storefront"):
            self.assertEqual(field + "=unavailable", capture.safe_detail(field + "=unavailable"))
            for invalid in ("CN", "usa", "12345678", "private@example.org", "cn/rooms",
                            "cn?token=private", SECRET, "Bearer"):
                with self.subTest(field=field, invalid=invalid):
                    self.assertEqual(field + "=redacted",
                                     capture.safe_detail(field + "=" + invalid + " " + field + "=cn"))
        self.assertEqual("", capture.safe_detail("account_storefront=cn target_storefront=cn"))

    def test_editorial_paths_never_expose_raw_regions_ids_or_queries(self):
        for path in ("/v1/editorial/cn/groupings",
                     "/v1/editorial/{storefront}/rooms/" + SECRET,
                     "/v1/editorial/{storefront}/groupings?name=" + SECRET,
                     "/v1/editorial/{storefront}/groupings/{resource}/play",
                     "/v1/editorial/{storefront}/stations/{resource}",
                     "/v1/editorial/{storefront}/editorial-items/{resource}",
                     "/v1/editorial/{storefront}/rooms",
                     "/v1/editorial/{storefront}/groupings/../rooms",
                     "https://amp-api.music.apple.com/v1/editorial/cn/groupings"):
            with self.subTest(path=path):
                self.assertEqual("path=redacted", capture.safe_detail("path=" + path))


    def test_rotation_deduplicates_by_session_and_sequence(self):
        seen = capture.Seen(limit=2)
        first = capture.selected_record(broker())
        self.assertTrue(seen.accept(first))
        self.assertFalse(seen.accept(first))
        self.assertTrue(seen.accept(capture.selected_record(broker(seq=2))))
        self.assertTrue(seen.accept(capture.selected_record(broker(session="ffff1234-ffff1234"))))
        self.assertEqual(2, len(seen.keys))

    def test_partial_invalid_and_duplicate_json_are_discarded(self):
        for line in ("{partial", "[]", broker(seq="1"), broker(seq=True),
                     broker(session="user@example.org"), "x" * 20000,
                     '{"event":"CONTENT_REQUEST_OBSERVED","event":"HOOK_LOADED"}'):
            with self.subTest(line=line[:20]):
                self.assertIsNone(capture.selected_record(line))

    def test_input_and_detail_are_bounded(self):
        detail = capture.safe_detail(" ".join(["reason=" + "a" * 500] * 100))
        self.assertLessEqual(len(detail), 4096)
        self.assertIsNone(capture.selected_record(broker(detail="界" * 6000)))
        self.assertNotIn("a" * 500, detail)

    def test_truncation_cannot_turn_an_incomplete_value_into_a_valid_field(self):
        self.assertEqual("", capture.safe_detail(" " * 8185 + "count=123456789"))
        self.assertEqual("language=ja", capture.safe_detail("language=ja " + " " * 8170 + "count=123456789"))

    def test_build_identity_is_not_confused_with_numeric_loaded(self):
        row = capture.selected_record(broker(event="RUNTIME_BOUND",
                                            detail="loaded=" + BUILD + " installed=" + "a" * 64))
        self.assertIn("loaded=" + BUILD, row["detail"])
        self.assertIn("installed=" + "a" * 64, row["detail"])
        self.assertEqual("loaded=redacted", capture.safe_detail("loaded=" + BUILD, "CONTENT_SCAN"))

    def test_new_trace_fields_survive_with_types(self):
        value = ("server_verified=false network_required=true network_allowed=false counters=process_total "
                 "critical_seen=17 critical_accepted=16 critical_delivered=15 critical_suppressed=1 "
                 "critical_queue_dropped=2 critical_sink_failures=3 critical_queued=4 seen=500 queued=10")
        self.assertEqual(value, capture.safe_detail(value, "CONTENT_TRACE_SUPPRESSED"))
        self.assertEqual("count=redacted server_verified=redacted",
                         capture.safe_detail("count=" + SECRET + " server_verified=yes"))

    def test_long_suppression_summary_is_not_silently_lost(self):
        entries = ["CONTENT_EVENT_NUMBER_%02d:1" % i for i in range(40)]
        value = "suppressed_by_event=" + ",".join(entries)
        self.assertGreater(len(value), 600)
        self.assertEqual(value, capture.safe_detail(value))
        self.assertEqual("suppressed_by_event=redacted",
                         capture.safe_detail("suppressed_by_event=account:123"))

    def test_host_queue_loss_count_is_recovered_without_free_text(self):
        self.assertEqual("origin_elapsed_ms=-1 queue_dropped=7",
                         capture.safe_detail("origin_elapsed_ms=-1 bounded host queue dropped 7 events",
                                             "HOST_EVENTS_DROPPED"))

    def test_unknown_languages_stay_unknown_and_no_duplicate_field_override(self):
        value = "actual_language=unknown negotiated_language=unavailable lyrics_language=ja,en-US"
        self.assertEqual(value, capture.safe_detail(value))
        self.assertEqual("language=ja", capture.safe_detail("language=ja language=en-US token=secret"))

    def test_credential_shaped_values_are_rejected_even_in_allowlisted_fields(self):
        values = ["gh" + "p_" + "a" * 36, "github" + "_pat_" + "b" * 60,
                  "eyJ" + "a" * 12 + "." + "b" * 12 + "." + "c" * 16,
                  "sk-" + "d" * 32, "xox" + "b-" + "e" * 24,
                  "AKIA" + "F" * 16, "MII" + "G" * 48, "Bearer",
                  "-----" + "BEGIN"]
        for field in ("stage", "reason", "cause", "root_cause", "cause_class", "root_cause_class", "at"):
            for value in values:
                with self.subTest(field=field, prefix=value[:4]):
                    self.assertEqual(field + "=redacted", capture.safe_detail(field + "=" + value))

    def test_exception_class_fields_accept_only_bounded_java_names(self):
        value = "cause_class=java.lang.reflect.InvocationTargetException root_cause_class=u8.E$Failure"
        self.assertEqual(value, capture.safe_detail(value))
        for bad in ("error:message", "https://host/path", "[Ljava.lang.Exception;",
                    "a..Exception", "a." * 16 + "Failure", "a" * 161):
            with self.subTest(value=bad[:20]):
                self.assertEqual("cause_class=redacted", capture.safe_detail("cause_class=" + bad))
        # body is an existing request-has-body boolean, never response content.
        self.assertEqual("body=redacted", capture.safe_detail("message=" + SECRET + " body=" + SECRET))
        self.assertEqual("body=false", capture.safe_detail("body=false"))

    def test_process_field_has_no_arbitrary_account_name(self):
        self.assertEqual("process=redacted", capture.safe_detail("process=" + SECRET))
        self.assertEqual("process=com.apple.android.music:service",
                         capture.safe_detail("process=com.apple.android.music:service"))

    def test_hmac_is_capture_local_kind_separated_and_broker_scoped(self):
        first, same, second = capture.Privacy(b"a" * 32), capture.Privacy(b"a" * 32), capture.Privacy(b"b" * 32)
        self.assertEqual(first.ref("device", SECRET), same.ref("device", SECRET))
        self.assertNotEqual(first.ref("device", SECRET), second.ref("device", SECRET))
        self.assertNotEqual(first.ref("device", SECRET), first.ref("broker-session", SECRET))
        self.assertRegex(first.ref("device", SECRET), r"^[a-f0-9]{24}$")
        one = capture.selected_record(broker(), "export", first)
        two = capture.selected_record(broker(seq=2), "export", first)
        self.assertEqual(one["session"], two["session"])
        self.assertNotEqual(SESSION, one["session"])
        self.assertNotEqual(one["session"], capture.selected_record(broker(), "export", second)["session"])


class LogcatTests(unittest.TestCase):
    def setUp(self):
        self.privacy = capture.Privacy(b"c" * 32)

    def frame(self, name, **kwargs):
        return capture.selected_logcat(logline(detail="stage=" + name, **kwargs), self.privacy)

    def test_exact_tag_event_and_threadtime_are_required(self):
        row, _ = self.frame("client")
        self.assertEqual("logcat", row["capture_source"])
        self.assertEqual(456, row["pid"])
        self.assertEqual(457, row["tid"])
        self.assertEqual("10-29 13:24:56.123", row["log_time"])
        self.assertNotIn("seq", row)
        self.assertNotIn("session", row)
        self.assertNotIn("queue_dropped_total", row)
        for value in (logline().replace("AMEnhancer:", "Other:"), "--------- beginning of main",
                      logline(event="ACCOUNT_DUMP"), logline(stamp="13-29 99:24:56.123"),
                      logline() + "\n" + SECRET, logline().replace("event=", "message="),
                      logline(pid=0), logline() + " " + "x" * 20000):
            with self.subTest(value=value[:40]):
                self.assertIsNone(capture.selected_logcat(value, self.privacy))

    def test_same_timestamp_identical_events_are_kept_then_overlap_is_removed(self):
        state = capture.LogcatOverlap()
        a = self.frame("a")
        self.assertEqual(2, len(state.accept([a, a])))
        self.assertEqual(1, len(state.accept([a, a, a])))
        self.assertEqual(0, len(state.accept([a, a, a])))
        self.assertEqual(1, state.ambiguous)
        self.assertEqual(5, state.duplicates)

    def test_rollover_order_and_different_pid_are_not_conflated(self):
        state = capture.LogcatOverlap()
        a, b, c, d = [self.frame(x) for x in "abcd"]
        state.accept([a, b, c])
        self.assertEqual([d[0]], state.accept([b, c, d]))
        restarted = self.frame("d", pid=999)
        self.assertEqual([restarted[0]], state.accept([restarted]))
        self.assertEqual(1, state.discontinuities)

    def test_empty_snapshot_resets_overlap_without_inventing_a_sequence(self):
        state = capture.LogcatOverlap()
        a = self.frame("a")
        state.accept([a])
        self.assertEqual([], state.accept([]))
        self.assertEqual([a[0]], state.accept([a]))

    def test_snapshot_memory_is_bounded(self):
        with self.assertRaises(capture.CaptureError):
            capture.LogcatOverlap(limit=2).accept([self.frame("a")] * 3)

    def test_logcat_privacy_and_build_stamp(self):
        line = logline("build=" + BUILD + " commit=" + COMMIT + " token=" + SECRET, "HOOK_LOADED")
        row, fingerprint = capture.selected_logcat(line, self.privacy)
        self.assertIn(BUILD, row["detail"])
        self.assertNotIn(SECRET, json.dumps(row))
        self.assertNotEqual(fingerprint, capture.selected_logcat(line, capture.Privacy())[1])


class ZipTests(Workspace):
    def test_valid_export_retains_buildstamp_and_content_only(self):
        target = self.archive()
        rows, metadata = capture.read_export(target, capture.Privacy())
        self.assertEqual(1, len(rows))
        self.assertEqual("export", rows[0]["capture_source"])
        self.assertEqual(BUILD, metadata["runtime"]["installedBuildId"])
        self.assertEqual(BUILD, metadata["runtime"]["hosts"][0]["buildId"])
        self.assertTrue(metadata["runtime"]["hosts"][0]["matchesInstalledReported"])
        self.assertTrue(metadata["archiveIntegrityVerified"])
        self.assertFalse(metadata["archiveAuthenticityVerified"])
        self.assertNotIn(SECRET, json.dumps([rows, metadata]))
        self.assertNotIn("uid", metadata["runtime"]["hosts"][0])

    def test_manifest_hash_mismatch_rejects_whole_archive(self):
        self.assert_capture_error(self.archive(corrupt_hash=True), {"EXPORT_INTEGRITY_FAILED"})

    def test_manifest_schema_and_duplicate_members_fail_closed(self):
        target = self.archive()
        with zipfile.ZipFile(target, "a") as archive:
            with warnings.catch_warnings():
                warnings.simplefilter("ignore", UserWarning)
                archive.writestr("manifest.json", b"{}")
        self.assert_capture_error(target, {"ZIP_MEMBER_REJECTED"})

    def test_only_exact_zip_member_names_are_permitted(self):
        for name in ("../outside", "/private-file", "events/../state.json", "unrelated.json"):
            with self.subTest(name=name):
                self.assert_capture_error(self.archive(entries_extra=[(name, SECRET.encode())]),
                                          {"ZIP_MEMBER_REJECTED"})

    def test_symlinks_are_rejected_without_extraction(self):
        entry = zipfile.ZipInfo("events/events-1.jsonl")
        entry.create_system = 3
        entry.external_attr = (stat.S_IFLNK | 0o777) << 16
        self.assert_capture_error(self.archive(entries_extra=[(entry, b"/private/target")]),
                                  {"ZIP_MEMBER_REJECTED"})
        self.assertFalse((self.work / "events").exists())

    def test_compressed_oversize_member_is_rejected_before_decompression(self):
        content = b"x" * (capture.ZIP_LIMITS["events/events-0.jsonl"] + 1)
        target = self.archive(changes={"events/events-0.jsonl": content})
        self.assertLess(target.stat().st_size, len(content))
        self.assert_capture_error(target, {"ZIP_MEMBER_LIMIT"})

    def test_missing_manifest_and_non_zip_fail_without_raw_error_text(self):
        target = self.work / "missing.zip"
        with zipfile.ZipFile(target, "w") as archive:
            archive.writestr("state.json", b"{}")
        self.assert_capture_error(target, {"EXPORT_MANIFEST_INVALID"})
        target.write_text(SECRET)
        self.assert_capture_error(target, {"EXPORT_INVALID"})

    def test_input_size_limit_and_symlink_input_are_rejected(self):
        target = self.archive()
        with self.assertRaises(capture.CaptureError) as caught:
            capture.read_export(target, capture.Privacy(), max_bytes=100)
        self.assertEqual("INPUT_LIMIT_REACHED", caught.exception.code)
        link = self.work / "link.zip"
        link.symlink_to(target)
        self.assert_capture_error(link, {"EXPORT_INVALID"})

    def test_archive_growth_after_stat_still_has_a_read_byte_cap(self):
        target = self.work / "growing.zip"
        target.write_bytes(b"x" * 5000)
        stale = mock.Mock(st_mode=stat.S_IFREG, st_size=1)
        with mock.patch.object(capture.os, "fstat", return_value=stale):
            with self.assertRaises(capture.CaptureError) as caught:
                capture.read_export(target, capture.Privacy(), max_bytes=4096)
        self.assertEqual("INPUT_LIMIT_REACHED", caught.exception.code)

    def test_declared_output_sizes_are_integrity_checked(self):
        target = self.archive()
        with zipfile.ZipFile(target) as archive:
            entries = {entry.filename: archive.read(entry) for entry in archive.infolist()}
        data = json.loads(entries["manifest.json"])
        data["entries"][0]["bytes"] += 1
        entries["manifest.json"] = json.dumps(data).encode()
        with zipfile.ZipFile(target, "w") as archive:
            for name, value in entries.items():
                archive.writestr(name, value)
        self.assert_capture_error(target, {"EXPORT_INTEGRITY_FAILED"})

    def test_record_rotation_order_remains_oldest_first(self):
        target = self.archive(changes={"events/events-3.jsonl": (broker(seq=7) + "\n").encode(),
                                      "events/events-0.jsonl": (broker(seq=9) + "\n").encode()})
        rows, _ = capture.read_export(target, capture.Privacy())
        self.assertEqual([7, 9], [row["seq"] for row in rows])


class BoundedCommandTests(unittest.TestCase):
    def test_both_pipes_are_bounded_before_buffering(self):
        result = capture.command([sys.executable, "-c",
                                  "import os;os.write(1,b'x'*800);os.write(2,b'y'*800)"],
                                 max_bytes=1024, timeout=3)
        self.assertEqual("INPUT_LIMIT", result.error)
        self.assertLessEqual(len(result.stdout) + len(result.stderr), 1024)
        self.assertLessEqual(result.read_bytes, 1025)

    def test_exact_limit_and_nonzero_status_are_not_lost(self):
        result = capture.command([sys.executable, "-c",
                                  "import os;os.write(1,b'x'*1024);raise SystemExit(7)"],
                                 max_bytes=1024, timeout=3)
        self.assertEqual("", result.error)
        self.assertEqual(7, result.code)
        self.assertEqual(1024, len(result.stdout))

    def test_process_timeout_is_bounded_and_no_stderr_is_exposed(self):
        result = capture.command([sys.executable, "-c", "import time;time.sleep(10)"],
                                 timeout=0.1, max_bytes=1024)
        self.assertEqual("TIMEOUT", result.error)
        self.assertEqual("READ_TIMEOUT", capture.failure_state(result, "logcat"))

    def test_denial_disconnect_and_generic_failure_are_distinct(self):
        cases = [
            (capture.Result(1, stderr=b"Permission denied " + SECRET.encode()), "private", "PRIVATE_ACCESS_DENIED"),
            (capture.Result(0, stdout=b"su: permission denied"), "private", "PRIVATE_ACCESS_DENIED"),
            (capture.Result(1, stderr=b"Permission denied"), "logcat", "LOGCAT_ACCESS_DENIED"),
            (capture.Result(1, stderr=b"device offline"), "logcat", "DEVICE_DISCONNECTED"),
            (capture.Result(1, stderr=b"device unauthorized"), "logcat", "DEVICE_UNAUTHORIZED"),
            (capture.Result(1, stderr=SECRET.encode()), "private", "PRIVATE_READ_FAILED"),
            (capture.Result(44), "private", "PRIVATE_LOGS_NOT_CREATED"),
        ]
        for result, source, state in cases:
            self.assertEqual(state, capture.failure_state(result, source))


    def test_successful_log_payload_cannot_signal_transport_denial(self):
        for source, text in [
            ("logcat", logline("stage=client cause=SecurityException note=Permission denied")),
            ("private", broker(detail="stage=client note=Permission denied"))]:
            self.assertEqual("", capture.failure_state(capture.Result(stdout=text.encode()), source))
        self.assertEqual("PRIVATE_INVALID_OUTPUT",
                         capture.failure_state(capture.Result(stdout=b"su: request rejected"), "private"))


class CaptureIntegrationTests(Workspace):
    def args(self, source="logcat", **changes):
        argv = ["--source", source, "--seconds", "0", "--output", str(self.work / "ignored/output")]
        if source != "export":
            argv += ["--serial", "SYNTHETIC-PHONE"]
        args = capture.parser().parse_args(argv)
        for key, value in changes.items():
            setattr(args, key, value)
        return args

    def run_capture(self, args, responses):
        calls, pending = [], list(responses)
        def run(argv, **kwargs):
            calls.append((argv, kwargs))
            if argv[0] == "git":
                return capture.Result(stdout=(COMMIT + "\n").encode() if argv[-1] == "HEAD" else b"")
            if not pending:
                self.fail("Unexpected phone command; no real command is ever invoked")
            item = pending.pop(0)
            return item(argv, kwargs) if callable(item) else item
        output = io.StringIO()
        with mock.patch.object(capture, "ROOT", self.work), mock.patch.object(capture, "command", run), \
                contextlib.redirect_stdout(output), contextlib.redirect_stderr(output):
            status = capture.capture(args)
        manifest = json.loads((args.output / "manifest.json").read_text())
        data = (args.output / "events.jsonl").read_text()
        self.assertFalse(manifest["runtimeAcceptancePassed"])
        return status, manifest, data, calls, output.getvalue()

    def test_default_source_is_logcat_and_has_no_privileged_command(self):
        self.assertEqual("logcat", capture.parser().parse_args([]).source)
        args = self.args()
        result = capture.Result(stdout=(logline("language=ja token=" + SECRET) + "\n").encode())
        status, manifest, data, calls, output = self.run_capture(args, [result])
        self.assertEqual(0, status)
        phone = [args for args, _ in calls if args[0] != "git"]
        self.assertEqual(1, len(phone))
        self.assertEqual(["logcat", "-d", "-t", "1200", "-v", "threadtime", "-s", "AMEnhancer:I", "*:S"], phone[0][3:])
        for forbidden in ("su", "root", "run-as", "shell"):
            self.assertNotIn(forbidden, phone[0])
        self.assertNotIn(SECRET, data + output)
        self.assertNotIn("SYNTHETIC-PHONE", data + output)
        row = json.loads(data)
        self.assertEqual(1, row["capture_seq"])
        self.assertNotIn("seq", row)
        self.assertRegex(manifest["deviceRef"], r"^[a-f0-9]{24}$")
        self.assertIn("device/broker-session/frame", manifest["hashScope"])
        self.assertIn("source-process pseudonyms preserved", manifest["traceReferenceScope"])
        self.assertEqual(0o700, stat.S_IMODE(args.output.stat().st_mode))
        for filename in ("events.jsonl", "manifest.json"):
            self.assertEqual(0o600, stat.S_IMODE((args.output / filename).stat().st_mode))

    def test_editorial_diagnostics_reach_jsonl_without_private_payloads(self):
        detail = ("source_storefront=tr display_storefront=cn actual_storefront=cn "
                  "path=/v1/editorial/{storefront}/groupings language=zh-Hans-CN "
                  "build=" + BUILD + " commit=" + COMMIT)
        unsafe = detail + " title=" + SECRET + " response_body=" + SECRET + " authorization=" + SECRET
        for source in ("logcat", "provider"):
            if source == "logcat":
                payload = logline(unsafe, "CONTENT_CLIENT_REQUEST_OBSERVED") + "\n"
            else:
                payload = ("Result: Bundle[{events=AM_ENHANCER_CONTENT_BEGIN\n" +
                           broker(event="CONTENT_CLIENT_REQUEST_OBSERVED", detail=unsafe) +
                           "\nAM_ENHANCER_CONTENT_END, readOnly=true}]")
            args = self.args(source, output=self.work / ("editorial-" + source))
            status, manifest, data, _, output = self.run_capture(args, [capture.Result(stdout=payload.encode())])
            self.assertEqual(0, status)
            self.assertEqual(detail, json.loads(data)["detail"])
            self.assertEqual(source, json.loads(data)["capture_source"])
            self.assertFalse(manifest["runtimeAcceptancePassed"])
            self.assertNotIn(SECRET, data + output)
            self.assertNotIn("response_body", data)
            self.assertNotIn("authorization", data)


    def test_private_denial_is_terminal_even_with_long_requested_capture(self):
        args = self.args("private", seconds=300)
        status, manifest, data, calls, output = self.run_capture(
            args, [capture.Result(1, stderr=b"Permission denied " + SECRET.encode())])
        self.assertEqual(2, status)
        self.assertEqual("PRIVATE_ACCESS_DENIED", manifest["state"])
        self.assertEqual(1, manifest["readFailures"])
        self.assertEqual("", data)
        self.assertNotIn(SECRET, output)
        self.assertEqual(1, len([call for call, _ in calls if call[0] != "git"]))

    def test_nonzero_private_output_is_not_misclassified_as_success(self):
        status, manifest, data, _, _ = self.run_capture(
            self.args("private"), [capture.Result(1, stdout=(broker() + "\n").encode(), stderr=b"cat failed")])
        self.assertEqual(2, status)
        self.assertEqual("PRIVATE_READ_FAILED", manifest["state"])
        self.assertEqual("", data)

    def test_empty_logcat_is_no_evidence_and_never_hook_failure(self):
        status, manifest, _, calls, _ = self.run_capture(self.args(), [capture.Result()])
        self.assertEqual(2, status)
        self.assertEqual("NO_MATCHING_EVENTS", manifest["state"])
        self.assertEqual(0, manifest["readFailures"])
        self.assertEqual(1, manifest["emptyReads"])
        self.assertEqual(1, len([call for call, _ in calls if call[0] != "git"]))

    def test_export_never_runs_adb_and_keeps_true_broker_sequence(self):
        target = self.archive(changes={"events/events-3.jsonl": (broker() + "\n").encode()})
        status, manifest, data, calls, output = self.run_capture(self.args("export", input=target), [])
        self.assertEqual(0, status)
        self.assertTrue(all(call[0] == "git" for call, _ in calls))
        self.assertEqual("EXPORTED", manifest["state"])
        self.assertEqual(1, manifest["duplicateRecords"])
        self.assertEqual(1, json.loads(data)["seq"])
        self.assertNotIn(SECRET, data + output)
        self.assertIn(BUILD, output)
        self.assertIsNone(manifest["deviceRef"])

    def test_bad_export_errors_do_not_print_source_data(self):
        target = self.work / "bad.zip"
        target.write_text(SECRET)
        status, manifest, data, _, output = self.run_capture(self.args("export", input=target), [])
        self.assertEqual(2, status)
        self.assertEqual("EXPORT_INVALID", manifest["state"])
        self.assertEqual("", data)
        self.assertNotIn(SECRET, output)

    def test_events_output_limit_is_enforced_before_write(self):
        detail = " ".join("%s=%s" % (key, "a" * 90) for key in sorted(capture.TOKENS))
        content = "\n".join(logline(detail + " count=" + str(i)) for i in range(8)).encode()
        args = self.args(max_bytes=4096)
        status, manifest, data, _, _ = self.run_capture(args, [capture.Result(stdout=content)])
        self.assertEqual(2, status)
        self.assertEqual("CAPTURE_LIMIT_REACHED", manifest["state"])
        self.assertGreater(manifest["records"], 0)
        self.assertLessEqual(len(data.encode()), 4096)

    def test_input_limit_drops_partial_untrusted_read(self):
        status, manifest, data, _, output = self.run_capture(
            self.args(), [capture.Result(stdout=SECRET.encode(), error="INPUT_LIMIT")])
        self.assertEqual(2, status)
        self.assertEqual("INPUT_LIMIT_REACHED", manifest["state"])
        self.assertEqual("", data)
        self.assertNotIn(SECRET, output)

    def test_total_input_budget_limits_the_next_read(self):
        clock = [0.0]
        first = (logline() + "\n").encode()
        first += b"\n" * (4000 - len(first))
        def remaining(argv, options):
            self.assertEqual(96, options["max_bytes"])
            return capture.Result(stdout=b"x" * 96, error="INPUT_LIMIT", read_bytes=97)
        args = self.args(seconds=10, interval=1, max_input_bytes=4096, max_total_input_bytes=4096)
        with mock.patch.object(capture.time, "monotonic", lambda: clock[0]), \
                mock.patch.object(capture.time, "sleep", lambda value: clock.__setitem__(0, clock[0] + value)):
            status, manifest, _, calls, _ = self.run_capture(
                args, [capture.Result(stdout=first), remaining])
        self.assertEqual(2, status)
        self.assertEqual("INPUT_LIMIT_REACHED", manifest["state"])
        self.assertEqual(4097, manifest["inputBytes"])
        self.assertEqual(2, len([call for call, _ in calls if call[0] != "git"]))

    def test_multiple_or_unauthorized_phones_never_trigger_private_read(self):
        for body, expected in [
                (b"List of devices attached\nFIRST device\nSECOND device\n", "MULTIPLE_PHONES_REQUIRE_SELECTION"),
                (b"List of devices attached\nFIRST unauthorized\n", "DEVICE_UNAUTHORIZED")]:
            with self.subTest(state=expected):
                args = self.args("private", serial=None, output=self.work / expected)
                status, manifest, _, calls, _ = self.run_capture(args, [capture.Result(stdout=body)])
                self.assertEqual(2, status)
                self.assertEqual(expected, manifest["state"])
                phone = [call for call, _ in calls if call[0] != "git"]
                self.assertEqual([["adb", "devices"]], phone)

    def test_discovery_ignores_emulators_and_unselected_network_transports(self):
        args = self.args(serial=None)
        devices = capture.Result(stdout=b"List of devices attached\nemulator-5554 device\n10.0.0.1:5555 device\n")
        status, manifest, _, calls, _ = self.run_capture(args, [devices])
        self.assertEqual(2, status)
        self.assertEqual("WAITING_DEVICE", manifest["state"])
        self.assertEqual([["adb", "devices"]], [call for call, _ in calls if call[0] != "git"])

    def test_capture_local_device_ref_changes_between_runs(self):
        first = self.run_capture(self.args(), [capture.Result(stdout=(logline() + "\n").encode())])
        second = self.run_capture(self.args(output=self.work / "second"),
                                  [capture.Result(stdout=(logline() + "\n").encode())])
        self.assertNotEqual(first[1]["deviceRef"], second[1]["deviceRef"])

    def test_cli_validation_runs_before_any_command(self):
        invalid = [
            ["--source", "export"], ["--input", "anything.zip"],
            ["--source", "export", "--input", "anything.zip", "--serial", "phone"],
            ["--serial", "emulator-5554"], ["--seconds", "nan"],
            ["--max-input-bytes", "8192", "--max-total-input-bytes", "4096"]]
        with mock.patch.object(capture, "command") as commands:
            for argv in invalid:
                with self.subTest(argv=argv), contextlib.redirect_stderr(io.StringIO()), self.assertRaises(SystemExit):
                    capture.main(argv)
            commands.assert_not_called()


if __name__ == "__main__":
    unittest.main()
