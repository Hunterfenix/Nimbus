# Nimbus

App meteo Android nativa, open source (GPL-3.0), orientata a **privacy** e **accuratezza**.
Unisce la leggerezza e i permessi minimi di Cirrus con la ricchezza di fonti di Breezy Weather, e aggiunge
**confronto multi-modello** e **incertezza delle previsioni** (ensemble).

> Stato: **milestone 6** (qualità dell'aria, allerte, notifiche); fatte anche 1–5. Setup e installazione: [docs/setup-arch.md](docs/setup-arch.md).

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
:core:data      Android — Room (località + cache previsioni gzip), repository "stale-while-revalidate"
:feature:forecast   pager delle località, condizioni attuali, prossime 2 h, 48 h, 16 giorni
:feature:locations  ricerca (geocoding), aggiunta, ordinamento, eliminazione, modalità posizione
:feature:radar  mappa radar MapLibre + tile OSM, animazione, opacità, sorgenti selezionabili
:widget         widget Glance (compatto, orario, radar) + worker WorkManager
build-logic     convention plugin Gradle condivisi (android.application/library/compose, jvm.library)
```

In arrivo: `:feature:compare`, `:feature:radar`, `:feature:profiles`, `:feature:settings`, widget radar (con M4).

### Modelli e incertezza

- **Modello per località**: Auto Italia (default dentro il dominio di ICON-2I), best match, ICON-2I,
  ECMWF IFS, ICON-EU/D2/seamless, AROME HD, ARPEGE, GFS — ciascuno solo dove copre il punto
  (domini dai `meta.json` di Open-Meteo).
- **Auto Italia**: una richiesta con `models=italia_meteo_arpae_icon_2i,ecmwf_ifs`; ora per ora e
  variabile per variabile si usa ICON-2I se c'è, poi ECMWF. Il giornaliero è ricalcolato dall'orario fuso.
- **Ensemble**: ECMWF ENS (51 membri) + ICON EPS (40) fusi → P10/P50/P90, probabilità di pioggia
  contata sui membri, affidabilità giornaliera (dispersione della massima + accordo sulla pioggia).
- **Confronto**: fino a 6 modelli in una richiesta, grafici sovrapposti, riassunto "concordano/divergono".
- **Ora della corsa** dal `meta.json` di ciascun modello.

TTL: previsione 30 min · ensemble 3 h · confronto 1 h (solo quando lo apri).

### Radar

| Sorgente | Frame | Zoom max | Note |
|---|---|---|---|
| LibreWXR (default) | 2 h passate + 60 min nowcast, ogni 10' | 12 | API compatibile RainViewer v2, self-hostable; in Italia usa il composito DPC |
| RainViewer | 2 h passate | 7 | uso personale, un solo schema colore |
| Protezione Civile | 2 h, ogni 10' (dati ogni 5', ~15' di ritardo) | 12 | WMS EPSG:3857 con `time`, solo Italia, CC BY-SA |

Ogni frame è uno strato raster MapLibre già caricato: l'animazione cambia solo l'opacità.
Il widget radar compone mappa OSM (in cache su file) + ultimo frame osservato in un worker ogni 15 min,
attivo solo mentre il widget è sulla home.

### Qualità dell'aria e allerte

- **Aria**: Open-Meteo Air Quality (CAMS Europa ~11 km): EAQI con le classi e i colori EEA,
  PM2.5/PM10/NO₂/O₃/SO₂, pollini in stagione, grafico 48 h. TTL 1 h, stessa cache delle previsioni.
- **Allerte MeteoAlarm (Italia)**: feed Atom (~34 KB) ogni 30 min, dettaglio CAP 1.2 (it/en) solo
  per le allerte nuove della regione. La regione si ricava OFFLINE dal punto con i confini ISTAT
  semplificati (point-in-polygon), quindi funziona anche per "La mia posizione".
- **Notifiche**: opt-in; `POST_NOTIFICATIONS` chiesto solo all'attivazione; worker ogni 30 min;
  una notifica per allerta (identificatori persistenti), che scompare alla scadenza.

### Permessi

| Permesso | Tipo | Perché |
|---|---|---|
| `INTERNET` | normale | scaricare le previsioni |
| `ACCESS_COARSE_LOCATION` | runtime, facoltativo | "La mia posizione" approssimata (default quando la attivi) |
| `ACCESS_FINE_LOCATION` | runtime, facoltativo | solo per la modalità "esatta" |
| `POST_NOTIFICATIONS` | runtime, facoltativo | notifiche allerte (Android 13+), chiesto solo se le attivi |
| `WAKE_LOCK`, `ACCESS_NETWORK_STATE`, `RECEIVE_BOOT_COMPLETED` | normali (da WorkManager) | aggiornamento widget, vincolo "solo con rete", ripianificazione dopo il riavvio |
| `ACCESS_WIFI_STATE` | normale (da MapLibre) | stato della connessione per la mappa |

Nessun `ACCESS_BACKGROUND_LOCATION`: la posizione si aggiorna solo ad app aperta; i widget usano l'ultima rilevata.
In modalità approssimata nel database (e quindi nelle richieste) entra solo il centro di una cella di ~2 km.

### Flusso dati

```
UI ──observe──▶ ForecastRepository ──Flow──▶ Room (JSON originale, gzip)   ◀── unica fonte per la UI
                      │ refresh()
                      ▼
                RefreshPolicy (TTL 30 min · max 1 forzato/min · backoff esponenziale · pausa 30 min dopo 429)
                      │ Fetch
                      ▼
                ForecastSource (Open-Meteo: 1 richiesta per località con tutte le variabili)
```

- All'avvio si vede subito la cache, anche offline; poi si aggiorna solo se serve.
- Un `Mutex` per località: app e (in futuro) widget che chiedono insieme fanno un solo download.
- Si salva la risposta originale e la si reinterpreta a ogni lettura: niente migrazioni del DB se cambia il modello.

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

## Test

```
./gradlew test                                   # unit test JVM (dominio, parser, repository, DI)
./gradlew :feature:forecast:recordRoborazziDebug # screenshot della schermata in src/test/screenshots/
./gradlew :feature:forecast:verifyRoborazziDebug # fallisce se la UI cambia rispetto agli screenshot salvati
```

## Build

```
./gradlew assembleDebug test       # APK debug + test unitari
./gradlew assembleRelease          # APK release con R8 (non firmato fino a M9)
```

APK in `app/build/outputs/apk/`, uno per ABI (Pixel 8 Pro → `arm64-v8a`).

## Licenza

GPL-3.0-or-later, vedi [LICENSE](LICENSE) e [NOTICE](NOTICE).
