# Security and repository boundaries

Only the installed `com.apple.android.music` UID and the module UID may call the broker. Fixed Apple certificate pinning remains disabled at the user's request; this is compatibility policy, not publisher authenticity verification.

Native settings controls use `hostSettings` with a fixed operation allowlist. Device authorization remains a system USB permission request under the module identity. Export/USB system handoffs use immutable, one-shot, non-exported component PendingIntents with a short-lived nonce. API36+ sending uses ALLOW_IF_VISIBLE; no global background-start privilege or overlay is added. The existing direct log-history endpoints remain module-only; deliberately exposed host-settings operations are the user-facing path.

No data is uploaded automatically. Local logs are bounded and scrubbed. The host can deliberately invoke settings operations because it is the trusted app hosting these controls; an unrelated app UID cannot gain access by supplying a package string.

Repository must remain private. Never stage signing keys, tokens, Apple APKs/decompiled implementation, SDK/NDK/emulator images, private runtime logs or fonts. Build artifacts are excluded from Git and only signed deliverables are attached to the private release. Full GPL/LGPL corresponding source and notices remain available.

## Explicit visibility bootstrap

HostBootstrapActivity is exported for an explicit startActivityForResult from an app that cannot yet resolve the provider. It has no intent filter, launcher or settings UI, rejects a missing or non-Apple OS-supplied calling package/activity, and ignores caller extras/referrer. It grants only READ plus PERSISTABLE for the exact control URI to the installed Apple package. The UID check in ConfigProvider remains mandatory. This does not grant physical USB access, enable output or give an unrelated app a route into diagnostics. Source checks and a no-queries unrelated probe verify spoofed package extras are rejected. No forceQueryable/system-package trick or QUERY_ALL_PACKAGES permission is used.

The earlier settings fixture query declaration has been removed. Tests now include a plain independently signed Activity without query declarations or instrumentation, cold failure, repair, process restart and actual reboot persistence.
