# Build and test

Everything needed is in this repository or is downloaded by Gradle and npm. No keys, credentials or private files are required.

| Tool | Verified version |
| --- | --- |
| JDK | 21.0.11 |
| Android SDK | Platform 37, Build-Tools 36.0.0 |
| Gradle | 9.4.1, downloaded and checked by the wrapper |
| Android Gradle Plugin | 9.2.0 (built-in Kotlin 2.2.10) |
| Node.js and npm | Node 22.13 or later |

Set `JAVA_HOME` and `ANDROID_HOME`, or create `apps/android/local.properties` with `sdk.dir=…`.

## 1. Clone

A plain clone is enough: the repository's `.gitattributes` checks text out with LF line endings whatever your `core.autocrlf` is, so byte-identical results need no special options (from 0.9.2). The Android Gradle Plugin rejects non-ASCII paths on Windows, so clone into a path without accents:

```sh
git clone <repository> glancenative
cd glancenative
npm ci
```

`npm ci` goes first: some Android tests run the plugin's real client. It downloads the Even Hub SDK (MIT, obfuscated) and Even Hub's command-line tool, which is **not** open source (`UNLICENSED`) and is governed by Even Realities' terms. Neither is included in this repository.

## 2. Android app

```sh
cd apps/android
./gradlew :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease
```

On Windows use `gradlew.bat`. Result: `app/build/outputs/apk/release/app-release-unsigned.apk`, **unsigned**. With the same tools, two builds of the same commit are byte-identical. Since 0.9.1 it is byte-identical to the maintainer's unsigned official APK. Details in [releasing.md](releasing.md#verifying-against-this-source).

To install it, sign it with a key of your own (`apksigner`, in the SDK's Build-Tools). Android treats it as a different publisher: it cannot update an official installation, nor be updated by one.

Optional static audit (PowerShell, from the root):

```powershell
.\scripts\audit-release-candidate.ps1 -ApkPath apps\android\app\build\outputs\apk\release\app-release-unsigned.apk
```

## 3. Plugin

From the root:

```sh
npm test
npm run build:official   # apps/even-hub/dist-official/
npm run pack:official    # apps/even-hub/glancenative-official.ehpk
```

Publishing the package is the maintainer's task and is subject to Even Hub's terms.

## 4. Check before push

`scripts/check-before-push.mjs` (Node; `scripts/check-before-push.ps1` is the same from PowerShell) refuses anything that must not be published: key and certificate files, signing settings, build outputs, private keys and keystores by content (JKS, JCEKS, PKCS#12, DER and base64), also in UTF-16 and binary files, passwords and tokens, personal paths (`C:\Users\<name>`), the name of the current Windows user (read from the environment at run time), plugin identifiers other than the Official ones and, with a private patterns file (below), development-only identifiers and references to private material. Its exceptions are listed, with their reasons, in the script. It contains no secret.

```sh
node scripts/check-before-push.mjs             # current tree
node scripts/check-before-push.mjs --history   # every commit of every ref
node --test scripts/check-before-push.test.mjs # one trap file per rule
```

Git hooks are not cloned, so install it as a `pre-push` hook in every new clone (again after re-cloning):

```sh
node scripts/check-before-push.mjs --install-hook
```

The hook checks the commits and annotated tags being pushed (content, authors, taggers and messages) and the published tree, and blocks the push if it finds anything. Private names (of repositories, folders, internal builds or registrations) are never written in the public script: keep them, one regular expression per line (`#` comments, `cs:` for a case-sensitive line), in a file outside the repository and passed with `--patterns <file>` (also to `--install-hook`) or `GN_PRIVATE_PATTERNS_FILE`. If that file is missing the hook refuses every push (exit code 2), so reinstall it after moving it.

Limits: it reads files as stored; a key that is compressed, hex-encoded or otherwise transformed is not recognized by its content (only by its name). It is a safety net, not a substitute for reviewing what you commit.

## What the tests cover

- **Android:** levels L0–L4, classifier, rules and filters, stored formats and migrations, signed protocol against the plugin's real client, HUD, reconnection and first steps.
- **Plugin:** client, link, HUD, layouts, gestures, cadence and protocol compatibility.

They use synthetic data only and need no phone or glasses.

## Common problems

| Problem | Cause |
| --- | --- |
| Tests fail with `Cannot find package 'tsx'` | Run `npm ci` in the root |
| `Your project path contains non-ASCII characters` | Move the clone to an ASCII path |
| Two builds of the same commit differ | Clone with LF, and check the tool versions |
| `SDK location not found` | Set `ANDROID_HOME` or create `local.properties` |
| A task without `Release` in its name is not found | Only the release variant exists here |

## Continuous integration

`.github/workflows/verify.yml` runs the same checks and can only be started by hand. It signs, uploads and publishes nothing, and uses no secrets. It has not been run on GitHub yet.
