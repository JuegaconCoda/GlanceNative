# Architecture

```mermaid
flowchart LR
  N[Android notification] --> L[Listener<br/>per-app level L0-L4]
  L --> X[Extraction of<br/>allowed fields]
  X --> C[Classifier<br/>+ user rules]
  C --> S[In-memory session]
  S -->|signed snapshot<br/>127.0.0.1:4179| P[Plugin in Even App]
  P -->|Even Hub SDK| G[Even G2<br/>576 x 288]
```

Android decides **what** is read, how it is classified, and which template, icon and layout it gets. The plugin decides **how** to draw it (cadence, gestures, animations). There is a single classifier, so both sides cannot disagree.

## Android app (`apps/android/app`)

| Folder | Contents |
| --- | --- |
| `notifications/` | Notification listener (not exported) and bounded in-memory store |
| `content/` | Levels, field extraction, normalization, in-memory session and minimal projection (aliases, not native identifiers) |
| `context/` | Deterministic classifier and per-notice state (transitions, countdowns) |
| `rules/` | User rules and filters: engine in plain Kotlin, storage, screens |
| `durable/` | Link with the plugin, encrypted settings, loopback HTTP server, snapshots |
| `presentation/` | HUD catalog, layouts, templates, icons and their editors |
| `advanced/` | *Lectura ampliada* (optional, L4 only): public text of the notification view, in a separate non-exported process |
| `kit/` | Connects the listener and timers with the runtime. In this tree the hooks of `src/release` are empty |

`evenintelligence`, `com.even.intelligence\n` and `ei` identifiers come from the former name. They are kept because stored links and the signed protocol depend on them. The Even Hub plugin itself is `com.glancenative.hub` since 1.0.0.

## Privacy levels

The level is applied **before** extraction. L0 is rejected before reading the notice's key or fields. The plugin also rejects cards that carry fields above their level. Contents live only in memory.

## Classification and rules

1. `ContextSample` contains only text the level allows: none at L0–L2; title and text at L3, if the app has filters or an active rule covers it; standard fields at L4. Chat, call and media notifications expose no lines at L4.
2. `ContextRules` applies fixed Spanish and English patterns, Android categories and styles.
3. `FilterRuleEngine.resolve` adds the user's rules. Priority: rule limited to that app → specialized built-in result with its own template → rule for every app → generic result. Ties are deterministic: more specific mode, longer expressions, older rule, id.
4. A rule only chooses the filter. Fields come from the built-in extractor or are absent.

Limits: 64 rules, 16 filters, 8 expressions per rule, 60 characters each. Matching is plain text; there are no user regular expressions.

## HUD

*General → Original* is the master layout. A category uses its own template or inherits the master. User filters use *Notificaciones*. The design travels inside the signed snapshot (v1, v2 or v3 depending on the protocol).

## Local channel

```mermaid
sequenceDiagram
  participant P as Plugin (Even App)
  participant A as Android app (127.0.0.1:4179)
  P->>A: HELLO + HMAC proof
  A-->>P: single-use challenge + proof
  P->>A: FETCH + HMAC over the challenge
  A-->>P: snapshot + HMAC of the body
```

- IPv4 loopback only, exclusive port, bounded sizes, times and threads.
- Two random keys per link. The first valid origin is pinned. With the reconnection option (on by default), another port of the **same** local host is accepted, always with the link's proof.
- Protocol versions 1–13, negotiated with `Accept: application/json; ei-presentation=N`.

## Persistence

Private storage, excluded from backups. Older formats keep being read; an unreadable file is never overwritten.

| Data | Format |
| --- | --- |
| Settings and link | `EI-DURABLE-1…7`, AES-GCM with Android Keystore |
| HUD designs | JSON v1–v3, up to 12 KB |
| Rules and filters | `GN-FILTERS-1`, up to 64 KB |
| Rule statistics (no text) | `GN-RULE-STATS-1` |

## Plugin (`apps/even-hub`)

| File | Role |
| --- | --- |
| `daily.ts` | Startup, link, polling, lifecycle inside Even App, reconnection |
| `durable-client.ts`, `durable-pair.ts` | Authenticated client and storage of the link |
| `daily-hud.ts`, `context-hud.ts`, `generic-card.ts`, `hud-*.ts` | HUD composition, layout, icons, cadence |
| `gestures.ts` | Input. A single container captures events; double tap on the root page asks the system to close |
