# Releasing

How official Android versions are published. The channel is GitHub Releases. Every step that leaves the maintainer's computer is manual.

## Prepare

1. Raise `versionCode` and `versionName` in `apps/android/app/build.gradle.kts`. A published `versionCode` is never reused.
2. Update [CHANGELOG.md](../CHANGELOG.md), the documents and the website (`site/`).
3. Build from a clean clone and run every test ([building.md](building.md)): `npm test`, then Gradle `testReleaseUnitTest lintRelease assembleRelease`.
4. Audit the unsigned APK with `scripts/audit-release-candidate.ps1`: package `com.glancenative`, expected version, two permissions and six components (the launcher activity, the notification listener, the public-view service, AndroidX's disabled locale service, its startup provider and its profile-install receiver), each with the expected export state.
5. Record its SHA-256, and check that a second clean build gives the same one. Build the plugin package too and check that it has not changed unless the release is meant to change it.

## Sign and verify

6. The maintainer signs outside Gradle and outside the repository, with a signing script and a key that are never in the repository or in CI. The script asks for the key's password at the keyboard, signs with schemes v2 and v3 only, checks that the certificate is the official one and prints the SHA-256 of the signed APK.
7. `apksigner verify --verbose --print-certs`: schemes v2 and v3, one signer, and the certificate in [SECURITY.md](../SECURITY.md).
8. `aapt2 dump badging`: package, `versionCode` and `versionName`.
9. Install the signed APK **over** the previous version on a test phone and check that settings survive. This works between versions that share the certificate (0.9.6 and later). Only 0.9.6 was an exception: it introduced the current certificate, so it could not be installed over 0.9.5 or earlier.
10. Write the SHA-256 of the signed APK in the README, the installation guide and the website, and commit. Documentation commits do not change the APK.

## Check before push

11. `node scripts/check-before-push.mjs` and `node scripts/check-before-push.mjs --history` must report `clean`, with the private patterns file in place ([building.md](building.md#4-check-before-push)). The `pre-push` hook runs it on every push.
12. `git push --dry-run origin main` must be a fast-forward. The maintainer pushes.

## Publish

13. Create the release with the GitHub CLI (`gh`) **as a draft** after the push, so the tag points at the pushed commit. Attach only the signed APK, named `GlanceNative-<version>.apk` (for example `GlanceNative-1.0.0.apk`), and `SHA256SUMS.txt`:

    ```powershell
    gh release create v1.0.0 GlanceNative-1.0.0.apk SHA256SUMS.txt --repo JuegaconCoda/GlanceNative --target main --title "GlanceNative 1.0.0" --notes-file release-notes.md --draft
    ```

    A normal release (not a pre-release) is marked latest when it is published; the website and the README link to `releases/latest`. Do not edit or remove earlier releases.
14. Notes: what changes, requirements, matching plugin version, known limits, checksum, certificate and how to verify it, the warning about versions older than 0.9.6, and a link to the [installation guide](installation.md).
15. Download the attached asset from the draft, compare its SHA-256 with the local one, and only then publish.
16. The plugin is published separately in Even Hub, where a published version cannot be rolled back. When the app depends on a plugin that is still in review, say so in the README and the website and change those texts when the plugin is approved (the sections marked `EVEN-HUB-REVIEW` and `RELEASE-PENDING`).

## Updates and withdrawal

- A newer APK signed with the same certificate updates in place and keeps settings. Android does not install an older one over it.
- **Faulty version:** mark the release as withdrawn in its title and notes, remove the APK if it is harmful, and publish a higher version. Copies already downloaded or installed cannot be recalled.
- **Exposed signing key:** stop publishing and announce it. A new key cannot update existing installations unless key rotation was prepared (this is why every version before 0.9.6 had to be uninstalled when the key was replaced).

## Verifying against this source

The unsigned official APK and the official plugin package built from this tree are meant to be **byte-identical** to the maintainer's. Build as described in [building.md](building.md), then compare the SHA-256 of the unsigned APK (`app-release-unsigned.apk`) and of the plugin package with those in the notes of the matching GitHub release. This holds for any clone settings: the repository fixes its own line endings. The signed APK differs from the unsigned one only by the signature; verify it with `apksigner verify --print-certs` and compare the certificate fingerprint.

Versions up to 0.9.0 are not byte-identical to this tree (see the [0.9.0 notes](release-notes-0.9.0.md)): one internal package and hook object were named differently, and one connection hint. The manifest, permissions and resources were the same.

## Not tied to one channel

The identity of a version is its **certificate, package and SHA-256**, not the site it comes from. The app does not contact any store or update service. Another channel can carry the same signed APK later, as long as its rules accept it and the published checksum matches.
