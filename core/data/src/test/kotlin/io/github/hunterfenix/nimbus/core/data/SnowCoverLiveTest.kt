package io.github.hunterfenix.nimbus.core.data

import io.github.hunterfenix.nimbus.core.data.repository.SnowCoverRepository
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.model.SavedLocation
import io.github.hunterfenix.nimbus.core.model.WeatherModels
import io.github.hunterfenix.nimbus.core.source.http.HttpClientFactory
import io.github.hunterfenix.nimbus.core.source.openmeteo.OpenMeteoConfig
import io.github.hunterfenix.nimbus.core.source.openmeteo.OpenMeteoSnowfallSource
import io.github.hunterfenix.nimbus.core.source.satellite.GibsSnowCoverSource
import java.time.Clock
import kotlin.test.Test
import kotlinx.coroutines.runBlocking
import org.junit.Assume

/** Prova con la rete vera, solo a mano: NIMBUS_LIVE=1 ./gradlew :core:data:testDebugUnitTest --tests '*SnowCoverLiveTest*' */
class SnowCoverLiveTest {
    @Test fun `campo imperatore live`() = runBlocking {
        Assume.assumeTrue(System.getenv("NIMBUS_LIVE") == "1")
        val http = HttpClientFactory.create("test")
        val repo = SnowCoverRepository(GibsSnowCoverSource(http), OpenMeteoSnowfallSource(http, OpenMeteoConfig()), Clock.systemUTC())
        for ((i, pair) in listOf("Campo Imperatore" to GeoPoint(42.4425, 13.5586), "Guidonia" to GeoPoint(41.9936, 12.7224)).withIndex()) {
            val (name, p) = pair
            val loc = SavedLocation(i + 1L, name, "", "IT", p, null, null, WeatherModels.AUTO_ITALIA, 0)
            val t0 = System.currentTimeMillis()
            println("LIVE $name: ${repo.state(loc)} in ${System.currentTimeMillis() - t0} ms")
        }
    }
}
