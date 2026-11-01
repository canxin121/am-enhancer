#!/usr/bin/env python3
"""Cumulative frames must survive the production privacy/capture boundary."""
import importlib.util
import pathlib
import subprocess
import tempfile
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location("content_performance_capture", ROOT / "tools/capture_content_language.py")
CAPTURE = importlib.util.module_from_spec(spec)
spec.loader.exec_module(CAPTURE)
EVENT = "CONTENT_PERFORMANCE_SNAPSHOT"
BUILD = "a" * 64
COMMIT = "b" * 40

def frame(seq=1, session="1234567890abcdef", build=BUILD):
    return (f"session={session} build={build} commit={COMMIT} counters=process_total "
            f"snapshot_seq={seq} sample_start_ms=1000 sample_end_ms=1002 "
            "source_requests=4294967301 name_cache_hits=23 foreground_transport_peak=17 "
            "foreground_transport_leases=4 foreground_transport_limit=32 shared_transport_leases=4 "
            "shared_transport_peak=17 shared_transport_limit=32 visible_running=3 "
            "visible_lanes=16 visible_queued=7 visible_fetches=51 visible_activations=48 "
            "visible_failures=2 loaded_records=48 projection_hits=125 cache_bytes=8192 "
            "cache_quota=1048576 storage_available=true storage_warning=false runtime_error=false "
            "http_created=74 http_enqueued=70 http_queued=6 http_created_pending=4 "
            "http_started=64 http_completed=60 http_active=4 http_peak=21 http_async_started=62 "
            "http_sync_started=2 http_tracking_dropped=0 http_hook_errors=0 http_pool_size=8 "
            "http_client_pools=1 http_route_count=67 http_route_failures=0 http_ready=true http_pool_ready=true")

class PerformanceCaptureTests(unittest.TestCase):
    def test_exact_cumulative_fields_are_not_silently_discarded(self):
        self.assertEqual(frame(), CAPTURE.safe_detail(frame(), EVENT))

    def test_unknown_private_fields_and_invalid_numbers_are_excluded(self):
        detail = CAPTURE.safe_detail(frame() + " title=PRIVATE_TITLE account=PRIVATE_ACCOUNT resource_id=12345 token=PRIVATE_TOKEN lyrics=PRIVATE_LYRICS", EVENT)
        self.assertEqual(frame(), detail)
        self.assertEqual("source_requests=redacted", CAPTURE.safe_detail("source_requests=9223372036854775808", EVENT))
        self.assertEqual("shared_transport_peak=redacted", CAPTURE.safe_detail("shared_transport_peak=PRIVATE_VALUE", EVENT))
        self.assertEqual("storage_warning=redacted", CAPTURE.safe_detail("storage_warning=PRIVATE_PATH", EVENT))

    def test_logcat_overlap_preserves_process_build_and_sample_identity(self):
        privacy = CAPTURE.Privacy(b"p" * 32)
        def line(detail):
            return CAPTURE.selected_logcat("10-30 12:00:00.000 120 121 I AMEnhancer: event=" + EVENT + " " + detail, privacy)
        first, second = line(frame(1)), line(frame(2))
        other_process = line(frame(1, session="fedcba0987654321"))
        other_build = line(frame(1, build="c" * 64))
        overlap = CAPTURE.LogcatOverlap()
        self.assertEqual(1, len(overlap.accept([first])))
        self.assertEqual([], overlap.accept([first]))
        rows = overlap.accept([first, second, other_process, other_build])
        self.assertEqual(3, len(rows))
        self.assertEqual([frame(2), frame(1, session="fedcba0987654321"), frame(1, build="c" * 64)], [x["detail"] for x in rows])

    def test_provider_formatter_preserves_the_same_frame(self):
        text = frame()
        java = '''package cn.cxits.amenhancer;
public final class PerformancePrivacyFixture {
 public static void main(String[] args) {
  String raw = "''' + text + '''";
  String clean = ContentLanguageAdbDiagnostics.cleanDetail(raw + " title=PRIVATE_TITLE token=PRIVATE_TOKEN account=PRIVATE_ACCOUNT", "CONTENT_PERFORMANCE_SNAPSHOT");
  if (!raw.equals(clean)) throw new AssertionError("Cumulative fields were lost at Provider privacy boundary: " + clean);
  if (ContentLanguageAdbDiagnostics.allowedCaller(10001, 10002)) throw new AssertionError("Unrelated caller gained access");
 }
}'''
        with tempfile.TemporaryDirectory(prefix="ame-performance-privacy-") as temp:
            source = pathlib.Path(temp) / "PerformancePrivacyFixture.java"
            source.write_text(java)
            subprocess.run(["javac", "--release", "8", "-d", temp, str(ROOT / "app/src/main/java/cn/cxits/amenhancer/ContentLanguageAdbDiagnostics.java"), str(source)], check=True, capture_output=True, text=True)
            result = subprocess.run(["java", "-cp", temp, "cn.cxits.amenhancer.PerformancePrivacyFixture"], capture_output=True, text=True)
            self.assertEqual(0, result.returncode, result.stdout + result.stderr)

if __name__ == "__main__":
    unittest.main()
