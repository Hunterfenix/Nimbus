# Nimbus

App meteo Android nativa, open source (GPL-3.0), orientata a **privacy** e **accuratezza**.
Unisce la leggerezza e i permessi minimi di Cirrus con la ricchezza di fonti di Breezy Weather, e aggiunge
**confronto multi-modello** e **incertezza delle previsioni** (ensemble).

> Stato: **milestone 1** (scheletro del progetto). Setup e installazione: [docs/setup-arch.md](docs/setup-arch.md).

## Principi

- Zero dipendenze proprietarie: niente Google Play Services, Firebase, analytics, ads. Compatibile F-Droid.
- Un solo permesso obbligatorio (`INTERNET`). Posizione facoltativa e spenta di default; in modalità
  "approssimata" le coordinate vengono agganciate a una griglia di ~2 km **prima** di lasciare il telefono.
- Nessun dato inviato a server diversi dalle fonti meteo scelte dall'utente.

## Moduli

```
:app            Activity, navigazione, grafo DI (Koin), Application
:core:model     Kotlin puro — modelli immutabili (GeoPoint, LocationMode, …)
:core:domain    Kotlin puro — logica: privacy coordinate, unione "Auto Italia", affidabilità ensemble, profili
:core:source    Kotlin puro + Ktor — interfaccia WeatherSource e fonti (Open-Meteo, RainViewer, MeteoAlarm, …)
:core:ui        Android — tema Material 3 (colori dinamici), componenti, grafici in Canvas
build-logic     convention plugin Gradle condivisi (android.application/library/compose, jvm.library)
```

In arrivo: `:core:data` (Room, DataStore, repository; M2), `:feature:*` (forecast, compare, radar, profiles,
settings) e `:widget` (Glance; M5).

Le dipendenze vanno in una sola direzione: `app → feature → data → source/domain → model`.
I tre moduli `core` "puri" non vedono Android: i test girano sulla JVM in pochi secondi.

## Scelte tecniche

| Area | Scelta | Perché |
|---|---|---|
| Build | AGP 9.5 + Gradle 9.9 + version catalog + convention plugin | Kotlin integrato in AGP 9; config ripetuta in un solo posto |
| SDK | min 26, target 37, compile 37.2 | 26 = `java.time` nativo (niente desugaring) e icone adattive |
| DI | Koin 4.2 | Niente annotation processing (build più rapidi); il grafo è verificato da un test JVM |
| Rete | Ktor 3 (engine OkHttp) + kotlinx.serialization | MockEngine per test JVM puri, retry/backoff come plugin |
| Navigazione | Navigation 3 | API nativa Compose, back stack come semplice lista di stato |
| Grafici | Compose Canvas a mano | Bande d'incertezza, frecce vento, strisce nubi: fuori dal modello di Vico; 0 KB in più |
| Mappe | MapLibre Native (M4) | Rendering GPU, layer raster con opacità, open source BSD |

## Build

```
./gradlew assembleDebug test       # APK debug + test unitari
./gradlew assembleRelease          # APK release con R8 (non firmato fino a M9)
```

APK in `app/build/outputs/apk/`, uno per ABI (Pixel 8 Pro → `arm64-v8a`).

## Licenza

GPL-3.0-or-later, vedi [LICENSE](LICENSE) e [NOTICE](NOTICE).
