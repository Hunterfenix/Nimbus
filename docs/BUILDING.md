# Building and installing Nimbus

This guide covers building Nimbus on Linux, macOS and Windows and installing it on any Android
device running Android 8.0 (API 26) or later. You can use Android Studio or only the command line.

## Requirements

| Tool | Version | Notes |
|---|---|---|
| JDK | 17 or later (21 LTS recommended) | Gradle runs on it; the build targets Java 17 bytecode |
| Android SDK | platform `android-37.2`, build-tools `36.0.0` | Android Studio installs them for you |
| Git | any recent version | |
| Disk space | ~3 GB | SDK, Gradle distribution and dependency cache |

You don't need to install Gradle: the wrapper (`gradlew` / `gradlew.bat`) downloads the right
version on first run.

## Option A: Android Studio

1. Install [Android Studio](https://developer.android.com/studio). It includes a JDK and the SDK manager.
2. **File → Open** and select the cloned `Nimbus` folder.
3. Let Gradle sync finish. If Studio prompts for missing SDK packages, install them.
4. Pick the `app` run configuration and a device or emulator, then press **Run**.

Studio writes `local.properties` with the SDK path for you.

## Option B: command line

### 1. Install a JDK

- **Linux**: install OpenJDK 21 from your distribution (for example `openjdk-21-jdk` on
  Debian/Ubuntu, `java-21-openjdk-devel` on Fedora or `jdk21-openjdk` on Arch Linux).
- **macOS**: `brew install --cask temurin@21`, or any other JDK 17+ distribution.
- **Windows**: install [Eclipse Temurin 21](https://adoptium.net/) and select "Set JAVA_HOME".

Check it with `java -version`.

### 2. Install the Android SDK command-line tools

Download the "Command line tools only" package for your OS from
<https://developer.android.com/studio#command-line-tools-only>. Unzip it so the tools end up
in `<sdk>/cmdline-tools/latest/`. `sdkmanager` works out the SDK root from that location.

| OS | Usual SDK location |
|---|---|
| Linux | `~/Android/Sdk` |
| macOS | `~/Library/Android/sdk` |
| Windows | `%LOCALAPPDATA%\Android\Sdk` |

Then accept the licenses and install the packages:

```
<sdk>/cmdline-tools/latest/bin/sdkmanager --licenses
<sdk>/cmdline-tools/latest/bin/sdkmanager "platforms;android-37.2" "build-tools;36.0.0" "platform-tools"
```

On Windows, run `sdkmanager.bat`. If a package is missing, the Android Gradle Plugin downloads
it on the first build once you have accepted the licenses.

### 3. Point the build at the SDK

Set the `ANDROID_HOME` environment variable to the SDK folder, or create `local.properties` in
the project root (it is ignored by Git):

```
sdk.dir=/path/to/Android/Sdk
```

On Windows, escape backslashes or use forward slashes, for example `sdk.dir=C:/Users/you/AppData/Local/Android/Sdk`.

### 4. Clone and build

```
git clone https://github.com/Hunterfenix/Nimbus.git
cd Nimbus
./gradlew assembleDebug test
```

On Windows (Command Prompt or PowerShell), use `gradlew.bat assembleDebug test`.

The first build downloads Gradle and the dependencies (about 1 GB in `~/.gradle`) and takes a
few minutes. Later builds are incremental and use the build cache.

## Installing on a device

### Enable USB debugging

1. Open **Settings → About phone** and tap **Build number** seven times. The menu name varies by
   manufacturer: on some phones it is under **Software information**.
2. Open **Settings → System → Developer options** and turn on **USB debugging**.
3. Connect the phone with a USB cable while it is unlocked. Some systems turn off USB data while
   the screen is locked.
4. On the computer, run `adb devices` (`adb` is in `<sdk>/platform-tools`). Accept the
   "Allow USB debugging?" prompt on the phone. The device should be listed as `device`, not
   `unauthorized`.

On Windows, some manufacturers need their own USB driver. On Linux, your user may need udev
rules for Android devices (most distributions ship them as `android-udev` or similar).

You can also install over Wi-Fi with **Wireless debugging** (Android 11+); see
`adb pair --help`.

### Choose the right APK

The build produces one APK per CPU architecture plus a universal APK, named
`nimbus-<version>-<architecture>.apk` (debug builds end in `-debug.apk`):

| APK | Devices |
|---|---|
| `nimbus-<version>-arm64-v8a.apk` | almost all phones from recent years |
| `nimbus-<version>-armeabi-v7a.apk` | older or entry-level 32-bit phones |
| `nimbus-<version>-x86_64.apk` | emulators and x86 Chromebooks |
| `nimbus-<version>-universal.apk` | any device (larger download) |

To check a connected device's architecture, run `adb shell getprop ro.product.cpu.abi`.
`./gradlew installDebug` picks the right APK automatically.

### Install and launch

```
./gradlew installDebug
adb shell am start -n io.github.hunterfenix.nimbus.debug/io.github.hunterfenix.nimbus.MainActivity
```

Or install a specific APK by hand:

```
adb install -r app/build/outputs/apk/debug/nimbus-<version>-universal-debug.apk
```

The debug build uses the application ID `io.github.hunterfenix.nimbus.debug`, so it can be
installed next to a release build.

### Release build

Debug builds are much slower at runtime: a debuggable app runs without ahead-of-time compilation,
baseline profiles or R8 optimization. For everyday use, install the release build:

```
./gradlew assembleRelease
adb install -r app/build/outputs/apk/release/nimbus-<version>-universal.apk
```

## Release signing

Without signing configuration, release APKs are signed with the local debug key
(`~/.android/debug.keystore`). That is fine for testing on your own devices, but such APKs must
not be distributed. An APK signed with a different key cannot be installed over an existing one;
uninstall the app first (`adb uninstall io.github.hunterfenix.nimbus`).

To sign with a real key, create a keystore once:

```
keytool -genkeypair -v -keystore nimbus-release.jks -alias nimbus -keyalg RSA -keysize 4096 -validity 10000
```

Then provide the credentials in **one** of these two ways. Never commit them: `*.jks`,
`*.keystore` and `keystore.properties` are ignored by Git.

**`keystore.properties`** in the project root (paths are relative to the project root):

```
storeFile=nimbus-release.jks
storePassword=…
keyAlias=nimbus
keyPassword=…
```

**Environment variables** (useful in CI). They take priority over the file:

```
NIMBUS_KEYSTORE_FILE=/absolute/path/to/nimbus-release.jks
NIMBUS_KEYSTORE_PASSWORD=…
NIMBUS_KEY_ALIAS=nimbus
NIMBUS_KEY_PASSWORD=…
```

## Automated releases

Pushing a tag such as `v0.8.0` runs `.github/workflows/release.yml`. The workflow:

1. checks that the tag matches `appVersionName` in `app/build.gradle.kts`;
2. runs the unit tests and builds the release APKs, signed with the repository's key;
3. publishes a GitHub Release with the APKs, a `SHA256SUMS.txt` file and generated release notes.

One-time setup, in the repository's **Settings → Secrets and variables → Actions**:

| Secret | Value |
|---|---|
| `KEYSTORE_BASE64` | the keystore file, Base64-encoded |
| `KEYSTORE_PASSWORD` | the keystore password |
| `KEY_ALIAS` | the key alias |
| `KEY_PASSWORD` | the key password |

To encode the keystore:

```
base64 -w0 nimbus-release.jks                                                # Linux
base64 -i nimbus-release.jks                                                 # macOS
[Convert]::ToBase64String([IO.File]::ReadAllBytes("nimbus-release.jks"))     # Windows PowerShell
```

If any secret is missing the workflow stops before building, so an APK signed with a debug key is
never published. Keep a safe backup of the keystore: without it, no future update can be installed
over the published versions.

To publish a release:

1. increase `versionCode` and set `appVersionName` in `app/build.gradle.kts`, then commit;
2. tag and push: `git tag v0.8.0` and `git push origin v0.8.0`;
   or, without a terminal, open **Actions → Release → Run workflow** on GitHub (also from the
   GitHub mobile app): the workflow creates the tag `v<appVersionName>` itself on the selected
   branch, and refuses to run if that release already exists.

## Tests

```
./gradlew test                                    # JVM unit tests (domain, parsers, repositories, DI graph)
./gradlew :feature:forecast:recordRoborazziDebug  # render screenshots into feature/forecast/src/test/screenshots/
./gradlew :feature:forecast:verifyRoborazziDebug  # fail if the UI differs from the recorded screenshots
```

Screenshot tests run on the JVM through Robolectric, so they need no device or emulator.

## Logs and uninstalling

```
adb logcat --pid=$(adb shell pidof io.github.hunterfenix.nimbus.debug)   # Linux/macOS shells
adb logcat | grep -i nimbus                                              # alternative
adb uninstall io.github.hunterfenix.nimbus.debug
```

On Windows PowerShell, use `adb logcat | Select-String -Pattern nimbus`.

## Troubleshooting

- **`SDK location not found`**: set `ANDROID_HOME` or create `local.properties` (step 3).
- **`Unsupported class file major version`** or a Gradle JVM error: Gradle is running on a JDK
  that is too old. Point `JAVA_HOME` at JDK 17 or later.
- **`./gradlew: Permission denied`** (Linux/macOS): run `chmod +x gradlew`.
- **`/usr/bin/env: 'sh\r'`** or similar: the scripts were checked out with Windows line endings.
  The repository's `.gitattributes` prevents this on fresh clones. If it happens with an older
  clone, clone the repository again.
- **`INSTALL_FAILED_UPDATE_INCOMPATIBLE`**: the installed app was signed with a different key.
  Uninstall it first.
- **`INSTALL_FAILED_NO_MATCHING_ABIS`**: you installed an APK for another architecture. Use the
  universal APK or `./gradlew installDebug`.
