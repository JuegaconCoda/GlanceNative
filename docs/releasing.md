# Releasing

How official Android versions are published. The channel is GitHub Releases, starting with the public Beta 0.9.2. Every step that leaves the maintainer's computer is manual.

## Prepare

1. Raise `versionCode` and `versionName`. A published `versionCode` is never reused.
2. Update [CHANGELOG.md](../CHANGELOG.md) and the documents.
3. Build from a clean clone and run every test ([building.md](building.md)).
4. Audit the unsigned APK: package `com.glancenative`, expected version, two permissions, five components.
5. Record its SHA-256, and check that a second clean build gives the same one.

## Sign and verify

6. The maintainer signs outside Gradle, with a key that is never in the repository or in CI.
7. `apksigner verify --verbose --print-certs`: schemes v2 and v3, one signer, and the certificate in [SECURITY.md](../SECURITY.md).
8. `aapt2 dump badging`: package, `versionCode` and `versionName`.
9. Compute the SHA-256 of the signed APK. Install it **over** the previous version on a test phone and check that settings survive. Exception: 0.9.6 is the first version with the new certificate (see [SECURITY.md](../SECURITY.md)), so it cannot install over 0.9.5 or earlier; test it on a clean install instead.

## Publish

10. Create the tag on a reviewed commit of the publication branch. GitHub attaches source archives of that tag automatically.
11. Draft the release. Up to 0.9.2 it was a **pre-release** with the APK named `GlanceNative-<version>-beta.apk`; from 0.9.6 it is a normal release marked latest, with the APK named `GlanceNative-<version>.apk` (for example `GlanceNative-0.9.6.apk`). Attach only the signed APK and `SHA256SUMS.txt`.
12. Notes: what changes, requirements, matching plugin version, known limits, checksum, certificate, and a link to the [installation guide](installation.md).
13. Download the attached APK, compare its SHA-256, and only then publish.

## Updates and withdrawal

- A newer APK signed with the same certificate updates in place and keeps settings. Android does not install an older one over it.
- **Faulty version:** mark the release as withdrawn in its title and notes, remove the APK if it is harmful, and publish a higher version. Copies already downloaded or installed cannot be recalled.
- **Exposed signing key:** stop publishing and announce it. A new key cannot update existing installations unless key rotation was prepared.
- The plugin is published separately in Even Hub, where a published version cannot be rolled back. Publish the compatible plugin before announcing the app.

## Verifying against this source

From 0.9.1 the maintainer's builds and this tree use the same names and texts, so the unsigned official APK and the official plugin package built from this tree are meant to be **byte-identical** to the maintainer's. Build as described in [building.md](building.md), then compare the SHA-256 of the unsigned APK (`app-release-unsigned.apk`) and of the plugin package with those in the notes of the matching GitHub release (for 0.9.2, the [0.9.2 release notes](release-notes-0.9.2.md)). From 0.9.2 this holds for any clone settings: the repository fixes its own line endings. The signed APK differs from the unsigned one only by the signature; verify it with `apksigner verify --print-certs` and compare the certificate fingerprint.

Versions up to 0.9.0 are not byte-identical to this tree (see the [0.9.0 notes](release-notes-0.9.0.md)): one internal package and hook object were named differently, and one connection hint. The manifest, permissions and resources were the same.

## Not tied to one channel

The identity of a version is its **certificate, package and SHA-256**, not the site it comes from. The app does not contact any store or update service. Another channel can carry the same signed APK later, as long as its rules accept it and the published checksum matches.
