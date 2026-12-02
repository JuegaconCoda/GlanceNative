# Security

**English** · [Español](SECURITY.es.md)

## Reporting a vulnerability

> **Pending before publication.** Private channel: `{{PENDIENTE: canal privado para vulnerabilidades}}`.

There is no confirmed private channel yet. Do not publish exploitable details in issues, discussions or any public form, and do not send them anywhere on the assumption that it is private. **The general problem form is not a private channel.** If GitHub's *private vulnerability reporting* is chosen, it will only exist once the repository is public and its owner enables it (Settings → Advanced Security).

**Include:** version of GlanceNative, plugin, Even App and Android, steps with made-up data, and the effect you observed.

**Never include:** tokens, keys, link codes (they start with `EIO.`), real notification text, screenshots that show it, or other people's data.

## What to expect

This is a small volunteer project, without rewards. As orientation, **not as a commitment**: an acknowledgement within about two weeks, and a first assessment within about a month. Please allow a reasonable time for a fix before disclosing.

| Version | Support |
| --- | --- |
| Latest published version | Security fixes |
| Earlier versions | None |
| Development candidates (0.2.x) and Beta 0.9.2 | Not published; no support |

There are no published versions yet.

## Relevant surface

- **Local channel** on IPv4 loopback: HMAC per purpose, single-use challenges, pinned origin (with a local origin, a change of port is accepted by default and can be turned off), size and time limits, signed responses.
- **Link code:** whoever has it can authenticate from the phone. It is stored encrypted on Android; the copy in Even App is protected by Even App, and copying it uses the system clipboard. *Desvincular* revokes it.
- **Components:** the only exported component without a system permission is the launcher activity. AndroidX adds an exported receiver that requires `android.permission.DUMP` (profileinstaller) and a non-exported provider (startup).
- **Files:** pictures chosen with the system picker, read up to 32 MB and 52 megapixels, checked by content and decoded, and stored up to 4 MB; and the app's own bounded files.
- **Rules:** plain text matching. No user code or regular expressions.
- **Network:** cleartext is allowed only to `127.0.0.1`. No outgoing connection has been found in the app's code.

Known and accepted: the process that renders public notification views shares the app's user id.

## Verifying an official APK

Certificate SHA-256:

`0d0b881bf19accaef82ed5a3a798c01634410a3af8199ac59ae09ace1157ff1e`

Check it with `apksigner verify --print-certs <apk>` and compare the file's SHA-256 with the published one. An APK signed with another key is not official.
