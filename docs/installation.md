# Installation guide

**English** · [Español](installation.es.md)

> **Version 1.0.0** (notes on its GitHub release). The APK is on this repository's Releases page; the plugin is explained in step 2. You can also [build it yourself](building.md).
>
> <!-- RELEASE-PENDING:start -->**Release status.** 1.0.0 will be published on the Releases page once Even Hub approves the plugin. Until then the newest download there is 0.9.6 (same certificate, same plugin): where this guide says `GlanceNative-1.0.0.apk`, use `GlanceNative-0.9.6.apk` and its published SHA-256, and update to 1.0.0 later.<!-- RELEASE-PENDING:end -->

The app and the plugin are in English and Spanish, and follow your phone's language (or the one you choose in *Settings → Language*). Every button below is given as **English** (*Spanish*), so you can follow the guide whatever language your app is in.

| English | Español |
| --- | --- |
| Home · Apps · Session | Inicio · Aplicaciones · Sesión |
| Open Android access | Abrir acceso de Android |
| Add app | Añadir aplicación |
| Show on G2 | Mostrar en las G2 |
| Create private pairing | Crear vínculo privado |
| Copy pairing code | Copiar código de vínculo |
| Unpair | Desvincular |
| Save pairing and connect (in the plugin) | Guardar vínculo y conectar (en el plugin) |
| Save local permission without sending | Guardar autorización local sin envío |
| Turn on daily connection to G2 | Activar conexión habitual a G2 |
| Settings → Diagnostics → Troubleshooting | Ajustes → Diagnóstico → Solución de problemas |

## What you need

- A phone with Android 8.0 or later. It has been tested on a Pixel 9 and a Nothing Phone (2); other models have not been tested.
- Even G2 glasses, already working in Even App 2.2.10 or later.
- The Android app **GlanceNative** and the plugin **GlanceNative**. They work together; one alone does nothing.

## If you had a version older than 0.9.6, uninstall it from every user and profile

Skip this section if GlanceNative has never been installed on this phone, or if you have 0.9.6.

**Why.** Versions before 0.9.6 are signed with another certificate (see [SECURITY.md](../SECURITY.md)). Android refuses to install over an app signed with a different one, and it checks **every user and profile of the phone**, not only the one you are using. A forgotten copy in a secondary user, in the Private space or in a work profile blocks the installation with an error such as *App not installed as package conflicts with an existing package*. Uninstalling loses the app's settings: you will link the app and the plugin again.

Look for GlanceNative in each of these places and uninstall it. Menu names are those of recent stock Android (Pixel); on other phones they differ a little.

1. **Main user** (the one you normally use). Settings → Apps → See all apps → GlanceNative → *Uninstall*. On some phones, with several users, the ⋮ menu of that screen offers *Uninstall for all users*: use it if you see it, then still check the other places.
2. **Other users** (a second person, a guest, or a user you created yourself and forgot). Settings → System → Multiple users lists them. Switch to each one (tap it, or use the user icon on the lock screen), open Settings → Apps → GlanceNative and uninstall it there as in step 1. Switch back to your own user when you finish.
3. **Private space** (Android 15 or later). Settings → Security & privacy → Private space, and unlock it. Its apps are listed at the bottom of the app drawer, under the lock icon. Press and hold GlanceNative → *Uninstall*. While the Private space is locked its apps are hidden but still installed, so unlock it to check.
4. **Work profile**, or a similar separate copy of your apps. Work apps have a briefcase badge and appear in the *Work* tab of the app drawer and of Settings → Apps. Press and hold GlanceNative → *Uninstall*. If the profile is managed by an organization, you may not be allowed: ask its administrator. Some manufacturers have their own equivalents (Samsung's *Secure Folder*, Xiaomi's *Second space* and *Dual apps*): check them too.

**To check from a computer** (optional, with Android's `adb` and USB debugging on), list the users and look for the package in each one:

```powershell
adb shell pm list users
adb shell pm list packages --user 0 com.glancenative
adb shell pm list packages --user 10 com.glancenative
```

Use the user numbers shown by the first command. To uninstall it from a user (here, user 10):

```powershell
adb shell pm uninstall --user 10 com.glancenative
```

When no user has it, install the new version (step 1).

## 1. Install the app

1. Download `GlanceNative-1.0.0.apk` from this repository's **Releases** page, and nowhere else. Check its SHA-256 against the one published in the release (`SHA256SUMS.txt`) and in [the README](../README.md#check-the-sha-256) before opening it. If it does not match, delete it.
2. *(Optional, from a computer.)* Check the certificate with `apksigner`, which comes with the Android SDK Build-Tools:

   ```powershell
   & "$env:LOCALAPPDATA\Android\Sdk\build-tools\36.0.0\apksigner.bat" verify --print-certs .\GlanceNative-1.0.0.apk
   ```

   The line *certificate SHA-256 digest* must be `0e9e8247d174e82586e8f5c5c42791cd36f9bac6b8a4ebb31d9784aff0cd7d99`. Any other value means the APK is not official ([SECURITY.md](../SECURITY.md#verifying-an-official-apk)).
3. Open the APK and follow Android's installer. Android asks you to allow installing from that source (your browser or file manager); you can withdraw that permission afterwards.
4. If Play Protect or your phone warns you, read the warning. Do not turn off security protections to install GlanceNative.

**Updating from 0.9.6?** Install 1.0.0 over it: it has the same certificate, so your settings and link are kept.

## 2. Get the plugin

The plugin **GlanceNative** (Even Hub ID `com.glancenative.hub`) runs inside Even App. It is a new Even Hub app, so the link is created again even if you used an earlier plugin.

<!-- EVEN-HUB-REVIEW:start -->
It is waiting for Even Hub's review and is not in the public catalog yet. Until it is approved, it is available in a private Beta, by invitation:

1. Write to **glancenative@gmail.com** with the email address of your Even account. Never post it in an Issue: Issues are public.
2. Wait until the maintainer adds you. There is no fixed delay.
3. Accept the invitation in Even App and install the plugin from there.
<!-- EVEN-HUB-REVIEW:end -->

You can try the plugin without the Android app: with no link, it offers **Try demo**, a walk through its screens with invented data, marked DEMO.

## 3. Allow notification access

1. Open GlanceNative → **Home** (*Inicio*) → *Open Android access* (*Abrir acceso de Android*) and turn GlanceNative on.
2. **Android 13 or later** may say that the setting is restricted ("For your security, this setting is currently unavailable"). It is a protection against harmful apps, because the app did not come from a store. Do this **only** if you trust the app and its SHA-256 matched ([Google's instructions](https://support.google.com/android/answer/12623953)):
   1. Press OK, and try step 1 once more so that Android registers the attempt.
   2. Settings → Apps → See all apps → GlanceNative.
   3. Press ⋮ (More, top right) → *Allow restricted settings*, and confirm with your PIN, pattern or fingerprint. The option appears only after the blocked attempt.
   4. Go back to *Open Android access* and turn GlanceNative on.

   Google warns that this lets the app reach sensitive information. The wording, place and cases vary by Android version and manufacturer; the exact path has not been checked on every phone.

By Android version:

| Android | What to expect |
| --- | --- |
| 8 to 12 | No restricted settings. Phones with little memory and Android 10 or earlier cannot use notification access at all |
| 13 and 14 | Possible restricted setting |
| 15 and later | The same, and Android hides notices with one-time codes |
| Work profile | Android ignores notification listeners installed inside it |

Google is also introducing [developer verification](https://developer.android.com/developer-verification) for certified phones: in 2026 for certain stores in four countries, and globally from 2027. It may affect how APKs like this one are installed. GlanceNative's developer is not registered in that program yet; on phones where it applies, installing the APK could be blocked in the future.

Do not use tools or commands that bypass these protections. GlanceNative cannot grant this access by itself, and only reads the apps you authorize next.

## 4. Choose an app

**Apps** (*Aplicaciones*) → *Add app* (*Añadir aplicación*) → choose one app → choose its level → turn on *Show on G2* (*Mostrar en las G2*). To start, one app is enough. Up to 8 can be configured.

## 5. Link the app and the plugin

1. **Session** (*Sesión*) → *Create private pairing* (*Crear vínculo privado*) → *Copy pairing code* (*Copiar código de vínculo*).
2. Open the plugin in Even App, paste the code **once** and tap *Save pairing and connect* (*Guardar vínculo y conectar*).

The code is a secret: do not share it or show it in a screenshot. If it leaks, *Unpair* (*Desvincular*) and create another.

## 6. Connect and check

1. **Session** → give the two permissions (*Save local permission without sending*, then the separate permission to send to Even App/G2) and press *Turn on daily connection to G2* (*Activar conexión habitual a G2*).
2. Open the plugin. **Home** must say *Even App is receiving* (*Even App está recibiendo*).
3. Wait for a notification from the app you chose. It should appear on the glasses.

## Personalize

- **HUD editor:** Session → pencil → *HUD personalization* (*Personalización del HUD*). Move elements, then *Save and apply to G2* (*Guardar y aplicar a G2*).
- **Rules and filters:** Session → pencil → *Filter rules* (*Reglas de filtros*). Use *Test rule* (*Probar regla*) with an example you type.

## If something does not work

| What you see | What to do |
| --- | --- |
| *Android access off* (*Acceso de Android desactivado*) | Repeat step 3 |
| *Waiting for Even App* (*Esperando a Even App*) | Open Even App and the plugin |
| The plugin rejects the code | Copy it again, or unpair and create a new one |
| The glasses show nothing | Check in Even App that they are connected, and that the app is authorized with *Show on G2* |
| It stops after a while | Check whether your phone limits background activity for GlanceNative or Even App |
| It stops after Even App changes port | Settings → Devices and connection (*Ajustes → Dispositivos y conexión*): keep *Reconnect if Even App changes port* on |
| A rule does nothing | The app must be at L3 or L4; *Test rule* explains why |
| A notice uses the wrong filter | Filter rules → *Fix classification* (*Corregir clasificación*) |
| The installer says *App not installed* | An older copy is still installed in another user or profile: see [the section above](#if-you-had-a-version-older-than-096-uninstall-it-from-every-user-and-profile) |

More in the app: Settings → Diagnostics → *Troubleshooting*.

## Update and uninstall

- **Update:** install the newer APK over the old one; your settings are kept. Only APKs signed with the same certificate can update it (0.9.6 and later share one; earlier versions do not, see above).
- **Going back** to an older version requires uninstalling, which deletes your settings.
- **Uninstall:** Android deletes the app's data. The plugin keeps its link until you remove it in Even App.
