package io.github.hunterfenix.nimbus.core.source.openmeteo

import io.github.hunterfenix.nimbus.core.model.EnsembleForecast
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.source.Capability
import io.github.hunterfenix.nimbus.core.source.EnsembleSource
import io.github.hunterfenix.nimbus.core.source.SourceError
import io.github.hunterfenix.nimbus.core.source.WeatherSourceException
import io.github.hunterfenix.nimbus.core.source.http.getTextOrThrow
import io.ktor.client.HttpClient
import io.ktor.http.URLBuilder
import io.ktor.http.appendPathSegments
import java.time.DateTimeException
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Open-Meteo Ensemble API (https://open-meteo.com/en/docs/ensemble-api).
 *
 * Formato verificato sull'API reale (2026-11-28):
 *  - un modello: `temperature_2m` (controllo) + `temperature_2m_member01` … `_member50`;
 *  - più modelli: suffisso del modello DOPO il membro,
 *    es. `temperature_2m_member07_dwd_icon_seamless_eps`.
 *
 * Usiamo ECMWF ENS (51 membri, 15 giorni) + ICON EPS seamless (40 membri, ~7 giorni):
 * fusi in un'unica popolazione ("multi-model ensemble"), che di solito è più affidabile di
 * ciascun ensemble da solo perché somma anche le differenze tra i modelli.
 * Chiediamo solo temperatura e pioggia: ogni variabile costa ~90 colonne.
 */
class OpenMeteoEnsembleSource(
    private val client: HttpClient,
    private val config: OpenMeteoConfig,
    private val models: List<String> = DEFAULT_MODELS,
) : EnsembleSource {
    override val id = "open-meteo-ensemble"
    override val displayName = "Open-Meteo Ensemble"
    override val capabilities = setOf(io.github.hunterfenix.nimbus.core.source.Capability.Ensemble)

    override suspend fun fetchRaw(point: GeoPoint): String {
        val url = URLBuilder(config.ensembleBaseUrl()).apply {
            appendPathSegments("v1", "ensemble")
            parameters.append("latitude", String.format(Locale.ROOT, "%.4f", point.latitude))
            parameters.append("longitude", String.format(Locale.ROOT, "%.4f", point.longitude))
            parameters.append("hourly", VARIABLES.joinToString(","))
            parameters.append("models", models.joinToString(","))
            parameters.append("forecast_days", FORECAST_DAYS.toString())
            parameters.append("timezone", "auto")
            parameters.append("timeformat", "unixtime")
        }.build()
        return client.getTextOrThrow(url)
    }

    override fun parse(raw: String): EnsembleForecast = try {
        parseOrThrow(raw)
    } catch (e: CancellationException) {
        throw e
    } catch (e: WeatherSourceException) {
        throw e
    } catch (e: Exception) {
        throw WeatherSourceException(SourceError.Parse(e.message), e)
    }

    private fun parseOrThrow(raw: String): EnsembleForecast {
        val root = Json.parseToJsonElement(raw).jsonObject
        val zone = try {
            root["timezone"]?.jsonPrimitive?.contentOrNull?.let(ZoneId::of)
        } catch (_: DateTimeException) {
            null
        } ?: ZoneOffset.ofTotalSeconds(root["utc_offset_seconds"]?.jsonPrimitive?.intOrNull ?: 0)

        val hourly = root["hourly"]?.jsonObject ?: error("missing hourly")
        val times = (hourly["time"] as JsonArray).map { Instant.ofEpochSecond(it.jsonPrimitive.longOrNull!!) }

        // Raccoglie le colonne per variabile → (modello, membro) → valori.
        val columns = HashMap<String, MutableMap<Pair<String, Int>, DoubleArray>>()
        for ((key, value) in hourly) {
            if (key == "time") continue
            val m = COLUMN.matchEntire(key) ?: continue
            val variable = m.groupValues[1]
            val member = m.groupValues[3].takeIf { it.isNotEmpty() }?.toInt() ?: 0 // 0 = controllo
            val model = m.groupValues[5].ifEmpty { models.singleOrNull() ?: "?" }
            val arr = value as JsonArray
            require(arr.size == times.size) { "column $key has ${arr.size} values" }
            columns.getOrPut(variable) { HashMap() }[model to member] =
                DoubleArray(arr.size) { i -> (arr[i] as? JsonNull)?.let { Double.NaN } ?: arr[i].jsonPrimitive.doubleOrNull ?: Double.NaN }
        }
        // Stesso ordine dei membri per tutte le variabili: l'indice m è lo "scenario" m.
        val keys = columns["temperature_2m"]?.keys?.sortedWith(compareBy({ it.first }, { it.second })).orEmpty()
        fun matrix(variable: String): List<DoubleArray> {
            val cols = columns[variable].orEmpty()
            return times.indices.map { t -> DoubleArray(keys.size) { k -> cols[keys[k]]?.get(t) ?: Double.NaN } }
        }
        return EnsembleForecast(
            zone = zone,
            times = times,
            temperature = matrix("temperature_2m"),
            precipitation = matrix("precipitation"),
            membersPerModel = keys.groupingBy { it.first }.eachCount(),
        )
    }

    companion object {
        val DEFAULT_MODELS = listOf("ecmwf_ifs025_ensemble", "dwd_icon_seamless_eps")
        val VARIABLES = listOf("temperature_2m", "precipitation")
        const val FORECAST_DAYS = 15

        /** variabile [_memberNN] [_modello] — il modello è "tutto quello che resta". */
        private val COLUMN = Regex("^(temperature_2m|precipitation)(_member(\\d+))?(_(.+))?$")
    }
}
