# Multi Space (MVP)

Make several separate copies of an installed Android app. Built on NewBlackbox (Apache-2.0).

## Build
- GitHub: push this folder to your own repo, open Actions, run "Build MVP APK", download the artifact.
- Android Studio: open the folder, install NDK 29.0.13846066, then run the `mvp` configuration.

## Use
Tap "+ Add copy", pick an app, tap the copy to open it. Long press to rename, clear or delete. Tap "Report" to share logs when something fails.

## Before releasing
- The engine manifest requests a very large set of permissions (SMS, calls, location and more). Trim it.
- It targets Android SDK 28, which Google Play does not accept.
- Keep the LICENSE file and credit the engine.
