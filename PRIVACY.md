# Privacy

**English** · [Español](PRIVACY.es.md)

> Applies to Android app 1.0.0 and plugin 1.0.0 (Even Hub ID `com.glancenative.hub`); the plugin's demo mode uses only invented data built into the plugin. It describes the verified behavior of this code. It has had no legal review.
>
> **Responsible:** the maintainer of GlanceNative, an individual volunteer developer who publishes under the project's name. **Privacy contact:** glancenative@gmail.com.

## Who processes what

GlanceNative has an Android app and a plugin that runs inside Even App, on the same phone. The project has no servers and receives no user data. Even App, Even Hub, the SDK and the glasses belong to Even Realities and follow their own terms.

## Data flows

| From → to | What | How |
| --- | --- | --- |
| Android → GlanceNative | Every notification, while access is enabled. Those of unauthorized apps are discarded by their package name, before reading their fields | System listener service |
| Android → GlanceNative | Names and icons of installed apps that have a launcher entry, to let you choose | System package list; not sent |
| GlanceNative → plugin | Only what each app's level allows (see *What leaves the Android app*) | Signed HTTP on `127.0.0.1:4179`, inside the phone |
| Plugin → Even App and glasses | The text and icons to display | Even Hub SDK, under Even Realities' terms |
| Even App → plugin | Model, serial number, connection and battery of the glasses and the ring, how the plugin was opened, gestures and menu or exit events, and the link code and preferences that the plugin saved there. Used in memory | Even Hub SDK |
| GlanceNative → clipboard | The link code, only when you tap to copy it. It is marked as sensitive and is **not** cleared by the app: other software that can read your clipboard, or a clipboard sync, could obtain it. *Desvincular* revokes it | System clipboard |
| GlanceNative → browser | A fixed address, only when you tap it (report form or Ko-fi). No data attached | Your browser |
| You → maintainer | Only what you choose to send: your Even account email to request plugin access, and the reports you write | Email or GitHub, by you |

No other flow out of the Android app has been found in its code. Libraries and the closed Even Hub SDK have not been audited line by line.

## Notification access

Android only lets an app read notifications if **you** enable it in system settings. While enabled, Android delivers every notification to the app's listener; GlanceNative discards those from apps you have not authorized before reading their content. You can withdraw access at any time. On Android 15 or later, Android hides the content of notices in which it detects one-time codes; GlanceNative does not try to obtain it.

| Level | What is read and may be sent to the glasses |
| --- | --- |
| L0 (default) | Nothing: discarded before reading its fields |
| L1 | That there is a notice and from which app: package name, visible name, whether it is new, updated or removed, its version and time of reception. No text fields |
| L2 | Also the title and expanded title, and what GlanceNative interprets from them and from the pace at which they arrive (for example, the type of notice or an exercise) |
| L3 | Also the text, and what is interpreted from it |
| L4 | Also the other standard fields (expanded text, lines, subtext, summary, info) and technical data: category, channel alias, importance, ongoing or not, timers, flags, age, and number and type of actions (not their text); and the template and state deduced from them (message, call, media). With *Lectura ampliada* enabled for that app, also the public text described below |

**Limits.** Read: up to 4096 characters per field, and 8 lines of 512. Sent: up to 256 characters of text and expanded text, 128 of the other fields, and 4 lines. Interpreted values are sent separately (up to 160 characters each; 120 in the HUD fields) and may come from any part of the text that was read, including *Lectura ampliada*.

***Lectura ampliada*** (L4 only, opt-in per app, Android 11 or later) also reads the latest message and the conversation title of chat-style notices (Android may decode sender and attachment data in memory while doing so) and, when the standard text is not enough or for routes, the text drawn by the notice's public views in a separate process. Limits: 6 texts of 256 characters and 1024 in total when drawing; up to 4 texts of 192 characters are sent.

To handle the notices of an authorized app, GlanceNative also uses in memory technical data such as its key, group, times, flags, ranking, style and progress.

## Permissions

`INTERNET`, which Android requires to open the local server. It listens only on `127.0.0.1`, and no outgoing connection has been found in the app's code. No storage, location, contacts or camera permission is requested. AndroidX adds an internal permission that keeps its receivers private.

**Plugin permission (Even Hub).** The plugin declares a single permission in its `app.json`: `network`, with one allowed address, `http://127.0.0.1:4179`, the local server of the GlanceNative app on the same phone. It is used only to talk to that app over this local connection. In the plugin's code the only network requests go to that address; none are made to the internet. The plugin declares no other permission (no location, microphone, camera or album). This describes the plugin's own code: Even App and the Even Hub SDK are closed and have not been audited (see *Even App and the glasses*). The plugin also shows the address of this project's download page as plain text; it does not open it and does not request it.

## What is stored on the phone

| Data | Storage | Contains notification text |
| --- | --- | --- |
| Notification contents | Memory only, with limits (the session and a cap on remembered notifications, not a timer: while the source notification stays active its last instruction is kept); discarded when the connection stops, access is withdrawn, the level is lowered or the link is removed | Yes, only while in memory |
| Per-app settings, link with the plugin and its origin | Private, encrypted (AES-GCM, Android Keystore). A one-byte marker that the connection should continue is not encrypted | No |
| Rules and your own filters | Private | Only the expressions and names you type; also the apps you select |
| Rule statistics | Private | No: rule id, versions, number of matches, approximate day, your answer and until when it is postponed |
| HUD layouts and icons (with the names you give them), theme, guide hidden or not, screen protection | Private | No |
| Pictures of your glasses | Private copy of the files you choose | Whatever your pictures contain |

Backups and device transfer are disabled for all of it. *Probar regla* uses only text you type and does not write it to the app's files; Android may keep it temporarily as screen state.

## What leaves the Android app

Only toward the plugin, inside the phone, through an authenticated local channel: the fields allowed by each app's level, **the package name of the authorized app**, its visible name, aliases instead of the native identifiers of notices and channels, icon, template, your HUD design and, if enabled, the phone's battery. Rules, filter names and statistics are not sent.

**The package name reaches Even App.** The plugin runs inside Even App, so Even App can receive the package name (for example, `com.whatsapp`) of every authorized app from L1, even when no text is sent. This is a known limitation of version 1.0. Replacing it with an opaque per-app alias is planned for 1.1, with no committed date.

## Even App and the glasses

**The text shown on the glasses passes through Even App, its SDK and its connection to the glasses.** The SDK is distributed obfuscated, so GlanceNative cannot verify or guarantee what they do with it. Through the SDK, the plugin stores in Even App its link code and its preferences. GlanceNative does not control how Even App protects that storage.

By default, when Even App is hidden or the phone is locked, the plugin stops and asks the SDK to clear the glasses, unless they are known to be disconnected or their menu is open. It cannot guarantee that they are cleared. If you enable reception while hidden, **authorized text can remain visible on the glasses while the phone is locked**.

## Diagnostics and external links

Diagnostics show states, fixed codes and counters, without notification text, and are not sent. The report form (Google Forms) and Ko-fi open in your browser only if you tap them; the app attaches nothing. Those services process what you enter under their own terms.

## Your choices and deletion

- Lower an app's level, remove it, stop the connection or withdraw access: its content in memory is discarded.
- *Desvincular* revokes the link code. Your app settings are kept. The copy of the code in Even App is deleted separately, with *Olvidar* in the plugin.
- Deleting a rule deletes its statistics. Deleting a filter keeps its rules, inactive, until you delete them. Answers about rules can be reset.
- *Quitar* deletes a picture of your glasses.
- Uninstalling deletes all the app's data. The plugin's data stays in Even App until you remove it there.

## Contacting the project and plugin access

While the plugin is waiting for Even Hub's review and is available only in a private Beta, you get it by writing to glancenative@gmail.com with the email address of your Even account. The maintainer uses it only to add you to the plugin's Beta in Even Hub (where Even Realities processes it under its terms) and, if you ask, to tell you about new versions. It is not published, sold or shared with anyone else, and it is never put in this repository. Ask at the same address to have it removed; that also removes your Beta access. Once the plugin is in the public catalog, no email is needed to get it; this address stays only for contact, security reports and, if you ask, news of new versions. Do not post your address in a public Issue.

Issues on GitHub are public and governed by GitHub's terms. The *Reportar un problema* form (Google Forms) is processed by Google under its terms; the maintainer reads the answers.

## No tracking

This project adds no telemetry, analytics or advertising, and sells no data. Its declared dependencies include no analytics library. This says nothing about Even App, Even Hub, Android or your browser.
