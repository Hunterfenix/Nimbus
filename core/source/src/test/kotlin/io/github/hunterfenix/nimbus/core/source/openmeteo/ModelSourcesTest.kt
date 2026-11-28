package io.github.hunterfenix.nimbus.core.source.openmeteo

import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.model.WeatherModels
import io.github.hunterfenix.nimbus.core.source.http.HttpClientFactory
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpStatusCode
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

class ModelSourcesTest {
    private fun fixture(name: String) = javaClass.getResource("/$name")!!.readText()

    // ---------------- Ensemble (risposta REALE) ----------------

    @Test fun `real ensemble response is pooled into 91 members`() {
        val e = OpenMeteoEnsembleSource(HttpClientFactory.create("t"), OpenMeteoConfig()).parse(fixture("ensemble_real_2d.json"))
        assertEquals(48, e.times.size)
        assertEquals(mapOf("dwd_icon_seamless_eps" to 40, "ecmwf_ifs025_ensemble" to 51), e.membersPerModel)
        assertEquals(91, e.temperature[0].size)
        assertEquals(91, e.precipitation[0].size)
        assertTrue(e.temperature.all { row -> row.none { it.isNaN() } })
        assertEquals("Europe/Rome", e.zone.id)
    }

    @Test fun `ensemble url asks both models and only the needed variables`() = runTest {
        var seen: HttpRequestData? = null
        val client = HttpClientFactory.create("t", MockEngine { seen = it; respond(fixture("ensemble_real_2d.json"), HttpStatusCode.OK) }, 1)
        OpenMeteoEnsembleSource(client, OpenMeteoConfig()).fetchRaw(GeoPoint(41.99, 12.72))
        val url = seen!!.url
        assertEquals("ensemble-api.open-meteo.com", url.host)
        assertEquals("/v1/ensemble", url.encodedPath)
        assertEquals("ecmwf_ifs025_ensemble,dwd_icon_seamless_eps", url.parameters["models"])
        assertEquals("temperature_2m,precipitation", url.parameters["hourly"])
    }

    // ---------------- Auto Italia ----------------

    /**
     * Costruisce una risposta "multi-modello" dalla fixture sintetica: duplica ogni colonna
     * con il suffisso di ICON-2I e di ECMWF. ICON-2I viene "tagliato" (null) dall'ora [cut].
     */
    private fun twoModelResponse(cut: Int, iconTemp: Double, ecmwfTemp: Double): String {
        val root = Json.parseToJsonElement(fixture("forecast_guidonia_synthetic.json")).jsonObject
        fun block(name: String, transform: (String, JsonArray, String) -> JsonArray): JsonObject {
            val obj = root[name]!!.jsonObject
            val out = LinkedHashMap<String, kotlinx.serialization.json.JsonElement>()
            out["time"] = obj["time"]!!
            for ((k, v) in obj) if (k != "time") {
                out["${k}_italia_meteo_arpae_icon_2i"] = transform(k, v as JsonArray, "icon")
                out["${k}_ecmwf_ifs"] = transform(k, v, "ecmwf")
            }
            return JsonObject(out)
        }
        val hourly = block("hourly") { k, arr, m ->
            JsonArray(arr.mapIndexed { i, v ->
                when {
                    m == "icon" && i >= cut -> JsonNull
                    k == "temperature_2m" -> JsonPrimitive(if (m == "icon") iconTemp else ecmwfTemp)
                    else -> v
                }
            })
        }
        val out = root.toMutableMap()
        out["hourly"] = hourly
        out["daily"] = block("daily") { _, arr, _ -> arr }
        out["minutely_15"] = block("minutely_15") { _, arr, _ -> arr }
        out.remove("current") // con più modelli lo ignoriamo nel test
        return JsonObject(out).toString()
    }

    @Test fun `auto italia response is merged hour by hour`() {
        val source = OpenMeteoForecastSource(HttpClientFactory.create("t"), OpenMeteoConfig())
        val f = source.parse(twoModelResponse(cut = 36, iconTemp = 5.0, ecmwfTemp = 9.0), WeatherModels.AUTO_ITALIA)
        assertEquals(5.0, f.hourly[35].temperature)
        assertEquals(9.0, f.hourly[36].temperature)
        // Giornaliero ricalcolato dall'orario fuso: giorno 1 tutto ICON, giorno 2 misto.
        assertEquals(5.0, f.daily[0].temperatureMax)
        assertEquals(9.0, f.daily[1].temperatureMax)
        assertEquals(5.0, f.daily[1].temperatureMin)
        // Alba dal giornaliero ECMWF (astronomica).
        assertEquals(Instant.parse("2026-11-29T06:05:00Z"), f.daily[0].sunrise)
    }

    @Test fun `auto italia url asks both models`() = runTest {
        var seen: HttpRequestData? = null
        val client = HttpClientFactory.create("t", MockEngine { seen = it; respond("{}", HttpStatusCode.OK) }, 1)
        OpenMeteoForecastSource(client, OpenMeteoConfig()).fetchRaw(GeoPoint(42.0, 12.7), WeatherModels.AUTO_ITALIA)
        assertEquals("italia_meteo_arpae_icon_2i,ecmwf_ifs", seen!!.url.parameters["models"])
    }

    @Test fun `single model with suffixed columns is still read`() {
        val source = OpenMeteoForecastSource(HttpClientFactory.create("t"), OpenMeteoConfig())
        val raw = """{"latitude":42,"longitude":12.7,"timezone":"Europe/Rome","utc_offset_seconds":3600,
            "hourly":{"time":[1795906800],"temperature_2m_dwd_icon_eu":[7.5]}}"""
        assertEquals(7.5, source.parse(raw, "dwd_icon_eu").hourly[0].temperature)
    }

    // ---------------- Confronto ----------------

    @Test fun `comparison splits columns per model and drops models without data`() {
        val raw = """{"latitude":42,"longitude":12.7,"timezone":"Europe/Rome","utc_offset_seconds":3600,
            "hourly":{"time":[1795906800,1795910400],
              "temperature_2m_ecmwf_ifs":[7.0,8.0],"precipitation_ecmwf_ifs":[0.0,0.2],
              "temperature_2m_meteofrance_arome_france_hd":[6.5,7.5],"precipitation_meteofrance_arome_france_hd":[0.1,0.0],
              "temperature_2m_dwd_icon_d2":[null,null],"precipitation_dwd_icon_d2":[null,null]}}"""
        val src = OpenMeteoComparisonSource(HttpClientFactory.create("t"), OpenMeteoConfig())
        val byModel = src.parse(raw, listOf("ecmwf_ifs", "meteofrance_arome_france_hd", "dwd_icon_d2"))
        assertEquals(setOf("ecmwf_ifs", "meteofrance_arome_france_hd"), byModel.keys)
        assertEquals(6.5, byModel.getValue("meteofrance_arome_france_hd").hourly[0].temperature)
    }

    // ---------------- Ora della corsa (meta.json REALE) ----------------

    @Test fun `model run from real meta json`() {
        val run = OpenMeteoModelRunSource.parse(fixture("meta_icon2i_real.json"), WeatherModels.ICON_2I)!!
        assertEquals(0L, run.initialisedAt.epochSecond % 3600) // le corse partono all'ora esatta
        assertTrue(run.availableAt!! > run.initialisedAt)       // disponibile qualche ora dopo
        assertNull(OpenMeteoModelRunSource.parse("{\"error\":true}", WeatherModels.ICON_2I))
    }

    @Test fun `meta url uses the meta name and the configured base`() = runTest {
        var seen: HttpRequestData? = null
        val client = HttpClientFactory.create("t", MockEngine { seen = it; respond(fixture("meta_icon2i_real.json"), HttpStatusCode.OK) }, 1)
        OpenMeteoModelRunSource(client, OpenMeteoConfig({ "http://homelab:8080" })).latestRun(WeatherModels.GFS)
        assertEquals("/data/ncep_gfs013/static/meta.json", seen!!.url.encodedPath)
        assertEquals("homelab", seen!!.url.host)
    }
}
