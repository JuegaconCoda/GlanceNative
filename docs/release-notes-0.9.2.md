# GlanceNative 0.9.2 · Beta

**English** · [Español](release-notes-0.9.2.es.md)

> **Public Beta**, 2 December 2026. Download `GlanceNative-0.9.2-beta.apk` from this repository's Releases page. SHA-256 of the **signed** APK: `18f261ce7daffd285f7d2bf9972141f58a49d5fdbb998f7ffe14fc7f0a57a2c3`. SHA-256 of the **unsigned** official APK built from this tree: `e7a5fc4a26298412ac35fb19cb753126afde18633178173d983482f521961f78`; of the official plugin package (0.1.17): `888d2a015540128cfe99d5d94c2265cda46ebf5cba46c14e878cddffcc915829` (same tools; any clone settings).

## What GlanceNative is

GlanceNative is an Android app that brings to your **Even G2** glasses the notifications of the apps you choose, filtered on your phone. It works together with the plugin **GlanceNative for Even G2**, which runs inside Even App. Neither does anything without the other.

It is an independent project: it is not developed, sponsored or endorsed by Even Realities, nor affiliated with it.

This is a Beta. It may have bugs; if something matters to you, do not rely only on what the glasses show.

## What it includes

- **You choose what reaches the glasses.** No app is authorized by default. Each app has its level: L0 nothing, L1 only that there is a notification, L2 title, L3 title and text, L4 standard fields.
- **Contextual presentation** for transport, navigation, workouts and rest, timers, messages, calls and media. It shows only what the notification says.
- **Customizable HUD**, with pixel-art icons.
- **Filter rules and your own filters**, with *Probar regla*.
- *Primeros pasos* guide and *Solución de problemas*.

## What changed in 0.9.2

- **Privacy changes reach what the HUD keeps showing, at once.** Since 0.9.1 the HUD keeps the last instruction of a notification that is still active. 0.9.2 adds checks, in the app and in the plugin, that lowering an app's level, removing it, pausing, or changing its filters applies immediately to that card as well: it is reduced to what the new level allows, or withdrawn. Raising a level never reveals text that was read at the lower one. This is a preventive review: the existing code already behaved this way, and no case of content shown above the chosen level is known.
- **Icon menu.** After choosing an icon from *Ver todos los iconos*, the menu returns to the category's own icons, with the chosen one selected (marked if it belongs to another category).
- **Any clone builds the same files.** The repository now fixes its line endings itself, so a plain clone on any system, including Windows with default settings, reproduces the official APK and plugin byte for byte.
- The plugin does not change: 0.1.17.

## Requirements

- A phone with Android 8.0 or later.
- Even G2 glasses already set up in Even App 2.2.10 or later.
- Plugin GlanceNative for Even G2 **0.1.17**, by invitation to its Even Hub Beta: write to glancenative@gmail.com with your Even account email ([guide, step 2](installation.md#2-get-the-plugin)).
- No account is needed.

## Install

1. Download `GlanceNative-0.9.2-beta.apk` from the Releases page and compare its SHA-256 with the one above and in `SHA256SUMS.txt`.
2. Open it and follow Android's installer. It will ask for permission to install from that source; you can withdraw it afterwards.
3. If you already have an earlier version of GlanceNative, install this one over it: your settings are kept. If Android asks you to uninstall first, stop: the APK is not signed with the same certificate.
4. Open GlanceNative → **Inicio** → *Abrir acceso de Android* and turn GlanceNative on.
5. **Android 13 or later** may say that this setting is restricted. Settings → Apps → GlanceNative → More (⋮) → *Allow restricted settings*, then repeat step 4. Do it only if you compared the SHA-256. The wording and place depend on the manufacturer; it has not been tested with GlanceNative. Details in the [installation guide](installation.md#3-allow-notification-access).

Do not turn off Play Protect or other protections to install GlanceNative.

## Link with the plugin

1. **Aplicaciones** → add an app, choose its level and turn on *Mostrar en las G2*.
2. **Sesión** → *Crear vínculo privado* → copy the code.
3. In Even App, open the plugin, paste the code **once** and tap *Guardar vínculo y conectar*.
4. **Sesión** → give both authorizations and turn the connection on. In the plugin, **Inicio** should say *Even App está recibiendo*.

The link code is a secret. If it leaks, tap *Desvincular* and create another.

## Known limitations

- **The interface is in Spanish only** (app and plugin).
- **Up to 8 apps** configured at once.
- **The package name reaches Even App.** From L1, Even App can receive the package name of every authorized app (for example, `com.whatsapp`), even when no text is sent. Replacing it with an alias in a future version is being considered, with no committed date.
- **Locked phone: not fully verified.** With the default settings, the plugin stops receiving when the phone locks and asks to clear the glasses, and normally resumes on return. This has not been fully verified on real hardware.
- **Card limit:** up to 8 notifications are held at once. When a new one arrives with the limit full, the oldest one that is not pinned or the main card is dropped; that can be the temporary alert shown at that moment.
- **Tested on a single physical phone model** (Nothing Phone (2)), with real Even G2, and on emulators. Other manufacturers may stop background apps and cut the connection. Battery use has not been measured.
- The glasses do not confirm what they draw: "sent" means the plugin received it.
- Only one installed app can use local port 4179 at a time.
- On Android 15 or later, Android hides notifications in which it detects one-time codes.

## Reporting a problem

Open an Issue on this repository with its form (Issues are public). [What to include](support.md): versions of GlanceNative (Ajustes → Acerca de), the plugin, Even App and Android; phone model; steps; what you expected and what happened.

**Never send** your notification contents, screenshots that show them, link codes (they start with `EIO.`), passwords, keys or unreviewed logs. Vulnerabilities go through the channel in [SECURITY.md](../SECURITY.md).

## License

`GPL-3.0-only` ([LICENSE](../LICENSE)). No warranty.

## Privacy

GlanceNative has no servers and no telemetry, and notification text is kept only in the phone's memory. But what the glasses show passes through Even App, which belongs to Even Realities and follows its own terms. Details: [PRIVACY.md](../PRIVACY.md).

## Verifying the APK

```
apksigner verify --print-certs GlanceNative-0.9.2-beta.apk
```

Certificate SHA-256: `0d0b881bf19accaef82ed5a3a798c01634410a3af8199ac59ae09ace1157ff1e`. Package `com.glancenative`, version 0.9.2 (61). An APK signed with another key is not official.
