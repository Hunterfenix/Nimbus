package io.github.hunterfenix.nimbus.core.source.http

import io.github.hunterfenix.nimbus.core.source.SourceError
import io.github.hunterfenix.nimbus.core.source.WeatherSourceException
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.Url
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * GET che restituisce il corpo come testo se 2xx, altrimenti lancia una
 * [WeatherSourceException] già classificata. Le CancellationException passano sempre:
 * inghiottirle romperebbe la cancellazione strutturata delle coroutine.
 */
internal suspend fun HttpClient.getTextOrThrow(url: Url): String {
    val response = try {
        get(url)
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        throw WeatherSourceException(SourceError.Network, e)
    }
    val body = try {
        response.bodyAsText()
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        throw WeatherSourceException(SourceError.Network, e)
    }
    val status = response.status.value
    if (status in 200..299) return body

    val reason = openMeteoReason(body)
    throw WeatherSourceException(
        when {
            status == 429 -> SourceError.RateLimited(reason)
            status in 400..499 && reason != null -> SourceError.Api(status, reason)
            else -> SourceError.Http(status)
        },
    )
}

/** Open-Meteo descrive gli errori come `{"error": true, "reason": "..."}`. */
internal fun openMeteoReason(body: String): String? = runCatching {
    val obj = Json.parseToJsonElement(body).jsonObject
    if (obj["error"]?.jsonPrimitive?.booleanOrNull == true) obj["reason"]?.jsonPrimitive?.contentOrNull else null
}.getOrNull()
