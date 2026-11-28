package io.github.hunterfenix.nimbus.core.source.http

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpRequestRetry
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.UserAgent

object HttpClientFactory {

    /**
     * Un solo HttpClient per tutta l'app: OkHttp tiene un pool di connessioni (keep-alive,
     * HTTP/2), quindi più richieste allo stesso host riusano la connessione TLS già aperta.
     * OkHttp aggiunge da solo `Accept-Encoding: gzip` e decomprime: una previsione di 16
     * giorni da ~150 KB di JSON viaggia come ~25 KB.
     *
     * User-Agent volutamente generico ("Nimbus/versione"): identifica l'app (buona educazione
     * verso le API gratuite) ma niente modello di telefono, versione Android o altro.
     */
    fun create(
        appVersion: String,
        engine: HttpClientEngine? = null,
        retryBaseDelayMs: Long = 1_000, // i test lo abbassano per non aspettare secondi veri
    ): HttpClient {
        val config: io.ktor.client.HttpClientConfig<*>.() -> Unit = {
            expectSuccess = false // gli status li interpretiamo noi (vedi HttpErrors.kt)
            install(UserAgent) { agent = "Nimbus/$appVersion" }
            install(HttpTimeout) {
                connectTimeoutMillis = 10_000
                socketTimeoutMillis = 20_000
                requestTimeoutMillis = 30_000
            }
            install(HttpRequestRetry) {
                // Retry immediati solo per guasti transitori: 5xx ed eccezioni di I/O.
                // Il 429 NON si ritenta qui: lo gestisce RefreshPolicy con una pausa lunga.
                retryOnServerErrors(maxRetries = 2)
                retryOnException(maxRetries = 2, retryOnTimeout = true)
                // 1 s, 2 s (+ jitter casuale, per non sincronizzare i retry di più client).
                exponentialDelay(base = 2.0, baseDelayMs = retryBaseDelayMs, maxDelayMs = 8 * retryBaseDelayMs, randomizationMs = retryBaseDelayMs)
            }
        }
        return if (engine != null) HttpClient(engine, config) else HttpClient(OkHttp, config)
    }
}
