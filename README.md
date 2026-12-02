# GlanceNative

**English** · [Español](README.es.md)

GlanceNative shows the notifications you choose from your Android phone on your **Even G2** glasses, filtered on the phone by rules you set. It has two parts that work together: the Android app **GlanceNative** and the plugin **GlanceNative for Even G2**, which runs inside Even App.

> **Independent project.** GlanceNative is not an official Even Realities app. It is not developed, sponsored or endorsed by Even Realities, nor affiliated with it. "Even", "Even Realities", "Even G2", "Even App" and "Even Hub" belong to their owners and are mentioned only to describe compatibility.

> **Public Beta 0.9.2.** This is test software: it may fail, and it has been tested on a single phone model. Do not rely only on what the glasses show for anything important. Current versions: Android app 0.9.2, plugin 0.1.17 ([release notes](docs/release-notes-0.9.2.md)). The project was formerly called "Even Intelligence".

## What it does

- **You choose what reaches the glasses.** No app is authorized by default. Each one has a privacy level: L0 nothing, L1 only that there is a notice, L2 title, L3 title and text, L4 standard fields.
- **Contextual presentation** for transport, navigation, workouts and rests, timers, messages, calls and media. It shows only what the notification says; missing data is never made up.
- **Customizable HUD.** Move the title, clock, batteries, icon and text. One General layout is inherited by every category unless you give a category its own. Icons can be redrawn as pixel art.
- **Filter rules and your own filters.** Teach it that "esperando línea" means a bus, for every app or only some. Test a rule before saving it, and review later whether it worked.
- **Pinned cards and temporary alerts**, with priority per app.
- **Light, dark and system themes.** Optional pictures of your own glasses. No ads, no accounts, no paid features.

## Requirements

| | |
| --- | --- |
| Phone | Android 8.0 (API 26) or later |
| Glasses | Even G2, set up in Even App |
| Even App | 2.2.10 or later, with Even Hub plugins |
| Interface language | Spanish |
| Actually tested | **One phone only: a Nothing Phone (2)**, with real Even G2; plus Android emulators (API 36 and 37) |

Other phones have not been tested. Compatibility with every Android app or manufacturer is not promised.

## Install

The full, step-by-step [installation guide](docs/installation.md) needs no programming knowledge. In short:

1. **Download the APK** `GlanceNative-0.9.2-beta.apk` from this repository's [Releases](../../releases) page. Only download it from there.
2. **Check its SHA-256** before opening it (next section). If it does not match, do not install it.
3. **Install it.** Android asks you to allow installing from your browser or file manager; you can withdraw that permission afterwards. Do not turn off Play Protect or other protections.
4. **Allow notification access:** GlanceNative → **Inicio** → *Abrir acceso de Android*. On **Android 13 or later** this setting may appear as *restricted*, because the app did not come from a store: Settings → Apps → GlanceNative → More (⋮) → *Allow restricted settings*, then try again. Do this only if the SHA-256 matched. The wording and place vary by manufacturer ([details](docs/installation.md#3-allow-notification-access)).
5. **Get the plugin** (see [Plugin access](#plugin-access)), then link the app and the plugin as the guide explains.

### Check the SHA-256

The expected value is in the release notes on the Releases page and in `SHA256SUMS.txt` attached to the same release. Compare all the characters.

- **Windows** (PowerShell, in the folder where you downloaded it):
  ```powershell
  Get-FileHash .\GlanceNative-0.9.2-beta.apk -Algorithm SHA256
  ```
- **macOS** (Terminal):
  ```sh
  shasum -a 256 GlanceNative-0.9.2-beta.apk
  ```
- **Linux:** `sha256sum GlanceNative-0.9.2-beta.apk`
- **Android:** there is no built-in tool. Check it on a computer, or with a file manager that shows SHA-256 checksums.

The official APK is signed with the certificate whose SHA-256 is `0d0b881bf19accaef82ed5a3a798c01634410a3af8199ac59ae09ace1157ff1e` ([SECURITY.md](SECURITY.md#verifying-an-official-apk)). You can also [build it yourself](docs/building.md) and compare: the unsigned APK built from this repository is byte-identical to the maintainer's ([how](docs/releasing.md#verifying-against-this-source)).

## Plugin access

The plugin **GlanceNative for Even G2** is in a private Beta of Even Hub, by invitation:

1. Write to **glancenative@gmail.com** from any address, giving **the email address of your Even account** (the one you use in Even App).
2. The maintainer adds that account to the plugin's Beta by hand. There is no fixed delay: it may take some days.
3. When you are added, accept the invitation in Even App and install the plugin from there.

**Do not post your email address in an Issue**: Issues are public. Your address is used only to give you access to the Beta, and you can ask for it to be removed at the same address ([PRIVACY.md](PRIVACY.md)).

## Privacy

Notifications are processed on your phone and their text is kept **in memory only**; this project has no servers and no telemetry. But what the glasses display **passes through Even App**, which belongs to Even Realities and follows its own terms. Details: [PRIVACY.md](PRIVACY.md).

## Known limitations

- The interface is in **Spanish only** (app and plugin).
- **Up to 8 apps** configured at a time.
- **The package name reaches Even App.** From L1, Even App can receive the package name (for example, `com.whatsapp`) of every authorized app, even when no text is sent. Replacing it with an alias is being considered for a future version, with no committed date ([PRIVACY.md](PRIVACY.md)).
- **Locked phone: not fully verified.** With the default settings the plugin stops receiving when the phone locks and asks to clear the glasses, and normally resumes on return. This has not been fully verified on real hardware.
- **Tested on a single phone model** (Nothing Phone (2)). Other manufacturers may stop background apps and cut the connection. Battery use has not been measured.
- **Card limit:** the app keeps up to 8 notifications at once. When a new one arrives with the limit full, the oldest one that is not pinned or the main card is dropped; that can be the temporary alert shown at that moment.
- The glasses do not confirm what they drew; "sent" means the plugin received it.
- Your own filters share the *Notificaciones* layout. Rules do not inspect chat-style messages, calls or media notifications at L4.
- Only one installed app can use local port 4179 at a time.
- On Android 15 or later, Android itself hides notices in which it detects one-time codes.

Compatibility with other glasses or platforms (for example MentraOS) is **not available**. It is only a possible future line of work.

## Report a problem

- **Bugs and ideas:** open an [Issue](../../issues/new/choose) with the form. Never include notification contents, contact names, link codes (`EIO.…`), passwords, keys, or screenshots with personal data. The app's *Reportar un problema* button opens a separate form (Google Forms) run by the maintainer; Issues are the main channel.
- **Security problems:** never in an Issue. Read [SECURITY.md](SECURITY.md) and write to glancenative@gmail.com.
- **Troubleshooting:** Ajustes → Diagnóstico → *Solución de problemas*, and the [installation guide](docs/installation.md#if-something-does-not-work).

Help is voluntary and has no guaranteed response times.

## Support the project (optional)

GlanceNative is free and will stay free, with no paid features. If you want to, you can make a voluntary contribution on [Ko-fi](https://ko-fi.com/coda31641yt). It gives no extra features or priority.

## Develop

[Architecture](docs/architecture.md) · [Build and test](docs/building.md) · [Contributing](CONTRIBUTING.md) · [Releasing](docs/releasing.md) · [0.9.2 release notes](docs/release-notes-0.9.2.md) · [Changelog](CHANGELOG.md)

## License

Copyright © 2026 GlanceNative (glancenative@gmail.com).

GlanceNative is free software, licensed under the **GNU General Public License, version 3 only** (`GPL-3.0-only`). You can use, study, share and modify it under the terms in [LICENSE](LICENSE). It comes with **no warranty**.

Third-party components keep their own licenses: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). The compiled plugin also contains Even Realities' Even Hub SDK (MIT), which Even Realities distributes only in minified form, without its source code; it is not part of this repository.
