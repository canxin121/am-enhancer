# Read-only UI timing observer

This is a separate, self-targeted instrumentation APK:
cn.cxits.amenhancer.uiprobe. It does not change the AM Enhancer APK or its
instrumentation package. It has no launcher, Activity, service, receiver, audio,
network or storage permission. It uses normal Android instrumentation
UiAutomation, with FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES. Only the observer's
own automation-service info enables FLAG_REPORT_VIEW_IDS; user services and
system settings are untouched.

The observer never injects input, starts playback, changes routes, launches or
stops Apple Music, takes screenshots, or changes either application's data.
The operator separately preserves the device's media-volume and playback gates.
Do not run it in parallel with another UIAutomation/uiautomator session.

## Build and run

Build only an unsigned observer using existing local SDK tools:

~~~sh
python3 tools/ui-observer/build.py \
  --out build/device-live/ui-observer-build-UNIQUE
~~~

Use normal authorized APK signing outside this helper. Verify the independent
observer package before installation; the module's fixed-package signer helper
must not be altered to accept another package.

Start a dedicated AMEnhancerUIProbe:I logcat capture **before** instrumentation.
Do not clear logcat or capture unrelated tags. The example below selects the
authorized physical phone explicitly; it neither clicks nor starts media:

~~~sh
adb -s FE7LRWHUSGJ759DM shell am instrument -w -r \
  -e duration_ms 45000 \
  -e list_ids com.apple.android.music:id/search_results_recyclerview \
  -e field_ids com.apple.android.music:id/title,com.apple.android.music:id/subtitle \
  cn.cxits.amenhancer.uiprobe/.UiObserver
~~~

For the verified Top Songs container, substitute
com.apple.android.music:id/room_epoxy_recycler. The search landing recycler and
tab layout are not result lists. Only exact, observed list and field IDs should
be passed; an empty result is not permission to widen collection to all text.
Instrumentation is testOnly; installation must follow normal Android test APK
installation and signing rules.

## Evidence and limitations

The period is 150 ms and duration is restricted to 1–90 seconds. An observer-only
watchdog finishes instrumentation at its deadline. A slow accessibility read
skips intervals instead of emitting a burst; readDurationMs,
sampleEndElapsedMs and skippedIntervals disclose this.

All time fields are Android SystemClock.elapsedRealtime() milliseconds.
Compare each observation window [sampleElapsedMs, sampleEndElapsedMs] with the
separately recorded ADB /proc/uptime action time. Sampling is not an atomic
screen snapshot, and first-observed timing has at least the sampling/read
uncertainty. Already-Chinese text before an action is a baseline, not a new
successful translation.

Each sample emits a sample header, zero or more numbered row parts and a
sample_end marker to AMEnhancerUIProbe. Preserve the entire dedicated stream.
Reassemble by run, sample, row, part and parts; missing rows/parts or end markers
mean an incomplete frame. Instrumentation results contain a bounded summary,
not the whole timeline.

Only explicitly permitted title/subtitle fields are read. Raw text exists
transiently in process memory and is never written to logs or files. Output
contains exact permitted resource IDs, bounds, Unicode code-point counts, Han
code-point counts and 96-bit SHA-256 prefixes using a fresh 256-bit in-memory
salt per observer run. The salt is never exported. Hashes are comparable only
within the same run. No content descriptions, account fields, screenshots,
tokens or raw lyrics are collected.

Traversal is bounded to 1,200 nodes, 40 levels, 64 visible rows and 16 allowed
fields per row. Text over 4,096 UTF-16 units is marked truncated; depth, node or
row limits and incomplete reads produce partial=true. Do not treat a partial
or missing frame as an entire-screen result.

cjkRowCount measures rows containing a Han character in an approved field. It
does not distinguish simplified/traditional Chinese from Japanese Han script,
prove official localization, or identify which field was newly translated.
stableMs measures unchanged visible-field hashes and bounds. A stable screen
does not prove all network requests have completed; combine it with the same
host BuildStamp's HTTP/visible-task counters and separate safe text verification.

The sample header also reports `scrollForwardListCount` and `scrollBackwardListCount`, read from the allowed list nodes' native accessibility actions. These counters describe the observed scrolling boundary only; they do not enumerate unseen catalog items or perform a scroll.

Each observed row includes `nativeRowIndex` when Android supplies collection-item metadata, or `-1` when unavailable. This exposes no resource identity and can support a within-run scroll-anchor check independently of translated text hashes.
