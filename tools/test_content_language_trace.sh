#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p build
trace_work="$(mktemp -d build/content-language-trace.XXXXXX)"
trap 'rm -rf "$trace_work"' EXIT
mkdir -p "$trace_work/classes"
javac --release 8 -d "$trace_work/classes" \
 app/src/main/java/cn/cxits/amenhancer/ContentLanguageTrace.java \
 tests/ContentLanguageTraceTests.java
java -cp "$trace_work/classes" cn.cxits.amenhancer.ContentLanguageTraceTests
