---
title: "Dev builds for testers"
description: "Download the latest Folio Dev test APK from GitHub, install it next to the Play app, and how the workflow that builds it works."
---

Every push to the `development` branch builds a test APK, so testers do not have to wait for Google Play.

## For testers

1. Open the repository's **Releases** page and download the APK from the pre-release **Folio Dev (latest)** (tag `dev-latest`). The file is named `Folio-Dev-<version>-<commit>.apk`.
2. Open it on the Android device and allow installing from that source when asked.
3. The app is called **Folio Dev** and uses its own ID (`com.allient.folio.dev`), so it installs **next to** the Play app and has its own, empty library. Your Play notes are not touched.

Good to know:

- It is **not** signed with the Play key and can never update or replace the Play app.
- Install once, then install newer dev builds over it to keep your data. All dev builds share one signature.
- If Android refuses an update (the APK came from a different source, such as a build made on a laptop), uninstall Folio Dev first. That deletes its data: export what you need before.
- Dev builds are for testing and may be unstable. Content stays on the device, as in the Play version.

## For the maintainer

`.github/workflows/dev-apk.yml` runs on pushes to `development` (paths under `apps/mobile` or the workflow), on pull requests to `development` or `main` (build and checks only, nothing is published) and on manual dispatch. It runs the shared host tests, lint and `assembleDebug`, then, only for pushes, deletes and recreates the `dev-latest` pre-release with the new APK. It uses no secrets, only the built-in `GITHUB_TOKEN` (write access on the publishing job alone), and every third-party action is pinned to a commit SHA.

The APK is signed with `apps/mobile/androidApp/dev-debug.keystore`. **This keystore is public on purpose and is not a secret** (alias `androiddebugkey`, password `android`): it only gives test builds one stable signature, because a CI runner would otherwise generate a new random debug key on every run. It is used only when the `FOLIO_DEV_KEYSTORE` environment variable points at it; local debug builds keep the default debug key, and release builds use the upload key as before. Never use it for anything published on Google Play.

Play releases still run locally with fastlane (see `docs/publishing/google-play.md`).
