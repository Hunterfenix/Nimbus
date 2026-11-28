package io.github.hunterfenix.nimbus.core.data

import io.github.hunterfenix.nimbus.core.data.repository.CompareRepository
import io.github.hunterfenix.nimbus.core.data.repository.DatasetCache
import io.github.hunterfenix.nimbus.core.data.repository.ForecastRepository
import io.github.hunterfenix.nimbus.core.data.repository.LocationRepository
import io.github.hunterfenix.nimbus.core.data.repository.RefreshOutcome
import io.github.hunterfenix.nimbus.core.domain.refresh.RefreshPolicy
import io.github.hunterfenix.nimbus.core.model.EnsembleForecast
import io.github.hunterfenix.nimbus.core.model.Forecast
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.model.PlaceSearchResult
import io.github.hunterfenix.nimbus.core.model.WeatherModels
import io.github.hunterfenix.nimbus.core.source.Capability
import io.github.hunterfenix.nimbus.core.source.ComparisonSource
import io.github.hunterfenix.nimbus.core.source.EnsembleSource
import io.github.hunterfenix.nimbus.core.source.ForecastSource
import io.github.hunterfenix.nimbus.core.source.GeocodingSource
import io.github.hunterfenix.nimbus.core.source.SourceError
import io.github.hunterfenix.nimbus.core.source.WeatherSourceException
import io.github.hunterfenix.nimbus.core.source.http.HttpClientFactory
import io.github.hunterfenix.nimbus.core.source.openmeteo.OpenMeteoConfig
import io.github.hunterfenix.nimbus.core.source.openmeteo.OpenMeteoEnsembleSource
import io.github.hunterfenix.nimbus.core.source.openmeteo.OpenMeteoForecastParser
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest

class ModelsRepositoryTest {
    private val forecastJson = javaClass.getResource("/forecast.json")!!.readText()
    private val ensembleJson = javaClass.getResource("/ensemble.json")!!.readText()

    private val locDao = FakeLocationDao()
    private val cacheDao = FakeForecastCacheDao()
    private val clock = MutableClock(Instant.parse("2026-11-29T09:20:00Z"))
    private val requestedModels = mutableListOf<String>()

    private val forecastSource = object : ForecastSource {
        override val id = "f"
        override val displayName = "f"
        override val capabilities = setOf(Capability.Forecast)
        override suspend fun fetchRaw(point: GeoPoint, modelId: String): String { requestedModels += modelId; return forecastJson }
        override fun parse(raw: String, modelId: String): Forecast = OpenMeteoForecastParser.parse(raw)
    }
    private val realEnsembleParser = OpenMeteoEnsembleSource(HttpClientFactory.create("t"), OpenMeteoConfig())
    private var ensembleFails = false
    private val ensembleSource = object : EnsembleSource {
        override val id = "e"
        override val displayName = "e"
        override val capabilities = setOf(Capability.Ensemble)
        override suspend fun fetchRaw(point: GeoPoint): String {
            if (ensembleFails) throw WeatherSourceException(SourceError.Network)
            return ensembleJson
        }
        override fun parse(raw: String): EnsembleForecast = realEnsembleParser.parse(raw)
    }
    private val geo = object : GeocodingSource {
        override val id = "g"
        override val displayName = "g"
        override val capabilities = setOf(Capability.Geocoding)
        override suspend fun search(query: String, language: String, count: Int) = emptyList<PlaceSearchResult>()
    }

    private fun place(lat: Double, lon: Double, id: Long) = PlaceSearchResult(id, "P$id", null, null, null, null, GeoPoint(lat, lon), null, null, null)

    @Test fun `new places in Italy default to auto italia, elsewhere best match`() = runTest {
        val locations = LocationRepository(locDao, geo)
        val it = locations.add(place(41.99, 12.72, 1))
        val de = locations.add(place(52.52, 13.40, 2))
        assertEquals(WeatherModels.AUTO_ITALIA, locDao.get(it)!!.modelId)
        assertEquals(WeatherModels.BEST_MATCH, locDao.get(de)!!.modelId)
    }

    @Test fun `ensemble is downloaded with the forecast and summarized`() = runTest {
        val locations = LocationRepository(locDao, geo)
        val id = locations.add(place(41.99, 12.72, 1))
        val repo = ForecastRepository(locDao, cacheDao, forecastSource, RefreshPolicy(), clock,
            StandardTestDispatcher(testScheduler), ensembleSource = ensembleSource)
        repo.refresh(id)
        assertEquals(listOf(WeatherModels.AUTO_ITALIA), requestedModels)
        val ens = assertNotNull(repo.observe(id).first().ensemble)
        assertEquals(91, ens.hours.first().members)
        assertEquals(mapOf("dwd_icon_seamless_eps" to 40, "ecmwf_ifs025_ensemble" to 51), ens.membersPerModel)
        assertTrue(ens.hours.first().temperatureP10!! <= ens.hours.first().temperatureP90!!)
    }

    @Test fun `ensemble failure does not fail the forecast`() = runTest {
        val id = LocationRepository(locDao, geo).add(place(41.99, 12.72, 1))
        ensembleFails = true
        val repo = ForecastRepository(locDao, cacheDao, forecastSource, RefreshPolicy(), clock,
            StandardTestDispatcher(testScheduler), ensembleSource = ensembleSource)
        assertEquals(RefreshOutcome.Updated, repo.refresh(id))
        val state = repo.observe(id).first()
        assertNotNull(state.forecast)
        assertNull(state.ensemble)
        assertNull(state.error) // l'errore dell'ensemble non sporca lo stato della previsione
    }

    @Test fun `changing model downloads the new model`() = runTest {
        val locations = LocationRepository(locDao, geo)
        val id = locations.add(place(41.99, 12.72, 1))
        val repo = ForecastRepository(locDao, cacheDao, forecastSource, RefreshPolicy(), clock, StandardTestDispatcher(testScheduler))
        repo.refresh(id)
        locations.setModel(id, WeatherModels.ECMWF_IFS.id)
        assertEquals(RefreshOutcome.Updated, repo.refresh(id)) // cache "fresca" ma di un altro modello
        assertEquals(listOf(WeatherModels.AUTO_ITALIA, "ecmwf_ifs"), requestedModels)
    }

    @Test fun `comparison asks only models covering the point`() = runTest {
        val id = LocationRepository(locDao, geo).add(place(41.99, 12.72, 1))
        var asked: List<String> = emptyList()
        val src = object : ComparisonSource {
            override val id = "c"
            override val displayName = "c"
            override val capabilities = setOf(Capability.Forecast)
            override suspend fun fetchRaw(point: GeoPoint, modelIds: List<String>): String { asked = modelIds; return forecastJson }
            override fun parse(raw: String, modelIds: List<String>) = modelIds.associateWith { OpenMeteoForecastParser.parse(raw) }
        }
        val compare = CompareRepository(locDao, DatasetCache(locDao, cacheDao, clock, StandardTestDispatcher(testScheduler)), src)
        compare.refresh(id)
        assertEquals(listOf("meteofrance_arome_france_hd", "italia_meteo_arpae_icon_2i", "dwd_icon_eu", "ecmwf_ifs", "meteofrance_arpege_europe", "ncep_gfs_seamless"), asked)
        val state = compare.observe(id).first()
        assertEquals(6, state.models.size)
        assertTrue(state.agreement.isNotEmpty())
    }
}
