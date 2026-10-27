# GitHub Actions build

The reusable build workflow lives in the public repository `canxin121/amhifi-releases`, pinned to a full commit. The private repository calls it with the job-scoped read-only `GITHUB_TOKEN`; no cross-repository deploy key, account token or signing keystore is uploaded to GitHub.

Start from this private repository’s **Actions → Build APK → Run workflow**, or push source/build changes to `main`. It compiles `arm64-v8a`, `armeabi-v7a`, and `x86_64`, runs Java/native tests, checks native and APK 16KB alignment, and uploads a private artifact containing only an unsigned APK and validation metadata.

```bash
gh workflow run android-build.yml --repo canxin121/apple-music-usb-hifi --ref main
gh run list --repo canxin121/apple-music-usb-hifi --workflow android-build.yml
gh run download RUN_ID --repo canxin121/apple-music-usb-hifi --dir /path/to/artifacts
bash tools/sign_ci_artifact.sh /path/to/the/artifact-directory
```

The signing command verifies the exact source commit, binary hashes and original signing identity. It does not recompile or alter the ZIP payload. The existing local key is required. Do not install unsigned output or create a new signing key.

No source archive or build cache is uploaded. Workflow execution and artifacts belong to the private caller, so build details do not become public merely because the reusable YAML is public. This uses the caller’s GitHub Actions quota; no spending limit or paid product is enabled automatically.

Public APK publication is a separate action and does not gate compilation. The version stays `0.1.0 / 4008`; source commit and artifact SHA-256 identify builds.

Updater/UI changes currently being developed in the server worktree are separate from this CI enablement commit and are not assumed tested or released by the CI success.
