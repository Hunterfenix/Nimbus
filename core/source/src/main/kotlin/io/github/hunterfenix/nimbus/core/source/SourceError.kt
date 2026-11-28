package io.github.hunterfenix.nimbus.core.source

/** Errori di una fonte, già classificati per decidere cosa mostrare e se/quando riprovare. */
sealed interface SourceError {
    /** Niente rete, DNS, timeout: si riprova con backoff. */
    data object Network : SourceError

    /** HTTP 429: limite d'uso superato. Si riprova solo dopo una pausa lunga. */
    data class RateLimited(val reason: String?) : SourceError

    /** Errore spiegato dal server (es. 400 con `{"error":true,"reason":...}`): parametro sbagliato. */
    data class Api(val status: Int, val reason: String?) : SourceError

    /** Altro codice HTTP (5xx dopo i retry, 404 su un'istanza self-hosted mal configurata, …). */
    data class Http(val status: Int) : SourceError

    /** Risposta ricevuta ma non interpretabile. */
    data class Parse(val detail: String?) : SourceError
}

class WeatherSourceException(val error: SourceError, cause: Throwable? = null) :
    Exception(error.toString(), cause)
