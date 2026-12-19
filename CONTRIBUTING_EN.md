# Contributing to Mov.

[中文](CONTRIBUTING.md) · [Project overview](README_EN.md)

Target `classical-clean` in [restinnotes/Mov](https://github.com/restinnotes/Mov/tree/classical-clean). Mov. is maintained independently of NeriPlayer. An upstream feature, an open PR and a published Mov. APK are not interchangeable.

## Build and test

Clone the repository with its submodules. The current branch uses JDK 17, Android SDK platform 37 (minimum API 28, target 36), NDK `27.0.12077973` and app CMake `3.22.1`. Use the Gradle wrapper; there is a single application, not separate official and classical flavours.

```sh
git clone --branch classical-clean --recurse-submodules https://github.com/restinnotes/Mov.git
cd Mov
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest :app:lintDebug
```

On Windows use `.\gradlew.bat` in place of `./gradlew`. See the [build and release guide (Chinese)](docs/maintainers/build-and-release.md) for APK paths, signing and release notes.

## Review checklist

- State the source and whether you changed search, playback, collections, downloads or local files. A video uploader is not necessarily the performer; a streaming cache is not a confirmed download.
- Keep package identity, data migrations and sync compatibility intact. Keep Chinese/English wording aligned. For a UI change, use [actual device captures](docs/screenshots/README.md); identify the tested build.
- Report what you tested on the host, emulator and physical device separately. A source inspection or host test is not a device result. For native USB work, also see the [host gate contract](app/src/main/cpp/tests/usb/config/host-gate-contract.md).
- Check [existing pull requests](https://github.com/restinnotes/Mov/pulls) before opening one. Do not publish private logs, credentials, signed media URLs or personal history.

Keep copyright notices, the [GPL-3.0 licence](LICENSE) and third-party notices. The [native source licence](app/src/main/cpp/README.md) has a narrow alternative grant; submitting a PR alone does not put a contribution under that grant.
