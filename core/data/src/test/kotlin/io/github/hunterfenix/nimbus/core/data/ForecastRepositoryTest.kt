package io.github.hunterfenix.nimbus.core.data

import io.github.hunterfenix.nimbus.core.data.db.LocationEntity
import io.github.hunterfenix.nimbus.core.data.repository.ForecastRepository
import io.github.hunterfenix.nimbus.core.data.repository.RefreshOutcome
import io.github.hunterfenix.nimbus.core.domain.refresh.RefreshPolicy
import io.github.hunterfenix.nimbus.core.model.Forecast
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.source.Capability
import io.github.hunterfenix.nimbus.core.source.ForecastSource
import io.github.hunterfenix.nimbus.core.source.SourceError
import io.github.hunterfenix.nimbus.core.source.WeatherSourceException
import io.github.hunterfenix.nimbus.core.source.openmeteo.OpenMeteoForecastParser
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest

class ForecastRepositoryTest {

    private val json = javaClass.getResource("/forecast.json")!!.readText()

    /** Fonte finta: conta le chiamate, può fallire o restare "appesa" finché il test non la sblocca. */
    private class FakeSource(private val body: String) : ForecastSource {
        override val id = "fake"
        override val displayName = "Fake"
        override val capabilities = setOf(Capability.Forecast)
        var calls = 0
        var failWith: SourceError? = null
        var gate: CompletableDeferred<Unit>? = null
        override suspend fun fetchRaw(point: GeoPoint, modelId: String): String {
            calls++
            gate?.await()
            failWith?.let { throw WeatherSourceException(it) }
            return body
        }
        override fun parse(raw: String, modelId: String): Forecast = OpenMeteoForecastParser.parse(raw)
    }

    private val locations = FakeLocationDao()
    private val cache = FakeForecastCacheDao()
    private val clock = MutableClock(Instant.parse("2026-11-29T09:20:00Z"))
    private val source = FakeSource(json)

    private suspend fun setup(dispatcher: kotlinx.coroutines.CoroutineDispatcher): Pair<ForecastRepository, Long> {
        val id = locations.insert(
            LocationEntity(geonameId = 1, name = "Guidonia", subtitle = "Lazio", countryCode = "IT",
                latitude = 41.9936, longitude = 12.7224, elevation = 92.0, timezone = "Europe/Rome",
                modelId = "best_match", sortOrder = 0),
        )
        return ForecastRepository(locations, cache, source, RefreshPolicy(), clock, dispatcher) to id
    }

    @Test fun `refresh stores compressed payload and observers see parsed forecast`() = runTest {
        val (repo, id) = setup(StandardTestDispatcher(testScheduler))
        assertNull(repo.observe(id).first().forecast)

        assertEquals(RefreshOutcome.Updated, repo.refresh(id))

        val entity = cache.rows.value.values.single()
        assertTrue(entity.payload.size < json.length, "gzip should shrink the payload")
        val state = repo.observe(id).first()
        assertEquals("Guidonia", state.location?.name)
        assertEquals(48, state.forecast?.hourly?.size)
        assertEquals(clock.now, state.fetchedAt)
    }

    @Test fun `fresh cache is not downloaded again`() = runTest {
        val (repo, id) = setup(StandardTestDispatcher(testScheduler))
        repo.refresh(id)
        clock.advance(Duration.ofMinutes(10))
        assertEquals(RefreshOutcome.Skipped, repo.refresh(id))
        clock.advance(Duration.ofMinutes(25))
        assertEquals(RefreshOutcome.Updated, repo.refresh(id))
        assertEquals(2, source.calls)
    }

    @Test fun `concurrent refreshes (app + widget) cause a single download`() = runTest {
        val (repo, id) = setup(StandardTestDispatcher(testScheduler))
        source.gate = CompletableDeferred()
        val a = async { repo.refresh(id) }
        val b = async { repo.refresh(id) }
        testScheduler.advanceUntilIdle()
        source.gate!!.complete(Unit)
        assertEquals(setOf(RefreshOutcome.Updated, RefreshOutcome.Skipped), setOf(a.await(), b.await()))
        assertEquals(1, source.calls)
    }

    @Test fun `failure keeps old cache visible and reports the error`() = runTest {
        val (repo, id) = setup(StandardTestDispatcher(testScheduler))
        repo.refresh(id)
        clock.advance(Duration.ofHours(1))
        source.failWith = SourceError.Network

        assertEquals(RefreshOutcome.Failed, repo.refresh(id))
        val state = repo.observe(id).first()
        assertNotNull(state.forecast)
        assertEquals(SourceError.Network, state.error)
        assertEquals(false, state.isRefreshing)
    }

    @Test fun `rate limit blocks even forced refreshes for a while`() = runTest {
        val (repo, id) = setup(StandardTestDispatcher(testScheduler))
        source.failWith = SourceError.RateLimited("Daily API request limit exceeded")
        assertEquals(RefreshOutcome.Failed, repo.refresh(id))
        source.failWith = null
        clock.advance(Duration.ofMinutes(5))
        assertEquals(RefreshOutcome.Skipped, repo.refresh(id, force = true))
        assertEquals(1, source.calls)
        clock.advance(Duration.ofMinutes(30))
        assertEquals(RefreshOutcome.Updated, repo.refresh(id))
        assertNull(repo.observe(id).first().error)
    }

    @Test fun `invalid response does not overwrite a good cache`() = runTest {
        val (repo, id) = setup(StandardTestDispatcher(testScheduler))
        repo.refresh(id)
        val good = cache.rows.value.values.single().fetchedAt
        clock.advance(Duration.ofHours(1))

        val broken = FakeSource("<html>maintenance</html>")
        val repo2 = ForecastRepository(locations, cache, broken, RefreshPolicy(), clock, StandardTestDispatcher(testScheduler))
        assertEquals(RefreshOutcome.Failed, repo2.refresh(id))
        assertEquals(good, cache.rows.value.values.single().fetchedAt)
        assertIs<SourceError.Parse>(repo2.observe(id).first().error)
    }
}
