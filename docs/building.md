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

Line endings matter for byte-identical results, and the Android Gradle Plugin rejects non-ASCII paths on Windows:

```sh
git -c core.autocrlf=false -c core.eol=lf clone <repository> glancenative
cd glancenative
npm ci
```

`npm ci` goes first: some Android tests run the plugin's real client. It downloads the Even Hub SDK (MIT, obfuscated) and Even Hub's command-line tool, which is **not** open source (`UNLICENSED`) and is governed by Even Realities' terms. Neither is included in this repository.

## 2. Android app

```sh
cd apps/android
./gradlew :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease
```

On Windows use `gradlew.bat`. Result: `app/build/outputs/apk/release/app-release-unsigned.apk`, **unsigned**. With the same tools, two builds of the same commit are byte-identical. It is equivalent to the official 0.9.0 APK, but not byte-identical: this tree names an internal package and its hook object differently, and one hint says "otra app similar". Manifest, permissions, resources and the rest of the code are the same. Details in [releasing.md](releasing.md#verifying-against-this-source).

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
