# ShortStop (Rövidzár)

[Magyar változat](README.md)

Hides **Shorts** in the official YouTube app on Android: on the home page and in your subscriptions it covers the
Shorts shelf, covers the Shorts button at the bottom, and if a Short opens anyway, it goes back right away. It does not
change the YouTube app and works while you are signed in.

> **Download:** the signed APK is on the [releases page](https://github.com/X1wer/Rovidzar/releases/latest)
> (`Rovidzar-<version>.apk`, with `SHA256SUMS`). It is also listed in the [RepoShelf](https://github.com/X1wer/reposhelf)
> app catalog. GitHub Actions only tests and builds a **debug APK**; release signing happens outside the repository.

## How does it work?

- ShortStop is an **accessibility service**. Android only passes it the events of the YouTube app
  (`com.google.android.youtube`); it does not see other apps.
- It finds the Shorts in the structure of the YouTube screen (the same structure screen readers use): the Shorts rows
  and the shelf title in the home and subscriptions feeds, the Shorts button at the bottom and the Shorts player.
- It puts **a sheet in YouTube's own background colour** over the Shorts rows: the place looks empty, scrolling goes
  through it, and the sheet moves with the list while scrolling. YouTube's own message bar and the mini player stay
  visible.
- In your subscriptions it picks the **"Videos" filter** (when YouTube offers one), so no Short shows up there at all.
  Once per visit: if you choose another filter afterwards, it leaves it.
- If a Short opens anyway (for example from a link you got), it **goes back**.
- It cannot remove anything from the YouTube app, only cover it. Changes of the YouTube interface can break the
  detection; then a new version comes (RepoShelf updates it).

## Settings

A simple screen with large text, in Hungarian and English (follows the phone's language):

- **Hide Shorts** – the main switch (also available as a "ShortStop" quick settings tile).
- **What to hide?** – Home, Subscriptions, "Videos" filter, Shorts player (go back), Shorts button, and if you want,
  search results too (off by default).
- **The cover** – colour: like the phone (light or dark), always light, always dark; a "Shorts hidden" label where
  something is covered (off by default).

## Switching it on

1. Install it (from RepoShelf or the releases page) and open it. The first screen explains why it needs the permission.
2. Tap **Open settings**: **Accessibility → Downloaded / Installed apps → ShortStop**, and switch it on. Android asks
   with a strong warning, because this permission gives wide access.
3. **From Android 13**, if the switch is grey or not allowed: open **App info** (there is a button in the app), tap
   **⋮** in the top right corner, choose **Allow restricted settings**, and try again.
4. Open YouTube. When YouTube notices an accessibility service, it may once offer its own "accessibility controls" for
   the player – that is YouTube's question, you can dismiss it.

## Privacy

- **No internet permission** (and no other permission either), no ads, no analytics, no account.
- What it sees on the YouTube screen is used only in that moment to find the Shorts: **it saves nothing, logs nothing
  and sends nothing**. The few switches stay on the phone and are not included in backups.
- The source code is public, anyone can check it.

## What it does not do

It only hides and covers. It does not block ads, does not download or record videos, does not change the YouTube app,
and is not a YouTube client of its own.

## Development

- Kotlin + Jetpack Compose, `minSdk` 24 (Android 7.0), `targetSdk` 36. Package name: `hu.ulpifex.rovidzar`.
- The detection (`detect/ShortsDetector.kt`) is plain Kotlin without Android; the JVM tests run on **anonymised**
  samples of the real YouTube app's (21.18) screen tree (`app/src/test/resources/fixtures`, made with
  `tools/sanitize_dump.py`).
- Build and tests: `./gradlew testDebugUnitTest lintDebug assembleDebug`. Release signing only from environment
  variables (`RELEASE_KEYSTORE_FILE`, `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`);
  without them the APK stays unsigned.

## Licence

[GPL-3.0](LICENSE). YouTube is a trademark of Google LLC. ShortStop is an independent, unofficial app; it has no
connection to Google or YouTube.
