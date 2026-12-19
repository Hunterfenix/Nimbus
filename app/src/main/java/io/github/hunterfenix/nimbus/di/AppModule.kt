package io.github.hunterfenix.nimbus.di

import io.github.hunterfenix.nimbus.BuildConfig
import io.github.hunterfenix.nimbus.core.data.db.NimbusDatabase
import io.github.hunterfenix.nimbus.core.data.location.AndroidDeviceLocationProvider
import io.github.hunterfenix.nimbus.core.data.location.DeviceLocationController
import io.github.hunterfenix.nimbus.core.data.location.DeviceLocationProvider
import io.github.hunterfenix.nimbus.core.data.settings.SettingsRepository
import io.github.hunterfenix.nimbus.core.data.alerts.AlertRepository
import io.github.hunterfenix.nimbus.core.data.alerts.BackgroundScheduler
import io.github.hunterfenix.nimbus.core.data.alerts.RegionData
import io.github.hunterfenix.nimbus.core.data.repository.AirQualityRepository
import io.github.hunterfenix.nimbus.core.data.repository.ActivityRepository
import io.github.hunterfenix.nimbus.core.source.openmeteo.OpenMeteoActivitySource
import io.github.hunterfenix.nimbus.feature.activities.activitiesFeatureModule
import io.github.hunterfenix.nimbus.core.data.repository.CompareRepository
import io.github.hunterfenix.nimbus.core.source.alerts.MeteoAlarmSource
import io.github.hunterfenix.nimbus.core.source.openmeteo.OpenMeteoAirQualitySource
import io.github.hunterfenix.nimbus.widget.alerts.WorkBackgroundScheduler
import io.github.hunterfenix.nimbus.core.data.repository.DatasetCache
import io.github.hunterfenix.nimbus.core.data.repository.ForecastRepository
import io.github.hunterfenix.nimbus.core.data.repository.ModelRunRepository
import io.github.hunterfenix.nimbus.core.source.ComparisonSource
import io.github.hunterfenix.nimbus.core.source.EnsembleSource
import io.github.hunterfenix.nimbus.core.source.ModelRunSource
import io.github.hunterfenix.nimbus.core.source.openmeteo.OpenMeteoComparisonSource
import io.github.hunterfenix.nimbus.core.source.openmeteo.OpenMeteoEnsembleSource
import io.github.hunterfenix.nimbus.core.source.openmeteo.OpenMeteoModelRunSource
import io.github.hunterfenix.nimbus.core.data.repository.LocationRepository
import io.github.hunterfenix.nimbus.core.domain.refresh.RefreshPolicy
import io.github.hunterfenix.nimbus.core.source.ForecastSource
import io.github.hunterfenix.nimbus.core.source.GeocodingSource
import io.github.hunterfenix.nimbus.core.source.http.HttpClientFactory
import io.github.hunterfenix.nimbus.core.source.openmeteo.OpenMeteoElevationSource
import io.github.hunterfenix.nimbus.core.source.openmeteo.OpenMeteoSnowfallSource
import io.github.hunterfenix.nimbus.core.source.satellite.GibsSnowCoverSource
import io.github.hunterfenix.nimbus.core.data.repository.SnowCoverRepository
import io.github.hunterfenix.nimbus.core.source.openmeteo.OpenMeteoConfig
import io.github.hunterfenix.nimbus.core.source.openmeteo.OpenMeteoForecastSource
import io.github.hunterfenix.nimbus.core.source.openmeteo.OpenMeteoGeocodingSource
import io.github.hunterfenix.nimbus.feature.forecast.forecastFeatureModule
import io.github.hunterfenix.nimbus.feature.locations.locationsFeatureModule
import io.github.hunterfenix.nimbus.widget.WidgetUpdater
import io.github.hunterfenix.nimbus.widget.gadgetbridge.GadgetbridgeSync
import io.github.hunterfenix.nimbus.core.data.export.WeatherExporter
import io.github.hunterfenix.nimbus.core.data.repository.ForecastUpdateListener
import io.github.hunterfenix.nimbus.core.data.repository.RadarRepository
import io.github.hunterfenix.nimbus.core.model.RadarProvider
import io.github.hunterfenix.nimbus.core.source.radar.DpcRadarSource
import io.github.hunterfenix.nimbus.core.source.radar.RadarSource
import io.github.hunterfenix.nimbus.core.source.radar.RainViewerApiSource
import io.github.hunterfenix.nimbus.feature.radar.radarFeatureModule
import java.time.Clock
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module
import io.github.hunterfenix.nimbus.feature.settings.settingsFeatureModule
import io.github.hunterfenix.nimbus.core.ui.locale.AppLocales

/** Rete e fonti dati: un solo HttpClient condiviso da tutte le fonti. */
val networkModule = module {
    single { HttpClientFactory.create(BuildConfig.VERSION_NAME) }
    // Base URL configurabili: OpenMeteoConfig accetta lambda, così un'istanza diversa
    // si collega senza ricreare il client.
    single { OpenMeteoConfig() }
    single<ForecastSource> { OpenMeteoForecastSource(get(), get()) }
    single<GeocodingSource> { OpenMeteoGeocodingSource(get(), get()) }
    single<EnsembleSource> { OpenMeteoEnsembleSource(get(), get()) }
    single<ComparisonSource> { OpenMeteoComparisonSource(get(), get()) }
    single<ModelRunSource> { OpenMeteoModelRunSource(get(), get()) }
    // Radar: LibreWXR e RainViewer parlano la stessa API (RainViewer v2), il DPC è un WMS.
    single {
        val settings = get<SettingsRepository>()
        mapOf(
            RadarProvider.LibreWxr to RainViewerApiSource(
                get(), RadarProvider.LibreWxr,
                // URL letto a ogni richiesta: l'istanza self-hosted si potrà impostare senza riavvii.
                metadataUrl = { settings.radar.first().libreWxrUrl },
                maxZoom = 12, attribution = "LibreWXR (OPERA, Radar-DPC CC BY-SA, …)",
            ),
            RadarProvider.RainViewer to RainViewerApiSource(
                get(), RadarProvider.RainViewer, { RainViewerApiSource.RAINVIEWER_PUBLIC },
                maxZoom = 7, attribution = "RainViewer",
            ),
            RadarProvider.Dpc to DpcRadarSource(get(), get()),
        )
    }
    single { RadarRepository(get(), get()) }
    single { GibsSnowCoverSource(get()) }
    single { OpenMeteoSnowfallSource(get(), get()) }
    single { OpenMeteoAirQualitySource(get()) }
    single { MeteoAlarmSource(get()) }
    single { OpenMeteoActivitySource(get(), get()) }
}

/** Persistenza e repository: singleton, così app e widget condividono cache e lock. */
val dataModule = module {
    single { NimbusDatabase.create(androidContext()) }
    single { get<NimbusDatabase>().locationDao() }
    single { get<NimbusDatabase>().forecastCacheDao() }
    single { RefreshPolicy() }
    single { OpenMeteoElevationSource(get(), get()) }
    single { LocationRepository(get(), get(), get<OpenMeteoElevationSource>()::elevation) }
    // Ogni download riuscito ridisegna subito i widget (stessa cache, nessuna chiamata in più).
    // Un'unica DatasetCache: lock e stato condivisi tra previsione, ensemble e confronto.
    single { DatasetCache(get(), get(), get()) }
    single {
        ForecastRepository(
            get(), get(), get(), get(), get(),
            listener = run {
                val widgets = WidgetUpdater.listener(androidContext())
                val koin = getKoin()
                // GadgetbridgeSync si risolve al momento della chiamata, non qui: dipende a sua
                // volta da ForecastRepository (dipendenza circolare altrimenti).
                ForecastUpdateListener { id ->
                    widgets.onForecastUpdated(id)
                    koin.get<GadgetbridgeSync>().schedule()
                }
            },
            ensembleSource = get(),
            cache = get(),
        )
    }
    single { CompareRepository(get(), get(), get()) }
    single { AirQualityRepository(get(), get()) }
    single { ActivityRepository(get(), get(), get()) }
    single { SnowCoverRepository(get(), get(), get()) }
    // Confini regionali caricati solo al primo uso (lazy): ~130 KB di JSON, non all'avvio.
    // Lingua delle allerte = lingua mostrata dall'app (MeteoAlarm Italia fornisce it ed en).
    single { AlertRepository(get(), { RegionData.load(androidContext()) }, get(), language = { AppLocales.resolve(androidContext().resources).language }) }
    single<BackgroundScheduler> { WorkBackgroundScheduler(androidContext()) }
    single { GadgetbridgeSync(androidContext(), get(), get(), get(), get(), get(), get()) }
    single<WeatherExporter> { get<GadgetbridgeSync>() }
    single { ModelRunRepository(get(), get()) }
    single { SettingsRepository(androidContext()) }
    single<DeviceLocationProvider> { AndroidDeviceLocationProvider(androidContext()) }
    // Scope dell'app per lavori che devono sopravvivere alle schermate (es. ricerca posizione).
    single<CoroutineScope> { CoroutineScope(SupervisorJob() + Dispatchers.Default) }
    single { DeviceLocationController(get(), get(), get(), get(), get(), get()) }
}

val appModule = module {
    // Un Clock iniettato rende testabili TTL di cache e "aggiornato alle" (nei test: Clock.fixed).
    single<Clock> { Clock.systemDefaultZone() }
    includes(networkModule, dataModule, forecastFeatureModule, locationsFeatureModule, radarFeatureModule, activitiesFeatureModule, settingsFeatureModule)
}
