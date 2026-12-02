# GlanceNative

**English** · [Español](README.es.md)

GlanceNative is an Android companion for smart glasses, bringing contextual notifications, customizable HUD layouts and personalized filters to your field of view. It is being prepared for release as open source. It currently works with the **Even G2**, together with the plugin **GlanceNative for Even G2** that runs inside Even App.

> **Independent project.** GlanceNative is not developed, sponsored, endorsed by or affiliated with Even Realities. "Even", "Even Realities", "Even G2", "Even App" and "Even Hub" belong to their owners and are mentioned only to describe compatibility.

> **Status: Beta candidate 0.9.2, not published.** Current code: Android 0.9.2, plugin 0.1.17 ([release notes](docs/release-notes-0.9.2.md)). There are no public downloads yet, and **no license has been granted** (see [License](#license)). The project was formerly called "Even Intelligence".

## What it does

- **You choose what reaches the glasses.** No app is authorized by default. Each one has a privacy level: L0 nothing, L1 only that there is a notice, L2 title, L3 title and text, L4 standard fields.
- **Contextual presentation** for transport, navigation, workouts and rests, timers, messages, calls and media. It shows only what the notification says; missing data is never made up.
- **Customizable HUD.** Move the title, clock, batteries, icon and text. One General layout is inherited by every category unless you give a category its own. Icons can be redrawn as pixel art.
- **Filter rules and your own filters.** Teach it that "esperando línea" means a bus, for every app or only some. Test a rule before saving it, and review later whether it worked.
- **Pinned cards and temporary alerts**, with priority per app.
- **Light, dark and system themes.** Optional pictures of your own glasses. No ads, no accounts, no paid features.

## Compatibility

| | |
| --- | --- |
| Phone | Android 8.0 (API 26) or later |
| Glasses | Even G2, set up in Even App |
| Even App | 2.2.10 or later, with Even Hub plugins |
| Interface language | Spanish |
| Actually tested | One physical Android phone with real Even G2, and Android emulators (API 36 and 37) |

Other phones have not been tested. Compatibility with every Android app or manufacturer is not promised.

## Install and set up

- [Installation guide](docs/installation.md) (no programming knowledge needed): install, grant access, pair the app with the plugin, check the connection and get the first notice.
- [Build it yourself](docs/building.md).

In short: install the app and the plugin, allow notification access in Android, choose an app and its level, create the private link in **Sesión**, paste it once in the plugin, and activate the connection. The **Primeros pasos** card shows which step is next.

## Personalize

- **HUD:** pencil button in Sesión → *Personalización del HUD*.
- **Filters and rules:** pencil button → *Reglas de filtros*. Rules only read apps at L3 or L4. A rule chooses the filter; it never adds data.

## Privacy and local operation

Notifications are processed on your phone and their text is kept **in memory only**. No outgoing connection has been found in the Android app's code: it hands the authorized content to the plugin through an authenticated channel inside the phone (`127.0.0.1:4179`). What the glasses display **does pass through Even App** and its connection to the glasses, under Even Realities' own terms. This project adds no telemetry. Details: [PRIVACY.md](PRIVACY.md).

## Known limitations

- The interface is in Spanish only.
- Up to 8 configured apps at a time.
- From L1, Even App can receive the package name of every authorized app ([PRIVACY.md](PRIVACY.md)).
- The glasses do not confirm what they drew; "sent" means the plugin received it.
- Your own filters share the *Notificaciones* layout.
- Rules do not inspect chat-style messages, calls or media notifications at L4.
- Only one installed app can use local port 4179 at a time.
- With the default settings, locking the phone stops reception and asks the SDK to clear the glasses; it normally resumes on return. In 0.9.2 this has not been verified physically. You can change it in the plugin, as far as Even App and Android keep it running.
- On Android 15 or later, Android itself hides notices in which it detects one-time codes.
- Some manufacturers stop background apps, which can interrupt the connection. Battery life has not been measured.

Compatibility with other platforms (for example MentraOS) is **not available**. It is only a possible future line of work.

## Help

- **Troubleshooting:** Ajustes → Diagnóstico → *Solución de problemas*, and the [installation guide](docs/installation.md#if-something-does-not-work).
- **Report a problem:** [external form](https://docs.google.com/forms/d/e/1FAIpQLScm2mD9zT83xO_x-bN5mTavqEZsrNEkXUIpwGjGo9g6tmKu7A/viewform?usp=header) (still being set up by the maintainer). Never include notification contents, link codes, passwords or unreviewed logs.
- **Security:** [SECURITY.md](SECURITY.md).
- **Support the project:** GlanceNative is free and will stay free. Voluntary contributions: [Ko-fi](https://ko-fi.com/coda31641yt) (still being set up by the maintainer).

## Develop

[Architecture](docs/architecture.md) · [Build and test](docs/building.md) · [Contributing](CONTRIBUTING.md) · [Releasing](docs/releasing.md) · [0.9.2 release notes](docs/release-notes-0.9.2.md) · [Changelog](CHANGELOG.md)

## License

**Pending.** Until a `LICENSE` file exists, this code is not offered under any open-source license. What remains to be decided is in [LICENSE-STATUS.md](LICENSE-STATUS.md). Third-party components keep their own licenses: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
