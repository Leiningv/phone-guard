# Phone Guard

Android app for a missing phone. Text `FIND` and your PIN to it from any phone. It locks, replies with its location, and sends a new location every 2 minutes for an hour. Text `STOP` and your PIN to end that.

It works with SMS, and with RCS chats in Google Messages and Samsung Messages. It can't answer while the phone is off or has no signal.

## Install

Download [`PhoneGuard.apk`](PhoneGuard.apk) and open it on the phone. After that, it updates itself.

## Build

    sh build.sh

Needs `aapt`, `dalvik-exchange`, `zipalign`, `apksigner`, a JDK, and `org.robolectric:android-all:10-robolectric-5803371` from Maven Central.

The signing key (`phoneguard.keystore`) goes next to this folder and is **not in the repo**. Updates only install if they are signed with that same key, so keep a backup.

## Test

- `test/CommandTest.java`: how the code is matched
- `test/SimTest.java`: the whole app on simulated Android 16 (Robolectric 4.16)

## Release an update

1. Raise `--version-code` and `--version-name` in `build.sh`, then build and run the tests.
2. Copy `out/PhoneGuard.apk` here and update `latest.json` (`versionCode`, `versionName`, `notes`, `sha256`), then push to `main`.

The app checks `latest.json` when it opens and once a day.
