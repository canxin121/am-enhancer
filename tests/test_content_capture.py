#!/usr/bin/env python3
"""Privacy/rotation regressions for the physical-device diagnostic collector."""
import importlib.util
import json
from pathlib import Path
import unittest

root = Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location("capture", root / "tools/capture_content_language.py")
capture = importlib.util.module_from_spec(spec)
spec.loader.exec_module(capture)


class CaptureTests(unittest.TestCase):
    def row(self, **changes):
        value = {"event": "CONTENT_REQUEST_OBSERVED", "session": "abcd1234-abcd1234", "seq": 1,
                 "source": "host", "pid": 456, "wall_ms": 123, "detail": "language=ja stage=client"}
        value.update(changes)
        return json.dumps(value)

    def test_only_relevant_events_and_allowlisted_fields(self):
        row = capture.selected_record(self.row(password="never-write-this", uid=10001, account="never-write-this"))
        self.assertNotIn("never-write-this", json.dumps(row))
        self.assertNotIn("uid", row)
        self.assertIsNone(capture.selected_record(self.row(event="USER_LIBRARY_DUMP")))

    def test_detail_does_not_export_credentials_content_or_raw_ids(self):
        detail = capture.safe_detail("stage=client token=secret authorization=Bearer Cookie=secret "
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

    def test_rotation_deduplicates_by_session_and_sequence(self):
        seen = capture.Seen(limit=2)
        first = capture.selected_record(self.row())
        second = capture.selected_record(self.row(seq=2))
        restarted = capture.selected_record(self.row(session="ffff1234-ffff1234"))
        self.assertTrue(seen.accept(first))
        self.assertFalse(seen.accept(first))
        self.assertTrue(seen.accept(second))
        self.assertTrue(seen.accept(restarted))
        self.assertEqual(2, len(seen.keys))

    def test_partial_and_invalid_records_are_discarded(self):
        for line in ("{partial", "[]", self.row(seq="1"), self.row(session="user@example.org"), "x" * 20000):
            self.assertIsNone(capture.selected_record(line))

    def test_input_and_detail_are_bounded(self):
        detail = capture.safe_detail(" ".join(["reason=" + "a" * 500] * 100))
        self.assertLessEqual(len(detail), 4096)

    def test_build_identity_is_preserved_without_other_log_contents(self):
        row = capture.selected_record(self.row(event="RUNTIME_BOUND", detail="loaded=" + "a" * 64 + " installed=" + "b" * 64))
        self.assertIn("loaded=" + "a" * 64, row["detail"])
        self.assertIn("installed=" + "b" * 64, row["detail"])


if __name__ == "__main__":
    unittest.main()
