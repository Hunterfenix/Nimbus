package io.github.hunterfenix.nimbus.core.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.github.hunterfenix.nimbus.core.data.location.DeviceLocationController
import io.github.hunterfenix.nimbus.core.data.location.DeviceLocationProvider
import io.github.hunterfenix.nimbus.core.data.location.DeviceLocationStatus
import io.github.hunterfenix.nimbus.core.data.repository.ForecastRepository
import io.github.hunterfenix.nimbus.core.data.repository.LocationRepository
import io.github.hunterfenix.nimbus.core.data.settings.SettingsRepository
import io.github.hunterfenix.nimbus.core.domain.refresh.RefreshPolicy
import io.github.hunterfenix.nimbus.core.model.Forecast
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.model.LocationMode
import io.github.hunterfenix.nimbus.core.model.PlaceSearchResult
import io.github.hunterfenix.nimbus.core.source.Capability
import io.github.hunterfenix.nimbus.core.source.ForecastSource
import io.github.hunterfenix.nimbus.core.source.GeocodingSource
import io.github.hunterfenix.nimbus.core.source.openmeteo.OpenMeteoForecastParser
import java.io.File
import java.nio.file.Files
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest

class DeviceLocationControllerTest {
    private val json = javaClass.getResource("/forecast.json")!!.readText()

    private class FakeProvider : DeviceLocationProvider {
        var permission = true
        var precisePermission = false
        var enabled = true
        var point: GeoPoint? = GeoPoint(41.99901, 12.72301) // casa "vera"
        var calls = 0
        override fun hasPermission() = permission
        override fun hasPrecisePermission() = precisePermission
        override fun isLocationEnabled() = enabled
        override suspend fun currentLocation(): GeoPoint? { calls++; return point }
    }

    private inner class Fixture(scope: TestScope) {
        val clock = MutableClock(Instant.parse("2026-11-29T09:20:00Z"))
        val locDao = FakeLocationDao()
        val cacheDao = FakeForecastCacheDao()
        var downloads = 0
        val requested = mutableListOf<GeoPoint>()
        val source = object : ForecastSource {
            override val id = "fake"
            override val displayName = "fake"
            override val capabilities = setOf(Capability.Forecast)
            override suspend fun fetchRaw(point: GeoPoint, modelId: String): String { downloads++; requested += point; return json }
            override fun parse(raw: String, modelId: String): Forecast = OpenMeteoForecastParser.parse(raw)
        }
        val geo = object : GeocodingSource {
            override val id = "g"
            override val displayName = "g"
            override val capabilities = setOf(Capability.Geocoding)
            override suspend fun search(query: String, language: String, count: Int) = emptyList<PlaceSearchResult>()
        }
        val dir: File = Files.createTempDirectory("ds").toFile()
        val settings = SettingsRepository(
            PreferenceDataStoreFactory.create(scope = CoroutineScope(SupervisorJob())) { File(dir, "s.preferences_pb") },
        )
        val provider = FakeProvider()
        val locations = LocationRepository(locDao, geo)
        val forecasts = ForecastRepository(locDao, cacheDao, source, RefreshPolicy(), clock, StandardTestDispatcher(scope.testScheduler))
        val controller = DeviceLocationController(settings, provider, locations, forecasts, clock, scope.backgroundScope)
    }

    @Test fun `approximate mode never stores or sends the real coordinates`() = runTest {
        val f = Fixture(this)
        f.controller.setMode(LocationMode.Approximate)
        val device = f.locDao.getDevice()!!
        assertNotEquals(41.99901, device.latitude)
        assertEquals(GeoPoint(device.latitude, device.longitude), f.requested.single())
        assertEquals(-1, device.sortOrder) // sempre in cima
    }

    @Test fun `precise mode requires the precise permission`() = runTest {
        val f = Fixture(this)
        f.controller.setMode(LocationMode.Precise) // l'utente nel dialogo ha scelto "approssimativa"
        assertNotEquals(41.999, f.locDao.getDevice()!!.latitude)
        f.provider.precisePermission = true
        f.clock.advance(Duration.ofMinutes(11))
        f.controller.update()
        assertEquals(41.999, f.locDao.getDevice()!!.latitude)
    }

    @Test fun `moving to another cell invalidates the cache, staying does not`() = runTest {
        val f = Fixture(this)
        f.controller.setMode(LocationMode.Approximate)
        assertEquals(1, f.downloads)
        f.clock.advance(Duration.ofMinutes(11))
        f.provider.point = GeoPoint(41.99905, 12.72310) // pochi metri: stessa cella
        f.controller.update()
        assertEquals(1, f.downloads)
        f.clock.advance(Duration.ofMinutes(11))
        f.provider.point = GeoPoint(41.9631, 12.7986) // Tivoli: altra cella
        f.controller.update()
        assertEquals(2, f.downloads)
    }

    @Test fun `updates are throttled to one every ten minutes`() = runTest {
        val f = Fixture(this)
        f.controller.setMode(LocationMode.Approximate)
        f.controller.update()
        f.controller.update()
        assertEquals(1, f.provider.calls)
    }

    @Test fun `turning location off deletes the stored position`() = runTest {
        val f = Fixture(this)
        f.controller.setMode(LocationMode.Approximate)
        f.controller.setMode(LocationMode.Off)
        assertNull(f.locDao.getDevice())
        assertEquals(LocationMode.Off, f.settings.locationMode.first())
    }

    @Test fun `an interrupted search does not stay stuck on locating`() = runTest {
        val f = Fixture(this)
        val gate = kotlinx.coroutines.CompletableDeferred<GeoPoint?>()
        val slow = object : DeviceLocationProvider by f.provider {
            override suspend fun currentLocation(): GeoPoint? = gate.await()
        }
        val c = DeviceLocationController(f.settings, slow, f.locations, f.forecasts, f.clock, backgroundScope)
        f.settings.setLocationMode(LocationMode.Approximate)
        val job = launch { c.update() }
        testScheduler.advanceUntilIdle()
        assertEquals(DeviceLocationStatus.Locating, c.status.value)
        job.cancel() // l'utente esce dalla schermata
        testScheduler.advanceUntilIdle()
        assertEquals(DeviceLocationStatus.Idle, c.status.value)
        // E un nuovo tentativo parte subito, senza aspettare 10 minuti.
        val again = launch { c.update() }
        testScheduler.advanceUntilIdle()
        assertEquals(DeviceLocationStatus.Locating, c.status.value)
        gate.complete(GeoPoint(41.99, 12.72))
        again.join()
        assertEquals(DeviceLocationStatus.Idle, c.status.value)
    }

    @Test fun `missing permission or disabled location are reported`() = runTest {
        val f = Fixture(this)
        f.provider.permission = false
        f.controller.setMode(LocationMode.Approximate)
        assertEquals(DeviceLocationStatus.NoPermission, f.controller.status.value)
        f.provider.permission = true
        f.provider.enabled = false
        f.controller.update(force = true)
        assertEquals(DeviceLocationStatus.LocationDisabled, f.controller.status.value)
        assertTrue(f.locDao.getDevice() == null)
    }
}
