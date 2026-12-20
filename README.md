# GlanceNative

<p align="center"><img src="docs/assets/banner.png" alt="GlanceNative: your Android notifications, filtered by you, shown in green on Even G2 glasses" width="100%"></p>

**English** · [Español](README.es.md)

![Version 1.0.0](https://img.shields.io/badge/version-1.0.0-2ea44f) ![License GPL-3.0](https://img.shields.io/badge/license-GPL--3.0--only-blue) ![Android and Even G2](https://img.shields.io/badge/platform-Android%20%2B%20Even%20G2-0a7a2f)

**Your Android notifications, filtered by you, on your Even G2 glasses.**

<p align="center"><a href="https://github.com/JuegaconCoda/GlanceNative/releases/latest"><b>⬇ Download</b></a> &nbsp;·&nbsp; <a href="https://juegaconcoda.github.io/GlanceNative/en/"><b>Website</b></a></p>

<p align="center">
  <img src="docs/assets/hud-navigation-1152.png" width="32%" alt="Glasses view: a navigation instruction, turn right in 150 metres">
  <img src="docs/assets/hud-workout-1152.png" width="32%" alt="Glasses view: a workout set, series 2 of 4">
  <img src="docs/assets/hud-message-1152.png" width="32%" alt="Glasses view: a message from a contact called Alex">
</p>

GlanceNative shows the notifications you choose from your Android phone on your **Even G2** glasses, filtered on the phone by rules you set. It has two parts that work together: the Android app **GlanceNative** and the Even Hub plugin **GlanceNative**, which runs inside Even App.

> **Independent project.** GlanceNative is not an official Even Realities app. It is not developed, sponsored or endorsed by Even Realities, nor affiliated with it. "Even", "Even Realities", "Even G2", "Even App" and "Even Hub" belong to their owners and are mentioned only to describe compatibility.

> **Version 1.0.0.** The first stable version of the Android app, working with plugin 1.0.0 ([changelog](CHANGELOG.md)). It is free software maintained by one person: it may still fail on phones other than the ones it was tested on, so do not rely only on what the glasses show for anything important. If you had a version older than 0.9.6, you must [uninstall it first](#signing-certificate-change), on **every** user and profile of the phone. The project was formerly called "Even Intelligence".

<!-- RELEASE-PENDING:start -->
> **Release status.** Version 1.0.0 will be published on the Releases page once Even Hub approves the plugin. Until then, the newest download there is **0.9.6**, which has the same certificate and works with the same plugin; 1.0.0 then updates it in place. The SHA-256 of `GlanceNative-0.9.6.apk` is `4256a6c3554663ff6ceb9ba9394d6e3967064ca42a69647a14abc375ee2b213d`; the 1.0.0 value below applies only once 1.0.0 is published.
<!-- RELEASE-PENDING:end -->

## What it does

- **You choose what reaches the glasses.** No app is authorized by default. Each one has a privacy level: L0 nothing, L1 only that there is a notice, L2 title, L3 title and text, L4 standard fields.
- **Contextual presentation** for transport, navigation, workouts and rests, timers, messages, calls and media. It shows only what the notification says; missing data is never made up.
- **Customizable HUD.** Move the title, clock, batteries, icon and text. One General layout is inherited by every category unless you give a category its own. Icons can be redrawn as pixel art.
- **Filter rules and your own filters.** Teach it that "esperando línea" means a bus, for every app or only some. Test a rule before saving it, and review later whether it worked.
- **Pinned cards and temporary alerts**, with priority per app.
- **Light, dark and system themes.** Optional pictures of your own glasses. No ads, no accounts, no paid features.

## Screenshots

Mock-ups with sample data: the text is made up and the background is a blurred illustration. Illustration backgrounds generated with AI. On the real glasses you see the green text over what is in front of you. The app names are only examples of notification sources; they imply no affiliation.

<table>
<tr>
<td align="center"><img src="docs/assets/hud-navigation.webp" width="400" alt="Mock-up of the glasses display: Organic Maps tells you to turn right in 150 m, over a blurred street"><br><sub>Navigation</sub></td>
<td align="center"><img src="docs/assets/hud-workout.webp" width="400" alt="Mock-up of the glasses display: a Hevy workout card, squat, series 2 of 4, 8 to 10 reps at 20 kg, over a blurred gym"><br><sub>Workout</sub></td>
</tr>
<tr>
<td align="center"><img src="docs/assets/hud-message.webp" width="400" alt="Mock-up of the glasses display: a WhatsApp message from Alex saying they are at the entrance, over a blurred living room"><br><sub>Message at level L3</sub></td>
<td align="center"><img src="docs/assets/hud-bus.webp" width="400" alt="Mock-up of the glasses display: a Moovit card, bus line B12, board at Plaza del Parque, destination Museo del Río, over a blurred bus stop"><br><sub>Bus</sub></td>
</tr>
</table>

## Plugin demo

Captures of the plugin's demo mode, taken in Even Hub's simulator with invented data. Every screen says DEMO. The dark background is only there for the picture: on the real glasses you see the green text over what is in front of you.

<p align="center">
  <img src="docs/assets/demo-en-message.png" width="32%" alt="Simulated glasses screen, demo mode: a message from Laura asking to meet at 7 at the square">
  <img src="docs/assets/demo-en-roundabout.png" width="32%" alt="Simulated glasses screen, demo mode: at the roundabout, take the second exit, with the roundabout icon">
  <img src="docs/assets/demo-en-rest.png" width="32%" alt="Simulated glasses screen, demo mode: a rest between sets with a countdown">
</p>

## Requirements

| | |
| --- | --- |
| Phone | Android 8.0 (API 26) or later |
| Glasses | Even G2, set up in Even App |
| Even App | 2.2.10 or later, with Even Hub plugins |
| Interface language | English and Spanish |
| Actually tested | **Two phones: a Google Pixel 9 and a Nothing Phone (2)**, with real Even G2; plus Android emulators (API 36 and 37) |

Other phones have not been tested, and some manufacturers restrict background apps. Compatibility with every phone, Android app or manufacturer is not promised.

## Install

**[⬇ Download the latest version](https://github.com/JuegaconCoda/GlanceNative/releases/latest)** (the Releases page of this repository).

The full, step-by-step [installation guide](docs/installation.md) needs no programming knowledge, and names every button in English and Spanish. In short:

1. **Download the APK** `GlanceNative-1.0.0.apk` from this repository's [Releases](../../releases) page. Only download it from there.
2. **Check its SHA-256** before opening it (next section). If it does not match, do not install it.
3. **Install it.** Android asks you to allow installing from your browser or file manager; you can withdraw that permission afterwards. Do not turn off Play Protect or other protections.
4. **Allow notification access:** GlanceNative → **Home** (*Inicio*) → *Open Android access* (*Abrir acceso de Android*). On **Android 13 or later** this setting may appear as *restricted*, because the app did not come from a store: Settings → Apps → GlanceNative → More (⋮) → *Allow restricted settings*, then try again. Do this only if the SHA-256 matched. The wording and place vary by manufacturer ([details](docs/installation.md#3-allow-notification-access)).
5. **Get the plugin** (see [Plugin access](#plugin-access)), then link the app and the plugin as the guide explains.

**Had a version older than 0.9.6?** [Uninstall it first](docs/installation.md#if-you-had-a-version-older-than-096-uninstall-it-from-every-user-and-profile), from **every** user and profile of the phone (main user, other users, Private space and work profile).

### Check the SHA-256

The expected value is in the release notes on the Releases page and in `SHA256SUMS.txt` attached to the same release. Compare all the characters.

- **Windows** (PowerShell, in the folder where you downloaded it):
  ```powershell
  Get-FileHash .\GlanceNative-1.0.0.apk -Algorithm SHA256
  ```
- **macOS** (Terminal):
  ```sh
  shasum -a 256 GlanceNative-1.0.0.apk
  ```
- **Linux:** `sha256sum GlanceNative-1.0.0.apk`
- **Android:** there is no built-in tool. Check it on a computer, or with a file manager that shows SHA-256 checksums.

SHA-256 of `GlanceNative-1.0.0.apk`:

`6d6fb8376e74fdfc488a53a26aef11e1dcff3b9a6601faf4660d03fb28a82bf3`

The official APK is signed with the certificate whose SHA-256 is `0e9e8247d174e82586e8f5c5c42791cd36f9bac6b8a4ebb31d9784aff0cd7d99` (check it with `apksigner verify --print-certs`: [SECURITY.md](SECURITY.md#verifying-an-official-apk)). You can also [build it yourself](docs/building.md) and compare: the unsigned APK built from this repository is byte-identical to the maintainer's ([how](docs/releasing.md#verifying-against-this-source)).

### Signing certificate change

Since **0.9.6** (19 December 2026) the official APK is signed with a new certificate, because the key of the old one could no longer be used. The package name is still `com.glancenative`. Version 1.0.0 uses the same certificate as 0.9.6, so it **updates 0.9.6 in place** without uninstalling.

- Current certificate SHA-256 (0.9.6 and later): `0e9e8247d174e82586e8f5c5c42791cd36f9bac6b8a4ebb31d9784aff0cd7d99`
- Old certificate SHA-256 (0.9.0 to 0.9.5; only 0.9.2 was published): `0d0b881bf19accaef82ed5a3a798c01634410a3af8199ac59ae09ace1157ff1e`. An APK signed with it and newer than 0.9.5 is not official.

Android does not update an app signed with another key. If you have 0.9.2 (or any build before 0.9.6), **uninstall it before installing**, [from every user and profile](docs/installation.md#if-you-had-a-version-older-than-096-uninstall-it-from-every-user-and-profile) of the phone: its settings are lost, so link the app and the plugin again afterwards.

## Plugin access

The plugin **GlanceNative** (Even Hub ID `com.glancenative.hub`, version 1.0.0) is the part that runs inside Even App. It is a new Even Hub app: the earlier one is no longer used, so the link is created again.

<!-- EVEN-HUB-REVIEW:start -->
**Status: waiting for Even Hub's review.** It is not in the public catalog yet. Until it is approved, it is available in a private Beta, by invitation:

1. Write to **glancenative@gmail.com** from any address, giving **the email address of your Even account** (the one you use in Even App).
2. The maintainer adds that account to the plugin's Beta by hand. There is no fixed delay: it may take some days.
3. When you are added, accept the invitation in Even App and install the plugin from there.

**Do not post your email address in an Issue**: Issues are public. Your address is used only to give you access to the Beta, and you can ask for it to be removed at the same address ([PRIVACY.md](PRIVACY.md)).
<!-- EVEN-HUB-REVIEW:end -->

Without a link to the Android app, the plugin offers **Try demo**: a walk through its main screens with invented data, marked DEMO, with no network and no notifications.

## Privacy

Notifications are processed on your phone and their text is kept **in memory only**; this project has no servers and no telemetry. But what the glasses display **passes through Even App**, which belongs to Even Realities and follows its own terms. Details: [PRIVACY.md](PRIVACY.md).

## Known limitations

- The interface is in **English and Spanish** (app and plugin). Technical diagnostics of development builds are Spanish only.
- **Up to 8 apps** configured at a time.
- **The package name reaches Even App.** From L1, Even App can receive the package name (for example, `com.whatsapp`) of every authorized app, even when no text is sent. Replacing it with an opaque alias is planned for 1.1, with no committed date ([PRIVACY.md](PRIVACY.md)).
- **The connection is local.** The app and the plugin talk over `127.0.0.1`, port 4179, inside the phone; nothing goes out to the internet from the app. Only one installed app can use that port at a time.
- **Locked phone: not fully verified.** With the default settings the plugin stops receiving when the phone locks and asks to clear the glasses, and normally resumes on return. This has not been fully verified on real hardware.
- **Tested on two phone models** (Pixel 9 and Nothing Phone (2)). Other manufacturers may stop background apps and cut the connection. Battery use has not been measured.
- **Card limit:** the app keeps up to 8 notifications at once. When a new one arrives with the limit full, the oldest one that is not pinned, the main card or the notice being read is dropped.
- The glasses do not confirm what they drew; "sent" means the plugin received it.
- Your own filters share the *Notificaciones* layout. Rules do not inspect chat-style messages, calls or media notifications at L4.
- On Android 15 or later, Android itself hides notices in which it detects one-time codes.

Compatibility with other glasses or platforms (for example MentraOS) is **not available**. It is only a possible future line of work.

## Report a problem

- **Bugs and ideas:** open an [Issue](../../issues/new/choose) with the form. Never include notification contents, contact names, link codes (`EIO.…`), passwords, keys, or screenshots with personal data. The app's *Report a problem* (*Reportar un problema*) button opens a separate form (Google Forms) run by the maintainer; Issues are the main channel.
- **Security problems:** never in an Issue. Read [SECURITY.md](SECURITY.md) and write to glancenative@gmail.com.
- **Troubleshooting:** Settings → Diagnostics → *Troubleshooting* (*Ajustes → Diagnóstico → Solución de problemas*), and the [installation guide](docs/installation.md#if-something-does-not-work).

Help is voluntary and has no guaranteed response times.

## Support the project (optional)

GlanceNative is free and will stay free, with no paid features. If you want to, you can make a voluntary contribution on [Ko-fi](https://ko-fi.com/coda31641yt). It gives no extra features or priority.

## Develop

[Architecture](docs/architecture.md) · [Build and test](docs/building.md) · [Contributing](CONTRIBUTING.md) · [Releasing](docs/releasing.md) · [Changelog](CHANGELOG.md)

## License

© 2026 Coda

GlanceNative is free software, licensed under the **GNU General Public License, version 3 only** (`GPL-3.0-only`). You can use, study, share and modify it under the terms in [LICENSE](LICENSE). It comes with **no warranty**.

Third-party components keep their own licenses: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). The compiled plugin also contains Even Realities' Even Hub SDK (MIT), which Even Realities distributes only in minified form, without its source code; it is not part of this repository.

---

Made by Coda · github.com/JuegaconCoda
