# VR CyberDeck for Meta Quest

A Quest-native port of [VR CyberDeck](https://github.com/DeliciousMeatPop/VRCD) (a fork of
ApprenticeVR): sideload APK/OBB releases, browse your library and manage installed apps
directly on the headset - no PC required.

## How it works

| Desktop build (Electron) | This build (Android/Quest) |
| --- | --- |
| ADB from PC to headset | **Shizuku** UserService running with shell identity on-device |
| rclone binary for HTTP/mirrors | Native OkHttp client (same `baseUri` + `X-API-Key` protocol) |
| `adb install` | `pm install -r -g` via Shizuku (fallback: system package installer) |
| `adb push` OBB | shell `cp` to `/sdcard/Android/obb/<pkg>` with size verification |
| rclone download | Resumable HTTP downloads with parallel transfer queue |
| 7-Zip binary | Apache Commons Compress (7z incl. split volumes + password, zip) |

## Requirements

- Meta Quest 2/3/Pro (Android 12L), Shizuku installed for full functionality
- Developer mode + wireless debugging enabled to start Shizuku on-device
- A library server (VRCD server config JSON or compatible HTTP endpoint)

## Build

```bash
export ANDROID_HOME=~/Android/Sdk
./gradlew :app:assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`

## Architecture

```
app/src/main/java/com/deliciousmeatpop/vrcd/
  data/       models, persistent settings
  library/    server sync (meta.7z), game list parsing, archive extraction
  transfer/   parallel download/extract/install queue
  install/    Shizuku-based APK install, OBB copy, app launch/uninstall
  shizuku/    Shizuku permission + UserService bridge
  service/    IDeckService AIDL + DeckUserService (runs as shell)
  update/     GitHub releases update checker
  logs/       in-app log ring + log export/upload
  ui/         Compose UI (cyberpunk theme), screens, view model
```

## Status

Early port. Working: library sync, resumable downloads, 7z/zip extraction, APK install,
OBB copy, app launch/uninstall, update check, log export/upload.

Next: rclone remote backends beyond plain HTTP (WebDAV/SFTP/S3), split-APK
(`install-multiple`), `install.txt` script support, ADB console/macros, trailer view.

## License

GPL-3.0 - see [LICENSE](LICENSE) and [NOTICE](NOTICE).

This project is derived from [VR CyberDeck](https://github.com/DeliciousMeatPop/VRCD),
which in turn is based on [ApprenticeVR](https://github.com/jimzrt/apprenticeVr).
Both upstream projects are licensed under GPL-3.0.

