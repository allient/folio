---
title: "App lock and protected backups"
description: "Locking Folio with the device's screen lock, and backups encrypted with a password."
---

## App lock

**Preferences → Lock Folio** asks for the fingerprint, face, PIN, pattern or password of the device when Folio opens and after a minute away (`AppLock.GRACE_MS`, long enough for a file picker). Turning it on or off needs the same check.

- `FolioApplication` starts `AppLock`, which watches every activity, so books, live boards and files opened from other apps are covered too. `LockActivity` stands over them.
- While the lock is on, the list of recent apps shows no notes and the widget shows no titles.
- It keeps people out of the app. It does not encrypt what is stored; Android's own storage encryption does that.
- If the device's screen lock is removed, Folio stays open, or nobody could get in again.

## Protected backups

**Backup settings → Protect backups with a password** encrypts new smart backups and exports of the library. Older files stay as they were. The password cannot be recovered. The file layout is in [Folio portable format](/architecture/portable-format/).

The password is never stored. The key made from it is, wrapped by a key in the Android Keystore (`BackupPassword`), so smart backups can run without asking. If that key cannot be read, the backup fails; it is never written unprotected.

The password covers backups only: the files of the [sync folder](/features/folder-sync/) are not encrypted.

Tests: `SealedBackupTest`, `LocalBackupTest`, `AppLockTest` (device).
