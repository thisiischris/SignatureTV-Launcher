# Signature TV Launcher

## Secret scanning (pre-push)

A `pre-push` hook runs [gitleaks](https://github.com/gitleaks/gitleaks) **8.30.1** on only the commits you're pushing and blocks the push if it finds likely secrets (values are always redacted). Any other gitleaks version is rejected.

**One-time setup:** `sh scripts/setup-githooks.sh` — sets `core.hooksPath=.githooks` and, if needed, downloads gitleaks 8.30.1 from the official GitHub release, verifies its pinned SHA-256 and installs it to `~/.local/bin` (override with `GITLEAKS_INSTALL_DIR`; `SKIP_GITLEAKS_INSTALL=1` sets only the hooks path).

**False positive?** Add a narrow, anchored *value* regex to `[allowlist] regexes` in `.gitleaks.toml` (or a `gitleaks:allow` comment on the line). Never allowlist paths — gitleaks skips those files entirely. `.gitleaks.toml` is the vendored gitleaks v8.30.1 default config with its global path allowlist removed, so lockfiles (`package-lock.json`, `yarn.lock`, `go.sum`, …), `node_modules/` and `.env.example` are scanned too; when bumping the pinned gitleaks version, re-vendor it (see the header in that file).

**Emergency bypass:** `SKIP_SECRET_SCAN=1 git push` (prints a warning; rotate anything real that slips through).

**Self-test:** `sh scripts/test-secret-scan-hook.sh` (scratch repo; prints PASS/FAIL per case).

## Build

`bash build.sh` builds and signs the APK `shieldhome.apk` with `shieldhome/key.jks` (password from `SHIELDHOME_KEYSTORE_PASS`). Pinned Maven libraries listed in `shieldhome/libs.txt` are verified by SHA-256, and R8 shrinks them into the app. `bash build.sh --install` also installs it on the Shield.

### Dev build

`bash build.sh --dev` builds `shieldhome-dev.apk`: package `com.signatureapps.signaturetv.dev`, label "Signature TV Dev", same signing key. It installs alongside the Play release for day-to-day testing. `build.sh` generates `shieldhome/out/genflags/BuildFlags.java`; only dev builds set `BuildFlags.DEV=true`, which makes the paid unlock owned and skips Play Billing. `--dev` cannot be combined with `--aab`.

### Play App Bundle (.aab)

`bash build.sh --aab` builds the signed APK and then a signed, Play-ready Android App Bundle:

1. `aapt2 link --proto-format` produces the proto-format manifest and resources a bundle stores.
2. The manifest, resources and `classes.dex` are arranged in base-module layout (`base/manifest/`, `base/res/`, `base/resources.pb`, `base/dex/`) and packed with `jar`.
3. `bundletool build-bundle` builds the bundle, and `jarsigner` signs it with the same `key.jks` (alias `k`).
4. The script checks the signature, runs `bundletool validate`, and runs `bundletool build-apks --mode=universal`, then checks that the universal APK exists and verifies.

bundletool 1.18.3 is downloaded from the official GitHub release into `../tools/` (next to the repo) if missing, and its SHA-256 is checked. Override with `BUNDLETOOL_JAR`. The output defaults to `../signature-tv-<versionName>.aab` (next to the repo, e.g. `/workspace/signature-tv-1.0.aab`); override with `SHIELDHOME_AAB`. Nothing is uploaded.
