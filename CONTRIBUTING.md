# Contributing to Nimbus

Thanks for your interest in Nimbus! Bug reports, translations and code contributions are welcome.

## Reporting bugs and requesting features

Open an issue using one of the templates. For bugs, include the app version, the device model
and the Android version. Screen size, font size and theme often matter, so mention them for
layout or readability problems.

Please don't post exact coordinates of your home in public issues. The city or a nearby town is
enough to reproduce forecast problems.

## Development setup

Follow [docs/BUILDING.md](docs/BUILDING.md). Any OS that runs a JDK 17+ and the Android SDK works
(Linux, macOS, Windows), with or without Android Studio.

Before opening a pull request, run:

```
./gradlew test
./gradlew assembleDebug
```

CI runs the same commands on Linux, Windows and macOS.

## Guidelines

- **Architecture**: keep dependencies one-way (`app → feature → data → source/domain → model`).
  Logic that does not need Android belongs in the pure Kotlin modules (`:core:model`,
  `:core:domain`, `:core:source`) and should come with JVM unit tests.
- **No proprietary dependencies**: no Google Play Services, Firebase, analytics, ads or closed
  SDKs. Nimbus must stay buildable and distributable on F-Droid.
- **Privacy**: don't add permissions or network requests to new hosts without discussing it in
  an issue first. Coordinates in "approximate" mode must never leave the device unrounded.
- **All devices**: the UI must work from small phones (320 dp wide) to tablets and foldables, in
  light and dark theme, with large font sizes, and with any dynamic color scheme. Chart series
  use the fixed palette in `core/ui/.../chart/ChartPalette.kt`, never `MaterialTheme` colors,
  so they stay readable whatever the wallpaper.
- **Strings**: every user-visible string goes in `res/values/strings.xml` (English, the default)
  and `res/values-it/strings.xml` (Italian). New languages are welcome: add a `values-<lang>`
  folder and the language to `localeFilters` in `app/build.gradle.kts`.
- **Code style**: follow the official Kotlin style (`kotlin.code.style=official`) and the
  repository's `.editorconfig`.
- **Third-party material**: if you copy or adapt code, data or assets, credit the source and
  license in `NOTICE` and in the file header. Licenses must be compatible with GPL-3.0-or-later.

## License

By contributing, you agree that your contributions are licensed under the GNU General Public
License v3.0 or later, the same license as the project.
