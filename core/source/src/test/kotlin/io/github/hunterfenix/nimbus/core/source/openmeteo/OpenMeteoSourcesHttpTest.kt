package io.github.hunterfenix.nimbus.core.source.openmeteo

import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.source.SourceError
import io.github.hunterfenix.nimbus.core.source.WeatherSourceException
import io.github.hunterfenix.nimbus.core.source.http.HttpClientFactory
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/** Verifica URL, User-Agent, retry e classificazione degli errori con un server finto. */
class OpenMeteoSourcesHttpTest {

    private fun fixture(name: String) = javaClass.getResource("/$name")!!.readText()
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    private fun sources(
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ): Pair<OpenMeteoForecastSource, OpenMeteoGeocodingSource> {
        val client = HttpClientFactory.create("test", MockEngine(handler), retryBaseDelayMs = 1)
        val config = OpenMeteoConfig({ "https://meteo.example.lan:8080" }, { "https://geo.example" })
        return OpenMeteoForecastSource(client, config) to OpenMeteoGeocodingSource(client, config)
    }

    @Test fun `forecast url has all parameters and respects the configured base url`() = runTest {
        var seen: HttpRequestData? = null
        val (forecast, _) = sources { req -> seen = req; respond(fixture("forecast_guidonia_synthetic.json"), HttpStatusCode.OK, json) }

        forecast.fetchRaw(GeoPoint(41.99362, 12.72238), "italia_meteo_arpae_icon_2i")

        val url = seen!!.url
        assertEquals("meteo.example.lan", url.host)
        assertEquals(8080, url.port)
        assertEquals("/v1/forecast", url.encodedPath)
        assertEquals("41.9936", url.parameters["latitude"]) // punto decimale anche con Locale italiano
        assertEquals("unixtime", url.parameters["timeformat"])
        assertEquals("auto", url.parameters["timezone"])
        assertEquals("16", url.parameters["forecast_days"])
        assertEquals("italia_meteo_arpae_icon_2i", url.parameters["models"])
        assertTrue(url.parameters["hourly"]!!.split(",").containsAll(listOf("temperature_2m", "cloud_cover_low", "dew_point_2m")))
        assertEquals("Nimbus/test", seen.headers[HttpHeaders.UserAgent])
    }

    @Test fun `best match does not send the models parameter`() = runTest {
        var seen: HttpRequestData? = null
        val (forecast, _) = sources { req -> seen = req; respond("{}", HttpStatusCode.OK, json) }
        forecast.fetchRaw(GeoPoint(42.0, 12.7), OpenMeteoForecastSource.BEST_MATCH)
        assertEquals(null, seen!!.url.parameters["models"])
    }

    @Test fun `429 is classified as rate limited and is not retried`() = runTest {
        var calls = 0
        val (forecast, _) = sources { calls++; respond(fixture("error_rate_limited.json"), HttpStatusCode.TooManyRequests, json) }
        val e = assertFailsWith<WeatherSourceException> { forecast.fetchRaw(GeoPoint(42.0, 12.7), "best_match") }
        val error = assertIs<SourceError.RateLimited>(e.error)
        assertEquals("Daily API request limit exceeded. Please try again tomorrow.", error.reason)
        assertEquals(1, calls)
    }

    @Test fun `400 with reason is an api error`() = runTest {
        val body = """{"error":true,"reason":"Cannot initialize WeatherVariable from invalid String value foo"}"""
        val (forecast, _) = sources { respond(body, HttpStatusCode.BadRequest, json) }
        val e = assertFailsWith<WeatherSourceException> { forecast.fetchRaw(GeoPoint(42.0, 12.7), "best_match") }
        assertEquals(400, assertIs<SourceError.Api>(e.error).status)
    }

    @Test fun `5xx is retried twice then reported`() = runTest {
        var calls = 0
        val (forecast, _) = sources { calls++; respond("oops", HttpStatusCode.BadGateway) }
        val e = assertFailsWith<WeatherSourceException> { forecast.fetchRaw(GeoPoint(42.0, 12.7), "best_match") }
        assertEquals(SourceError.Http(502), e.error)
        assertEquals(3, calls)
    }

    @Test fun `transient 5xx followed by success is transparent`() = runTest {
        var calls = 0
        val (forecast, _) = sources {
            calls++
            if (calls == 1) respond("", HttpStatusCode.ServiceUnavailable) else respond("{\"ok\":1}", HttpStatusCode.OK, json)
        }
        assertEquals("{\"ok\":1}", forecast.fetchRaw(GeoPoint(42.0, 12.7), "best_match"))
    }

    @Test fun `io failure is a network error`() = runTest {
        val (forecast, _) = sources { throw IOException("no route to host") }
        val e = assertFailsWith<WeatherSourceException> { forecast.fetchRaw(GeoPoint(42.0, 12.7), "best_match") }
        assertEquals(SourceError.Network, e.error)
    }

    @Test fun `geocoding parses real response and builds a readable subtitle`() = runTest {
        var seen: HttpRequestData? = null
        val (_, geo) = sources { req -> seen = req; respond(fixture("geocoding_guidonia.json"), HttpStatusCode.OK, json) }
        val results = geo.search("  Guidonia ", "it")
        assertEquals("Guidonia", seen!!.url.parameters["name"])
        assertEquals("it", seen.url.parameters["language"])
        assertEquals(2, results.size)
        val first = results.first()
        assertEquals(6534228L, first.geonameId)
        assertEquals("Guidonia Montecelio", first.name)
        assertEquals("Europe/Rome", first.timezone)
        assertEquals("Provincia di Roma, Lazio, Italia", first.subtitle)
    }

    @Test fun `geocoding without results returns empty list, short query does no request`() = runTest {
        var calls = 0
        val (_, geo) = sources { calls++; respond(fixture("geocoding_empty.json"), HttpStatusCode.OK, json) }
        assertTrue(geo.search("zzzqqq", "it").isEmpty())
        assertTrue(geo.search("a", "it").isEmpty())
        assertEquals(1, calls)
    }
}
