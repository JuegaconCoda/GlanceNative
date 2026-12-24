# Contributing

**English** · [Español](CONTRIBUTING.es.md)

Thank you for your interest. GlanceNative is maintained by one volunteer, so this policy is short and the maintainer may adjust it.

- **Bugs and ideas:** open an Issue with its form. English and Spanish are both fine.
- **Pull requests:** please **open an Issue first** and wait for a reply before writing code. A pull request without a prior Issue may be closed.
- **Security problems:** never in public. Read [SECURITY.md](SECURITY.md).
- **Plugin:** installed from Even Hub; questions by email, never in an Issue ([README](README.md#plugin-access)).

Never include real notification contents, contact names, link codes (`EIO.…`), passwords, keys, unreviewed logs or screenshots with personal data.

## License of contributions

The project is licensed under `GPL-3.0-only` ([LICENSE](LICENSE)). By sending a contribution you agree that it is distributed under that same license, and you confirm that you have the right to do so.

## If you write code

1. Branch from `main`, one topic per branch, small commits that explain why.
2. Run the tests in [docs/building.md](docs/building.md) and add one for what you change.
   Before pushing, run `node scripts/check-before-push.mjs` (or install it as a hook: [building.md](docs/building.md#4-check-before-push)).
3. Update the documentation and [CHANGELOG.md](CHANGELOG.md) if users will notice.

**Style:** follow the code around your change. Kotlin official style; TypeScript in strict mode; prefer pure functions with tests.

**Privacy:** tests, screenshots and commits use synthetic data. Nothing may read more than the app's level allows, store notification text, log it, or open connections. No telemetry or ads.

**Needs prior discussion:** the local channel and its authentication, protocol versions 1–13, stored formats (all older ones must keep being read), manifest permissions and network policy, classification priority, and identifiers of the app or plugin.

**Dependencies:** avoid them. If one is necessary, explain why, pin its version, and add its license to [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

**Conduct:** be respectful, discuss ideas and not people, and do not publish other people's data. The maintainer may remove content that does not follow this.
