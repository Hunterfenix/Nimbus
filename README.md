# Nimbus

Nimbus is a native, open-source Android weather app (GPL-3.0-or-later) built around
**privacy** and **forecast accuracy**. It compares several weather models side by side and
shows **forecast uncertainty** from ensemble runs, so you can see how confident a forecast is.

It runs on any Android phone or tablet with Android 8.0 (API 26) or later. It does not need
Google Play Services, so it also works on de-Googled systems such as LineageOS, GrapheneOS
and /e/OS.

- [Building and installing](docs/BUILDING.md)
- [Contributing](CONTRIBUTING.md)
- [Third-party notices and data attribution](NOTICE)

## Features

- **Forecast**: current conditions, a 2-hour precipitation nowcast (15-minute steps), 48-hour
  charts (temperature, precipitation, wind, clouds, pressure, humidity) and a daily forecast
  (7 days by default, configurable from 3 to 16).
- **Weather models**: choose a model per location (best match, ICON-2I, ECMWF IFS,
  ICON-EU/D2/seamless, AROME HD, ARPEGE, GFS). Each model is offered only where it covers
  the point. In Italy, **Auto Italia** blends ICON-2I (2 km) with ECMWF for the longer range.
- **Uncertainty**: the ECMWF ENS (51 members) and ICON EPS (40 members) ensembles give
  P10/P50/P90 bands, precipitation probability counted across members, and a daily
  reliability score.
- **Model comparison**: up to six models on the same charts, with a plain-language summary
  of where they agree and disagree.
- **Rain radar**: MapLibre map with animated frames from LibreWXR, RainViewer or the Italian
  Civil Protection composite.
- **Air quality**: European AQI, pollutants and pollen from CAMS.
- **Weather alerts**: MeteoAlarm alerts for Italy, with optional notifications.
- **Activity profiles**: astronomy (darkness, Moon, cloud layers), fishing and hunting
  (pressure trend, wind), gardening (frost, evapotranspiration) and solar PV yield.
- **Home-screen widgets**: compact, hourly and radar.
- **Wearables**: forecasts can be sent to watches and fitness bands through
  [Gadgetbridge](https://gadgetbridge.org/).
- **Languages**: English and Italian. Nimbus follows the phone's languages automatically (falling
  back to English) and the language can be changed in Settings; on Android 13+ this is the
  system's per-app language, also available in Android's app settings.
- **Readable charts**: chart series use a fixed, colorblind-safe palette, so they stay readable
  with any wallpaper or device theme. Touch or drag on a chart to see the time and values.
- **Units**: temperature (°C, °F), wind (km/h, m/s, mph, kn), pressure (hPa, mmHg, inHg) and
  precipitation (mm, in). By default each follows the conventions of the phone's region (for
  example °F, mph and inches in the United States, mph with °C in the United Kingdom).
- **Settings**: language, theme (system, light or dark, optional wallpaper colors on Android 12+),
  forecast length, units, "My location" mode, alert notifications, Gadgetbridge, and app information, in one screen.

## Privacy

- No proprietary dependencies: no Google Play Services, Firebase, analytics or ads. The app
  is suitable for F-Droid.
- `INTERNET` is the only required permission. Location is optional and off by default. In
  "approximate" mode, coordinates are snapped to a ~2 km grid **before** they leave the device.
- Data is sent only to the weather and map services you choose.

### Permissions

| Permission | Type | Purpose |
|---|---|---|
| `INTERNET` | normal | download forecasts |
| `ACCESS_COARSE_LOCATION` | runtime, optional | approximate "My location" (the default when enabled) |
| `ACCESS_FINE_LOCATION` | runtime, optional | only for "precise" location mode |
| `POST_NOTIFICATIONS` | runtime, optional | alert notifications (Android 13+), requested only when enabled |
| `WAKE_LOCK`, `ACCESS_NETWORK_STATE`, `RECEIVE_BOOT_COMPLETED` | normal (from WorkManager) | widget refresh, "network required" constraint, rescheduling after reboot |
| `ACCESS_WIFI_STATE` | normal (from MapLibre) | connectivity state for the map |

Nimbus never asks for `ACCESS_BACKGROUND_LOCATION`. The location updates only while the app is
open, and widgets use the last known position. In approximate mode, only the center of a ~2 km
cell is stored in the database and sent in requests.

## Architecture

```
:app                 Activity, navigation, dependency graph (Koin), Application
:core:model          pure Kotlin: immutable models (GeoPoint, LocationMode, …)
:core:domain         pure Kotlin: logic (coordinate privacy, Auto Italia merge, ensemble statistics, activity profiles)
:core:source         pure Kotlin + Ktor: WeatherSource interface and sources (Open-Meteo, RainViewer, MeteoAlarm, …)
:core:ui             Android: Material 3 theme, shared components, Canvas charts
:core:data           Android: Room (locations + gzip forecast cache), stale-while-revalidate repositories
:feature:forecast    location pager, current conditions, nowcast, 48 h charts, daily forecast, model comparison
:feature:locations   search (geocoding), add, reorder, delete, location mode
:feature:radar       MapLibre radar map with OSM tiles, animation, opacity, selectable sources
:feature:activities  activity profiles (astronomy, fishing/hunting, garden, solar PV)
:feature:settings    settings screen (language, appearance, location, notifications, devices, about)
:widget              Glance widgets (compact, hourly, radar), WorkManager workers, alert notifications, Gadgetbridge
build-logic          shared Gradle convention plugins (android.application/library/compose, jvm.library)
```

Dependencies point one way: `app → feature → data → source/domain → model`. The three pure
`core` modules do not depend on Android, so their tests run on the JVM in seconds.

### Data flow

```
UI ──observe──▶ ForecastRepository ──Flow──▶ Room (original JSON, gzip)   ◀── single source of truth for the UI
                      │ refresh()
                      ▼
                RefreshPolicy (30 min TTL · max 1 forced refresh/min · exponential backoff · 30 min pause after HTTP 429)
                      │ fetch
                      ▼
                ForecastSource (Open-Meteo: one request per location with every variable)
```

- At startup the cached forecast shows right away, even offline. A refresh runs only when needed.
- A `Mutex` per location means the app and widgets asking at the same time trigger one download.
- The original response is stored and re-parsed on every read, so model changes need no database migration.

Cache lifetimes: forecast 30 min · ensemble 3 h · comparison 1 h (fetched only when the screen is opened).

### Radar sources

| Source | Frames | Max zoom | Notes |
|---|---|---|---|
| LibreWXR (default) | past 2 h + 60 min nowcast, every 10 min | 12 | RainViewer v2-compatible API, self-hostable |
| RainViewer | past 2 h | 7 | free for personal use, single color scheme |
| Italian Civil Protection (DPC) | 2 h, every 10 min (~15 min delay) | 12 | WMS EPSG:3857, Italy only, CC BY-SA |

Each frame is a preloaded MapLibre raster layer, so the animation only changes opacity. The
radar widget renders the OSM map (cached on disk) and the latest observed frame in a worker
every 15 minutes, only while a radar widget is on the home screen.

### Technical choices

| Area | Choice | Why |
|---|---|---|
| Build | AGP 9 + Gradle 9 + version catalog + convention plugins | built-in Kotlin support in AGP 9; shared configuration lives in one place |
| SDK | min 26, target 37 | API 26 has native `java.time` (no desugaring) and adaptive icons |
| DI | Koin | no annotation processing (faster builds); the graph is verified by a JVM test |
| Network | Ktor 3 (OkHttp engine) + kotlinx.serialization | MockEngine for pure JVM tests, retry/backoff as plugins |
| Navigation | Navigation 3 | Compose-native API, back stack as plain state |
| Charts | hand-drawn Compose Canvas | uncertainty bands, wind arrows and cloud layers with no extra library |
| Maps | MapLibre Native | GPU rendering, raster layers with opacity, BSD-licensed |

## Quick start

You need JDK 17–25 and the Android SDK; see [docs/BUILDING.md](docs/BUILDING.md) for setup on
Linux, macOS and Windows.

```
./gradlew assembleDebug            # debug APKs
./gradlew test                     # JVM unit tests
./gradlew assembleRelease          # optimized release APKs (R8)
```

On Windows, use `gradlew.bat` instead of `./gradlew`.

Signed APKs for each version are published on the GitHub Releases page; see
[Automated releases](docs/BUILDING.md#automated-releases). Local builds are written to `app/build/outputs/apk/`. There is one per ABI plus a universal APK that
installs on any device.

## License

Nimbus is licensed under the GNU General Public License v3.0 or later. See [LICENSE](LICENSE)
and [NOTICE](NOTICE) for third-party code, data and services.
