# Installation guide

**English** · [Español](installation.es.md)

> **Version 0.9.6** (notes on its GitHub release). The APK is on this repository's Releases page; the plugin is available by invitation (step 2). You can also [build it yourself](building.md).

The app and the plugin are in English and Spanish. Button names below are given in Spanish; with the app in English, the tabs are Home, Apps and Session.

## What you need

- A phone with Android 8.0 or later. Only one physical model has been tested so far.
- Even G2 glasses, already working in Even App 2.2.10 or later.
- The Android app **GlanceNative** and the plugin **GlanceNative**. They work together; one alone does nothing.

## 1. Install the app

1. Download `GlanceNative-0.9.6.apk` from this repository's **Releases** page, and nowhere else. Check its SHA-256 against the one published in the release (`SHA256SUMS.txt`) before opening it: [how](../README.md#check-the-sha-256). If it does not match, delete it.
2. Open it and follow Android's installer. Android asks you to allow installing from that source; you can withdraw that permission afterwards.
3. If Play Protect or your phone warns you, read the warning. Do not turn off security protections to install GlanceNative.

## 2. Get the plugin

The plugin **GlanceNative** is in a private Beta of Even Hub, by invitation:

1. Write to **glancenative@gmail.com** with the email address of your Even account. Never post it in an Issue: Issues are public.
2. Wait until the maintainer adds you. There is no fixed delay.
3. Accept the invitation in Even App and install the plugin from there.

## 3. Allow notification access

1. Open GlanceNative → **Inicio** → *Abrir acceso de Android* and turn GlanceNative on.
2. **Android 13 or later** may say that the setting is restricted. It is a protection against harmful apps. [Google's instructions](https://support.google.com/android/answer/12623953): Settings → Apps → GlanceNative → More (⋮) → *Allow restricted settings*, and follow the screen. Do it **only** if you trust the app and have compared its SHA-256. Then repeat step 1. Google warns that it lets the app reach sensitive information. The wording, place and cases vary by version and manufacturer; this has not been tested with GlanceNative.

By Android version:

| Android | What to expect |
| --- | --- |
| 8 to 12 | No restricted settings. Phones with little memory and Android 10 or earlier cannot use notification access at all |
| 13 and 14 | Possible restricted setting |
| 15 and later | The same, and Android hides notices with one-time codes |
| Work profile | Android ignores notification listeners installed inside it |

Google is also introducing [developer verification](https://developer.android.com/developer-verification) for certified phones: in 2026 for certain stores in four countries, and globally in 2027. It may affect how APKs like this one are installed. GlanceNative's developer is not registered in that program yet; on phones where it applies, installing the APK could be blocked in the future.

Do not use tools or commands that bypass these protections. GlanceNative cannot grant this access by itself, and only reads the apps you authorize next.

## 4. Choose an app

**Aplicaciones** → add one app → choose its level → turn on *Mostrar en las G2*. To start, one app is enough. Up to 8 can be configured.

## 5. Link the app and the plugin

1. **Sesión** → *Crear vínculo privado* → copy the code.
2. Open the plugin in Even App, paste the code **once** and tap *Guardar vínculo y conectar*.

The code is a secret: do not share it or show it in a screenshot. If it leaks, unlink (*Desvincular*) and create another.

## 6. Connect and check

1. **Sesión** → give the two authorizations and activate the connection.
2. Open the plugin. **Inicio** must say *Even App está recibiendo*.
3. Wait for a notification from the app you chose. It should appear on the glasses.

## Personalize

- **HUD editor:** Sesión → pencil → *Personalización del HUD*. Move elements, then *Guardar y aplicar a G2*.
- **Rules and filters:** Sesión → pencil → *Reglas de filtros*. Use *Probar regla* with an example you type.

## If something does not work

| What you see | What to do |
| --- | --- |
| *Acceso de Android desactivado* | Repeat step 3 |
| *Esperando a Even App* | Open Even App and the plugin |
| The plugin rejects the code | Copy it again, or unlink and create a new one |
| The glasses show nothing | Check in Even App that they are connected, and that the app is authorized with *Mostrar en las G2* |
| It stops after a while | Check whether your phone limits background activity for GlanceNative or Even App |
| It stops after Even App changes port | Ajustes → Dispositivos y conexión: keep *Reconectar si Even App cambia de puerto* on |
| A rule does nothing | The app must be at L3 or L4; *Probar regla* explains why |
| A notice uses the wrong filter | Reglas de filtros → *Corregir clasificación* |

## Update and uninstall

- **Update:** install the newer APK over the old one; your settings are kept. Only APKs signed with the same certificate can update it. **Exception: 0.9.6** has a new certificate, so uninstall any earlier version first (its settings are lost; see [SECURITY.md](../SECURITY.md)).
- **Going back** to an older version requires uninstalling, which deletes your settings.
- **Uninstall:** Android deletes the app's data. The plugin keeps its link until you remove it in Even App.
