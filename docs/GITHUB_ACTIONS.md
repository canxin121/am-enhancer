# GitHub Actions build

The reusable build workflow lives in the public repository `canxin121/am-enhancer-releases`, pinned to a full commit. The private repository calls it with the job-scoped `GITHUB_TOKEN` (contents write only to attach verified outputs to the existing private Release); no cross-repository deploy key, account token or signing keystore is uploaded to GitHub.

Start from this private repository’s **Actions → Build APK → Run workflow**, or push source/build changes to `main`. It compiles `arm64-v8a`, `armeabi-v7a`, and `x86_64`, runs Java/native tests, checks native and APK 16KB alignment, and attaches a unique private build ZIP containing only an unsigned APK and validation metadata to the existing v0.1.0 Release.

```bash
gh workflow run android-build.yml --repo canxin121/am-enhancer --ref main
gh run list --repo canxin121/am-enhancer --workflow android-build.yml
gh release download v0.1.0 --repo canxin121/am-enhancer --pattern "*runRUN_ID*-unsigned.zip" --dir /path/to/artifacts
unzip /path/to/artifacts/*runRUN_ID*-unsigned.zip -d /path/to/extracted
bash tools/sign_ci_artifact.sh /path/to/extracted
```

The signing command verifies the source commit and binary hashes, then uses the same local AM Enhancer certificate as `build.sh`. It verifies v2 and v3 signatures, 16 KiB alignment and that every APK payload entry matches the unsigned build. The key and password file stay on the signing machine. See [Build and version lock](BUILD.md).

No source archive or build cache is uploaded. Workflow execution and artifacts belong to the private caller, so build details do not become public merely because the reusable YAML is public. This uses the caller’s GitHub Actions quota; no spending limit or paid product is enabled automatically.

Public APK publication is a separate action and does not gate compilation. The version stays `0.1.0 / 4008`; source commit and artifact SHA-256 identify builds.

Updater/UI changes currently being developed in the server worktree are separate from this CI enablement commit and are not assumed tested or released by the CI success.

Actions Artifact storage was already full. Build delivery therefore uses a uniquely named ZIP on the existing private Release. No unrelated artifacts, previous signed APKs, tags, spending limits or quota settings are changed.

## Verified run

GitHub-hosted run [40464093668](https://github.com/canxin121/am-enhancer/actions/runs/40464093668) completed successfully using private source commit `169a9e7aed0fc2b598103f78b3809309c8072372` and public pipeline commit `60d50a3708364ab181c583c15bf1e9738ca7a0f6`. All three ABIs and Java/native tests passed.

The private Release ZIP was downloaded and checked against GitHub’s asset SHA-256. Local signing used the existing certificate, and all APK ZIP payload entries were compared before/after signing. The signature step did not recompile application code. Signed APK SHA-256: `81110b5aa2929cafea2c99d1df94c447f8e7a69d633cec61c4641adfd4ba9211`. A public-repository Release draft holds the signed test deliverable; it is not a public update feed entry.

See `verification/ci-build-40464093668.json` for the source/run/artifact identities. Application runtime changes still in the local worktree were deliberately not included in this infrastructure-only build.
