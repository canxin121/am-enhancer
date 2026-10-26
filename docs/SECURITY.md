# Security and repository boundaries

Only the installed `com.apple.android.music` UID and the module UID may call the broker. Fixed Apple certificate pinning remains disabled at the user's request; this is compatibility policy, not publisher authenticity verification.

Native settings controls use `hostSettings` with a fixed operation allowlist. Device authorization remains a system USB permission request under the module identity. Export/USB system handoffs use immutable, one-shot, non-exported component PendingIntents with a short-lived nonce. API36+ sending uses ALLOW_IF_VISIBLE; no global background-start privilege or overlay is added. The existing direct log-history endpoints remain module-only; deliberately exposed host-settings operations are the user-facing path.

No data is uploaded automatically. Local logs are bounded and scrubbed. The host can deliberately invoke settings operations because it is the trusted app hosting these controls; an unrelated app UID cannot gain access by supplying a package string.

Repository must remain private. Never stage signing keys, tokens, Apple APKs/decompiled implementation, SDK/NDK/emulator images, private runtime logs or fonts. Build artifacts are excluded from Git and only signed deliverables are attached to the private release. Full GPL/LGPL corresponding source and notices remain available.
