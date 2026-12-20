# Security

**English** · [Español](SECURITY.es.md)

## Reporting a vulnerability

**Private channel: glancenative@gmail.com.** Write there with a subject starting with `[security]`.

If the repository's *Security* tab offers GitHub's *private vulnerability reporting* (the **Report a vulnerability** button), you can use it instead. The email address is always valid.

**Never** report a vulnerability in a public Issue, discussion or form. **The general problem form is not a private channel.**

**Include:** version of GlanceNative, plugin, Even App and Android, steps with made-up data, and the effect you observed.

**Never include:** tokens, keys, link codes (they start with `EIO.`), real notification text, screenshots that show it, or other people's data.

## What to expect

This is a small volunteer project, without rewards. We will try to reply and to assess every report, but **there are no committed deadlines**. Please allow a reasonable time for a fix before disclosing.

| Version | Support |
| --- | --- |
| Latest published version (1.0.0 and later) | Fixes, in a new version |
| Earlier versions (0.9.6 and before) | None: update to the latest |
| Development candidates (up to 0.9.1) | Never published; no support |

<!-- RELEASE-PENDING:start -->
Until 1.0.0 is published, 0.9.6 is the latest published version and gets the same support.
<!-- RELEASE-PENDING:end -->

## Relevant surface

- **Local channel** on IPv4 loopback: HMAC per purpose, single-use challenges, pinned origin (with a local origin, a change of port is accepted by default and can be turned off), size and time limits, signed responses.
- **Link code:** whoever has it can authenticate from the phone. It is stored encrypted on Android; the copy in Even App is protected by Even App, and copying it uses the system clipboard. *Desvincular* revokes it.
- **Components:** the only exported component without a system permission is the launcher activity. AndroidX adds an exported receiver that requires `android.permission.DUMP` (profileinstaller) and a non-exported provider (startup).
- **Files:** pictures chosen with the system picker, read up to 32 MB and 52 megapixels, checked by content and decoded, and stored up to 4 MB; and the app's own bounded files.
- **Rules:** plain text matching. No user code or regular expressions.
- **Network:** cleartext is allowed only to `127.0.0.1`. No outgoing connection has been found in the app's code.

Known and accepted: the process that renders public notification views shares the app's user id.

## Verifying an official APK

Certificate SHA-256 (0.9.6 and later, including 1.0.0):

`0e9e8247d174e82586e8f5c5c42791cd36f9bac6b8a4ebb31d9784aff0cd7d99`

**Signing certificate change (19 December 2026).** Versions 0.9.0 to 0.9.5 (only 0.9.2 was published) were signed with the certificate `0d0b881bf19accaef82ed5a3a798c01634410a3af8199ac59ae09ace1157ff1e`. Its key could no longer be used, so 0.9.6 and later use the new one above; the package name is still `com.glancenative`. An older install must be uninstalled before installing 0.9.6 or later (its settings are lost), **from every user and profile of the phone**: see the [installation guide](docs/installation.md#if-you-had-a-version-older-than-096-uninstall-it-from-every-user-and-profile). 1.0.0 has the same certificate as 0.9.6 and updates it in place. An APK newer than 0.9.5 signed with the old certificate is not official.

Check it with `apksigner verify --print-certs <apk>` (from the Android SDK Build-Tools) and compare the file's SHA-256 with the published one. An APK signed with another key is not official.
