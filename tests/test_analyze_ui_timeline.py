#!/usr/bin/env python3
import importlib.util
import json
import pathlib
import tempfile
import unittest

ROOT=pathlib.Path(__file__).resolve().parents[1]/"tools"
spec=importlib.util.spec_from_file_location("ui_analysis",ROOT/"analyze_ui_timeline.py")
A=importlib.util.module_from_spec(spec);spec.loader.exec_module(A)
RUN="1"*24
BUILD="a"*64
COMMIT="b"*40

def frame(n,at,cjk=0,fp=None,partial=False,omit_end=False,omit_row=False,skipped=0,progress=0):
    fp=fp or ("c"*24 if cjk else "d"*24)
    header={"event":"sample","run":RUN,"sample":n,"sampleElapsedMs":at,"sampleEndElapsedMs":at+20,
        "readDurationMs":20,"state":"READY","listCount":1,"rowCount":1,"cjkRowCount":int(cjk>0),
        "fieldCount":1,"charCount":3,"cjkCount":cjk,"progressBarCount":progress,"fingerprint":fp,
        "stableMs":999999,"partial":partial,"visitedNodes":4,"skippedIntervals":skipped,"title":"PRIVATE_RAW_TITLE"}
    row={"event":"row","run":RUN,"sample":n,"row":0,"part":0,"parts":1,"list":0,"bounds":[0,20,100,60],
        "charCount":3,"cjkCount":cjk,"fieldCount":1,"progressBarCount":0,"partial":partial,
        "fingerprint":fp,"fields":[{"id":"com.apple.android.music:id/title","bounds":[1,21,99,59],
        "charCount":3,"cjkCount":cjk,"textHash":fp,"truncated":False,"text":"PRIVATE_TEXT"}]}
    rows=[header]
    if not omit_row:rows.append(row)
    if not omit_end:rows.append({"event":"sample_end","run":RUN,"sample":n,"sampleElapsedMs":at,"rows":1,"fingerprint":fp})
    return rows

def perf(seq,at,started,session="2"*16,build=BUILD,active=0):
    detail=(f"session={session} build={build} commit={COMMIT} snapshot_seq={seq} "
        f"sample_start_ms={at} sample_end_ms={at+2} source_requests={started-1} name_cache_hits=5 "
        f"http_started={started} http_completed={started-active} http_active={active} http_peak=20 "
        "foreground_transport_peak=25 visible_running=0 visible_queued=0 http_ready=true "
        "http_tracking_dropped=0 http_hook_errors=0 scope_unchanged=true private_title=PRIVATE_PERF_TEXT")
    return {"event":"CONTENT_PERFORMANCE_SNAPSHOT","detail":detail}

class TimelineTests(unittest.TestCase):
    def analyze(self,rows,perf_rows=None):
        with tempfile.TemporaryDirectory() as work:
            work=pathlib.Path(work)
            timeline=work/"timeline.log";action=work/"action.json"
            timeline.write_text("\n".join("10-30 12:00:00.000 1 2 I AMEnhancerUIProbe: "+json.dumps(x) for x in rows)+"\n")
            action.write_text(json.dumps({"actionWindowStartMs":1000,"actionWindowEndMs":1020,"expectedBuild":BUILD,"privateTitle":"PRIVATE_ACTION"}))
            p=None
            if perf_rows is not None:
                p=work/"perf.jsonl";p.write_text("\n".join(json.dumps(x) for x in perf_rows)+"\n")
            return A.analyze(timeline,action,p)

    def test_conservative_first_observation_bracket_and_privacy(self):
        rows=frame(1,800,0)+frame(2,1100,0)+frame(3,1250,1)
        report=self.analyze(rows);run=report["runs"][0];first=run["firstObservedCjk"]
        self.assertEqual("OBSERVED_ZERO_TO_HAN_TRANSITION",first["status"])
        self.assertEqual([1100,1270],first["bracket"]["observationBracketMs"])
        self.assertEqual([80,270],first["bracket"]["relativeToActionMs"])
        self.assertEqual([230,270],first["firstWhollyPostActionPositiveObservation"]["relativeToActionMs"])
        self.assertNotIn("PRIVATE",json.dumps(report))

    def test_preexisting_cjk_is_not_new_appearance_or_translation(self):
        report=self.analyze(frame(1,800,1)+frame(2,1100,1))
        first=report["runs"][0]["firstObservedCjk"]
        self.assertEqual("ALREADY_PRESENT_BEFORE_ACTION",first["status"])
        self.assertNotIn("bracket",first)

    def test_incomplete_positive_is_excluded(self):
        report=self.analyze(frame(1,800,0)+frame(2,1100,1,omit_row=True)+frame(3,1250,1))
        run=report["runs"][0]
        self.assertEqual(1,run["integrity"]["incompleteSamples"])
        self.assertEqual(3,run["firstObservedCjk"]["firstWhollyPostActionPositiveObservation"]["sample"])
        self.assertTrue(run["firstObservedCjk"]["bracket"]["gapOrInvalidSampleBetween"])

    def test_stability_is_derived_not_trusted_and_join_is_only_observation(self):
        rows=frame(1,800,0)
        for n,at in enumerate((1100,1250,1400,1550,1700,1850),2):rows+=frame(n,at,1)
        report=self.analyze(rows,[perf(1,700,10),perf(2,1800,74)])
        stable=report["runs"][0]["finalStableObservation"]
        self.assertEqual(730,stable["conservativeStableSpanMs"])
        self.assertTrue(stable["meetsThreshold"])
        group=report["performance"]["groups"][0]
        self.assertEqual(64,group["counterDeltasBetweenSamples"]["http_started"])
        self.assertEqual({"before":20,"after":20},group["processHighWaterMarks"]["http_peak"])
        self.assertTrue(group["jointObservation"]["zeroHttpAndVisibleTaskGauges"])
        self.assertIn("Co-observations",group["jointObservation"]["meaning"])
        self.assertNotIn("PRIVATE",json.dumps(report))

    def test_process_build_groups_never_merge_and_resets_are_not_negative_requests(self):
        rows=frame(1,800,0)+frame(2,1100,1)+frame(3,1400,1)
        p=[perf(1,700,30),perf(2,1300,10),perf(1,700,1,session="3"*16,build="e"*64),perf(2,1300,50,session="3"*16,build="e"*64)]
        report=self.analyze(rows,p)
        groups=report["performance"]["groups"]
        self.assertEqual(2,len(groups))
        correct=next(x for x in groups if x["matchesExpectedIdentity"])
        self.assertIn("http_started",correct["decreasedOrResetCounters"])
        self.assertNotIn("http_started",correct["counterDeltasBetweenSamples"])

    def test_skipped_or_partial_frames_break_stable_interval(self):
        rows=frame(1,800,0)+frame(2,1100,1)+frame(3,1250,1)+frame(4,1700,1,skipped=2)+frame(5,1850,1,partial=True)
        run=self.analyze(rows)["runs"][0]
        self.assertEqual(2,run["sampling"]["declaredSkippedIntervals"])
        self.assertFalse(run["finalStableObservation"]["meetsThreshold"])
        self.assertFalse(run["finalStableObservation"]["trailingFrameIsThisSegment"])

    def test_missing_finish_and_end_are_reported(self):
        run=self.analyze(frame(1,800,0)+frame(2,1100,1,omit_end=True))["runs"][0]
        self.assertEqual(0,run["integrity"]["finishRecords"])
        self.assertEqual(1,run["integrity"]["incompleteSamples"])
        self.assertEqual("NOT_OBSERVED",run["firstObservedCjk"]["status"])

if __name__=="__main__":unittest.main()
