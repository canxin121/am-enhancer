#!/usr/bin/env python3
"""Compile real Android UI code and test its source-feedback decisions.

This executes pure decision methods only; it is not a device UI or native
renderer acceptance test. The Android API jar is supplied by build.sh.
"""
from pathlib import Path
import argparse
import os
import shutil
import subprocess

parser = argparse.ArgumentParser()
parser.add_argument("android_jar", type=Path)
args = parser.parse_args()
if not args.android_jar.is_file():
    parser.error("An existing Android platform android.jar is required")
base = Path("build/content-lyrics-fixtures/classes")
if not base.is_dir():
    parser.error("Run test_content_lyrics_fixtures.py first")
classes = Path("build/lyrics-feedback-fixtures/classes")
classes.mkdir(parents=True, exist_ok=True)
module = Path("app/src/main/java/cn/cxits/amenhancer")
sources = [
    module / "ContentLanguageExternalLyricsUi.java",
    module / "ContentLanguageSourcePicker.java",
    Path("tests/ContentLanguageLyricsFeedbackTests.java"),
]
classpath = os.pathsep.join((str(args.android_jar), str(base)))
compiler = [shutil.which("javac")] if shutil.which("javac") else ["java", "com.sun.tools.javac.Main"]
subprocess.run(
    compiler + ["--release", "8", "-encoding", "UTF-8", "-cp", classpath,
                "-d", str(classes), *map(str, sources)],
    check=True,
)
subprocess.run(
    ["java", "-cp", os.pathsep.join((str(classes), str(args.android_jar), str(base))),
     "cn.cxits.amenhancer.ContentLanguageLyricsFeedbackTests"],
    check=True,
)
