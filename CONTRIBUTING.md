# Contributing

**While the license is pending ([LICENSE-STATUS.md](LICENSE-STATUS.md)), code contributions cannot be accepted**: there would be no clear terms to integrate them. Bug reports and proposals are welcome. English and Spanish are both fine.

## Reporting

See [docs/support.md](docs/support.md). Never include real notification contents, link codes, passwords, keys or unreviewed logs. For vulnerabilities, read [SECURITY.md](SECURITY.md) first.

## Once code contributions are open

1. For anything that is not small, open an issue before writing code.
2. Branch from `main`, one topic per branch, small commits that explain why.
3. Run the tests in [docs/building.md](docs/building.md). Add one for what you change.
4. Update the documentation and [CHANGELOG.md](CHANGELOG.md) if users will notice.

**Style:** follow the code around your change. Kotlin official style; TypeScript in strict mode; prefer pure functions with tests.

**Privacy:** tests, screenshots and commits use synthetic data. Nothing may read more than the app's level allows, store notification text, log it, or open connections. No telemetry or ads.

**Needs prior review:** the local channel and its authentication, protocol versions 1–12, stored formats (all older ones must keep being read), manifest permissions and network policy, classification priority, and identifiers of the app or plugin.

**Dependencies:** avoid them. If one is necessary, explain why, pin its version, and add its license to [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

**Conduct:** be respectful, discuss ideas and not people, and do not publish other people's data. The maintainer may remove content that does not follow this.
