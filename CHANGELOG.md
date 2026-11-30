# Changelog

## 0.1.0 — first test release (2026-11-30)

Test build of the maintained AIvy Wallet fork (package `com.pavel.wallet`, based on Ivy Wallet `710733dbe`).
Back up your data before installing. Not published to Google Play.

### Changed compared to Ivy Wallet
- Offline-first: Firebase, in-app polls and Play Review prompts removed; online exchange rates remain optional.
- AI transaction input (Gemini, your own API key) with validation of amounts and account references.
- Backup and restore: atomic merge, UUID conflict detection, explicit tombstones, bounded ZIP input,
  durable preference recovery; old Ivy backups still import.
- Accounts: currency changes on accounts with history are rejected; saves wait for the database and keep the draft on failure.
- Loans and records: create/edit/delete are atomic, with stale-edit protection and duplicate-tap guards.
- Transaction and tag deletion no longer leaves orphaned tag links.
- Planned payments: bulk settle/skip and rule deletion in one transaction.
- Signed with the fork's own release key. It installs next to upstream Ivy; earlier `com.pavel.wallet` builds signed with another key must be backed up and uninstalled first.

### Known limitations
- Amounts are still stored as floating point; decimal money is planned for a later milestone.
- No recovery UI for backups with physically missing references; restoration stops with an error instead.
- CSV import can create accounts/categories before a failing row.
- Targets Android 15 (API 35); Android 16 targeting is deferred.
- No physical-device performance measurements yet.
