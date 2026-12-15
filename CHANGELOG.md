# Changelog

**English** · [Español](CHANGELOG.es.md)

Versions up to 0.9.1 were development candidates and were never published. 0.9.2 is the first public Beta.

## Unreleased · 0.9.4 (63) · the whole app in English (internal candidate)

- **Every screen of the Android app is now translated.** With *Ajustes → Idioma → English* (or a phone in any language other than Spanish), the whole app is in English; with Spanish, nothing changes. The glasses plugin is still in Spanish and follows in a later version.
- New templates and icon variants get their default name ("My design · …") in the app's language; names you already saved stay as they are.
- No new permission, no new network access, no change to the plugin or to the local protocol.

## Unreleased · 0.9.3 (62) · plugin 0.1.19 · languages (internal candidate)

- **Language setting.** *Ajustes → Idioma* offers System, Español and English. With System, a phone in any language other than Spanish or English uses English. Settings, its sections and About are translated; the other screens are still in Spanish, and the setting says so.
- **Glasses clock.** It follows the app's language and Android's 12/24-hour setting. The app sends both in a new version (13) of the local protocol; versions 1–12 keep working, so plugin 0.1.18 with app 0.9.3, and plugin 0.1.19 with app 0.9.2, still work together (without the new clock setting).
- Android now uses AppCompat 1.7.1 for per-app language support on Android 8–12. No new permission and no new network access. [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) is updated.

## Unreleased · plugin 0.1.18 · presentation

- **Plugin 0.1.18 (Official).** When the plugin has no paired app, or has not detected it, it now shows where to download the Android app, **as plain text** (`https://github.com/JuegaconCoda/GlanceNative/releases/latest`) on the phone page, in *Vincular este móvil* and *Cómo conectar*, and as a short line (`github.com/JuegaconCoda/GlanceNative`) on the glasses' unpaired screen. It is not a link: the Even Hub SDK offers no way to open one. Nothing else changes: same permission (`network`, only `http://127.0.0.1:4179`), same link protocol and privacy levels.
- README and website (`site/`, GitHub Pages) with images; mock-up images with sample data in `docs/assets/`. No change to the Android app: **0.9.2 (61)** is the same APK.
- `PRIVACY.md` now names the plugin's `network` permission and what it is used for.

## 0.9.2 (61) · plugin 0.1.17 · public Beta

- First public Beta, under `GPL-3.0-only` ([LICENSE](LICENSE)). APK on the Releases page; plugin by invitation to its Even Hub Beta (glancenative@gmail.com). Privacy and security contact: glancenative@gmail.com. Issue forms that warn against posting personal data.

- Privacy review of held cards: lowering an app's level, removing it, pausing or changing its filters applies at once to a card the HUD keeps showing for a still-active notification, in the app and in the plugin. The code already did this; 0.9.2 adds the tests. No case of content above the chosen level is known.
- HUD editor: after choosing an icon from *Ver todos los iconos*, the menu returns to the category's icons, with the choice selected.
- The repository fixes its own line endings (`.gitattributes`): any clone, including a default Windows one, builds the same official APK and plugin with the same tools.
- Plugin unchanged (0.1.17).

## 0.9.1 (60) · plugin 0.1.17 · Beta candidate

- HUD editor: *Icono original* offers the icons of the chosen category, plus *Ver todos los iconos* (grouped). Assigned or selected icons of another category stay listed and marked; custom filters see the whole set. It is only a view filter: no assignment, variant, copy or preference changes.
- *Sigue recto* icon: two stray pixels removed. Copies saved from the old icon are untouched.
- A notification that is still active keeps its last instruction on the HUD (navigation and transport no longer fall back to a waiting text after 30 seconds of silence). Nothing is recalculated or invented. Countdown rules (rest, timers) are unchanged.
- Plugin 0.1.17: the Official plugin is built from the same source as this tree, so it is byte-identical.
- The official APK and plugin are now byte-identical to a build of this tree, checked with the same tools and LF line endings on one machine (internal package `kit`, hooks `AppHooks`, public texts).

## 0.9.0 (59) · plugin 0.1.16 · Beta candidate

- First Beta candidate. Same features as 0.2.5; only the version number changes.
- Plugin 0.1.16: third-party notices (Even Hub SDK, Vite, es-module-shims) in the package and its page. No functional change.
- Known limitation, now documented: from L1, Even App can receive the package name of every authorized app ([PRIVACY.md](PRIVACY.md)).
- Release notes in English and Spanish ([docs/release-notes-0.9.0.md](docs/release-notes-0.9.0.md)), and repository documentation in both languages.

## 0.2.5 (58)

- *Imagen de tus gafas*: large pictures are reduced instead of rejected, damaged still pictures are refused, a source that stops answering is abandoned after 30 seconds, and progress and errors appear next to the button.
- The import continues if the screen is recreated. Saved pictures are kept as they are.

## 0.2.4 (57)

- *Primeros pasos* guide and *Solución de problemas*.
- Answers about rules can be reset.

## 0.2.3 (56)

- Filter rules, your own filters, *Probar regla* and local review.
- Reconnection when Even App changes port is on by default; an explicit choice is kept.

## 0.2.2 (55) · plugin 0.1.15

- *General → Original* is the master layout inherited by every category. Protocol 12.

## 0.2.1 (54) · plugin 0.1.14

- Free placement of title, clock, batteries, icon and text. Protocol 11.

## 0.2.0

- Renamed from "Even Intelligence" to GlanceNative.
