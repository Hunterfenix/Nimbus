package io.github.hunterfenix.nimbus.di

import io.github.hunterfenix.nimbus.BuildConfig
import io.github.hunterfenix.nimbus.core.data.db.NimbusDatabase
import io.github.hunterfenix.nimbus.core.data.location.AndroidDeviceLocationProvider
import io.github.hunterfenix.nimbus.core.data.location.DeviceLocationController
import io.github.hunterfenix.nimbus.core.data.location.DeviceLocationProvider
import io.github.hunterfenix.nimbus.core.data.settings.SettingsRepository
import io.github.hunterfenix.nimbus.core.data.repository.CompareRepository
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
import io.github.hunterfenix.nimbus.core.source.openmeteo.OpenMeteoConfig
import io.github.hunterfenix.nimbus.core.source.openmeteo.OpenMeteoForecastSource
import io.github.hunterfenix.nimbus.core.source.openmeteo.OpenMeteoGeocodingSource
import io.github.hunterfenix.nimbus.feature.forecast.forecastFeatureModule
import io.github.hunterfenix.nimbus.feature.locations.locationsFeatureModule
import io.github.hunterfenix.nimbus.widget.WidgetUpdater
import java.time.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

/** Rete e fonti dati: un solo HttpClient condiviso da tutte le fonti. */
val networkModule = module {
    single { HttpClientFactory.create(BuildConfig.VERSION_NAME) }
    // Base URL configurabile: le impostazioni (milestone 8) sostituiranno queste lambda.
    single { OpenMeteoConfig() }
    single<ForecastSource> { OpenMeteoForecastSource(get(), get()) }
    single<GeocodingSource> { OpenMeteoGeocodingSource(get(), get()) }
    single<EnsembleSource> { OpenMeteoEnsembleSource(get(), get()) }
    single<ComparisonSource> { OpenMeteoComparisonSource(get(), get()) }
    single<ModelRunSource> { OpenMeteoModelRunSource(get(), get()) }
}

/** Persistenza e repository: singleton, così app e (in futuro) widget condividono cache e lock. */
val dataModule = module {
    single { NimbusDatabase.create(androidContext()) }
    single { get<NimbusDatabase>().locationDao() }
    single { get<NimbusDatabase>().forecastCacheDao() }
    single { RefreshPolicy() }
    single { LocationRepository(get(), get()) }
    // Ogni download riuscito ridisegna subito i widget (stessa cache, nessuna chiamata in più).
    // Un'unica DatasetCache: lock e stato condivisi tra previsione, ensemble e confronto.
    single { DatasetCache(get(), get(), get()) }
    single {
        ForecastRepository(
            get(), get(), get(), get(), get(),
            listener = WidgetUpdater.listener(androidContext()),
            ensembleSource = get(),
            cache = get(),
        )
    }
    single { CompareRepository(get(), get(), get()) }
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
    includes(networkModule, dataModule, forecastFeatureModule, locationsFeatureModule)
}
