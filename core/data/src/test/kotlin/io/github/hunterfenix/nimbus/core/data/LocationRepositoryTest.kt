package io.github.hunterfenix.nimbus.core.data

import io.github.hunterfenix.nimbus.core.data.repository.LocationRepository
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.model.PlaceSearchResult
import io.github.hunterfenix.nimbus.core.source.Capability
import io.github.hunterfenix.nimbus.core.source.GeocodingSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest

class LocationRepositoryTest {
    private val dao = FakeLocationDao()
    private val geo = object : GeocodingSource {
        override val id = "g"
        override val displayName = "g"
        override val capabilities = setOf(Capability.Geocoding)
        override suspend fun search(query: String, language: String, count: Int) = emptyList<PlaceSearchResult>()
    }
    private val repo = LocationRepository(dao, geo)

    private fun place(id: Long, name: String) = PlaceSearchResult(
        geonameId = id, name = name, admin1 = "Lazio", admin2 = null, country = "Italia", countryCode = "IT",
        point = GeoPoint(41.99362, 12.72238), elevation = 92.0, timezone = "Europe/Rome", population = null,
    )

    @Test fun `adding the same place twice returns the existing id`() = runTest {
        val a = repo.add(place(6534228, "Guidonia Montecelio"))
        val b = repo.add(place(6534228, "Guidonia Montecelio"))
        assertEquals(a, b)
        assertEquals(1, repo.observeLocations().first().size)
    }

    @Test fun `coordinates are normalized to four decimals`() = runTest {
        repo.add(place(1, "A"))
        assertEquals(GeoPoint(41.9936, 12.7224), repo.observeLocations().first().single().point)
    }

    @Test fun `typed coordinates become an exact point without geocoding`() = runTest {
        var geocoded = false
        val g = object : GeocodingSource {
            override val id = "g"
            override val displayName = "g"
            override val capabilities = setOf(Capability.Geocoding)
            override suspend fun search(query: String, language: String, count: Int): List<PlaceSearchResult> {
                geocoded = true
                return emptyList()
            }
        }
        val r = LocationRepository(dao, g) { 2134.0 }
        val result = r.search("42.4425, 13.5586", "it").single()
        assertEquals(false, geocoded) // il testo non va al geocoding
        assertEquals("42.4425, 13.5586", result.name)
        assertEquals(GeoPoint(42.4425, 13.5586), result.point)
        assertEquals(2134.0, result.elevation)
        assertEquals("2134 m", result.subtitle)
        assertEquals(true, result.isCoordinate)
        // Stesso punto scritto in un altro formato → stesso id → nessun doppione
        val again = r.search("42°26'33\"N 13°33'31\"E", "it").single()
        assertEquals(result.geonameId, again.geonameId)
        assertEquals(r.add(result), r.add(again))
        r.search("Roma", "it")
        assertEquals(true, geocoded)
    }

    @Test fun `move reorders and keeps a compact order`() = runTest {
        val a = repo.add(place(1, "A"))
        repo.add(place(2, "B"))
        val c = repo.add(place(3, "C"))
        repo.move(c, -2)
        assertEquals(listOf("C", "A", "B"), repo.observeLocations().first().map { it.name })
        repo.move(a, +5) // oltre il fondo: si ferma all'ultima posizione
        assertEquals(listOf("C", "B", "A"), repo.observeLocations().first().map { it.name })
        assertEquals(listOf(0, 1, 2), repo.observeLocations().first().map { it.sortOrder })
    }
}
