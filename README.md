# File by File

A real phone-cleaning app with a game's manners, by [Kralnu Games](https://kralnugames.com). Your files are scattered across a pixel-art floor. Sort them into **Keep**, **Bin** and **Later**, check the bin, and send it to Android's trash.

- Real files, real sizes, real percentages. What the app can't see, it says it can't see.
- Nothing moves until you've reviewed the bin *and* said yes to Android.
- Lists the apps you installed, and uninstalls the ones you pick. System apps are left alone.
- Full-screen preview: zoom photos, play videos, read PDFs and text, and choose a pile without leaving.
- Optional all-files access, off until you switch it on, to tidy PDFs, zips and the whole Download folder too.
- No internet permission, no accounts, no ads, no tracking.
- Android 11 or newer. Sibling to [Brick by Brick](https://github.com/kralnu90/brick-by-brick).

Status: v0.4.0, a personal build for testing. Not on the Play Store and not announced.

## Building it

Needs JDK 17 or newer and the Android SDK (platform 36).

```
./gradlew :core:test            # the safety rules and the maths, no phone needed
./gradlew :app:assemblePlaytest # app/build/outputs/apk/playtest/app-playtest.apk, full speed, for trying on a phone
```

`tests/device_test.py` plays the app on an emulator with throwaway files and compares its answers with what was really made. Never point it at a real phone; it refuses to run on one.

Signing: [docs/SIGNING.md](docs/SIGNING.md). How it all fits together: [NOTES.md](NOTES.md).
