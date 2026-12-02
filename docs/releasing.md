# Releasing

How official Android versions will be published. **Nothing has been published yet.** The planned first channel is GitHub Releases. Every step that leaves the maintainer's computer is manual.

## Prepare

1. Raise `versionCode` and `versionName`. A published `versionCode` is never reused.
2. Update [CHANGELOG.md](../CHANGELOG.md) and the documents.
3. Build from a clean clone with LF line endings and run every test ([building.md](building.md)).
4. Audit the unsigned APK: package `com.glancenative`, expected version, two permissions, five components.
5. Record its SHA-256, and check that a second clean build gives the same one.

## Sign and verify

6. The maintainer signs outside Gradle, with a key that is never in the repository or in CI.
7. `apksigner verify --verbose --print-certs`: schemes v2 and v3, one signer, and the certificate in [SECURITY.md](../SECURITY.md).
8. `aapt2 dump badging`: package, `versionCode` and `versionName`.
9. Compute the SHA-256 of the signed APK. Install it **over** the previous version on a test phone and check that settings survive.

## Publish

10. Create the tag on a reviewed commit of the publication branch. GitHub attaches source archives of that tag automatically.
11. Draft the release as a **pre-release**. Attach only `glancenative-<version>.apk` and `SHA256SUMS.txt`.
12. Notes: what changes, requirements, matching plugin version, known limits, checksum, certificate, and a link to the [installation guide](installation.md).
13. Download the attached APK, compare its SHA-256, and only then publish.

## Updates and withdrawal

- A newer APK signed with the same certificate updates in place and keeps settings. Android does not install an older one over it.
- **Faulty version:** mark the release as withdrawn in its title and notes, remove the APK if it is harmful, and publish a higher version. Copies already downloaded or installed cannot be recalled.
- **Exposed signing key:** stop publishing and announce it. A new key cannot update existing installations unless key rotation was prepared.
- The plugin is published separately in Even Hub, where a published version cannot be rolled back. Publish the compatible plugin before announcing the app.

## Verifying against this source

Since 0.9.0 the official APK is not byte-identical to a build of this tree. The maintainer's build names one internal package, its hook object and two empty hook functions differently (same length), and one connection hint mentions the maintainer's other app instead of "otra app similar". Everything else is the same:

- `aapt2 dump badging` and the manifest (`aapt2 dump xmltree --file AndroidManifest.xml`): identical, including the two permissions.
- `aapt2 dump resources`: identical.
- `classes.dex`: identical. `classes2.dex`: the same classes and code once those names are mapped; the only other difference is the order of the two empty functions.
- `assets/dexopt/baseline.prof`: once decompressed, only the 4 bytes of the DEX checksum differ.

The plugin package is not byte-identical either. In the published plugin 0.1.16, one error hint about the link code ends differently; this tree says "no una dirección web". The built web files are otherwise identical, apart from the content-hashed file name of the script that contains that hint.

A later version may adopt these names and texts in the maintainer's builds too, so that both become byte-identical again.

## Not tied to one channel

The identity of a version is its **certificate, package and SHA-256**, not the site it comes from. The app does not contact any store or update service. Another channel can carry the same signed APK later, as long as its rules accept it and the published checksum matches.
