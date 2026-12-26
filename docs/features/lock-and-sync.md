---
title: "App lock, protected backups and sync"
description: "Locking Folio with the device's screen lock, backups encrypted with a password, and syncing notebooks through a folder you control."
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

## Sync through a folder

**Preferences → Sync with other devices** keeps notebooks, canvases and their folders the same on several devices. Folio has no server: it reads and writes a folder the user chose, and an app they trust (Syncthing or Nextcloud, for example) copies that folder between devices. The folder can have a password, asked once on each device.

- It runs only while the library is on screen: when it opens, and every 3 minutes. Leaving Folio sends this device's changes and receives nothing, because a notebook may be open.
- **Books and live boards do not sync yet.** Neither do reading notes, which stay in backups.
- A notebook changed on two devices keeps both versions; one becomes a copy with a number after its title.
- **Turn off** forgets the folder's key and Folio's access to the folder. Notebooks and files stay; a run in progress stops.
- A deletion elsewhere never erases anything here. It moves an unchanged note to Trash; a changed note stays.
- **Google Drive's app offers no folders to other apps on Android**, so its folders cannot be picked.

### How it decides

Shared `SyncRules.kt` decides from versions alone, like a small version control system. A version's `rev` is a hash of its content and its whole history. A version that descends from ours replaces it. Two versions that do not descend from each other are settled by a **new version that descends from both**, so every device follows the same decision whatever order the files arrive in. Keep these rules when changing it:

1. A decision is always written as a version, never only remembered on one device.
2. `rev` includes the history. The same content reached in two ways is two versions.
3. What gives way becomes a copy with an id made from its version, so two devices make the same copy.
4. Nothing is noted as in step (`SyncMemory`) before the library itself is on disk.

`SyncRulesTest` plays thousands of random runs of three devices and checks that all end up equal with nothing lost. `FolderSyncTest` runs real libraries against a real directory.

Tests: `SyncRulesTest` (shared), `FolderSyncTest`, `SealedBackupTest`, `LocalBackupTest`, `AppLockTest` (device).
