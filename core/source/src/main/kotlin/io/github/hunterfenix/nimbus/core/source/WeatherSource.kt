package io.github.hunterfenix.nimbus.core.source

/**
 * Contratto comune a tutte le fonti dati (ispirato all'idea di Breezy Weather, non al suo codice).
 *
 * Una fonte dichiara cosa sa fare tramite [capabilities] e implementa le interfacce
 * corrispondenti (es. ForecastSource, EnsembleSource, AlertSource...: arrivano dalla
 * milestone 2 in poi). Il repository sceglie la fonte per capacità, non per nome: aggiungere
 * una fonte nuova = una classe + una riga nel modulo DI, senza toccare UI o cache.
 */
interface WeatherSource {
    /** Identificatore stabile, salvato in database e impostazioni: non cambiarlo mai. */
    val id: String

    /** Nome mostrato all'utente e nei crediti (attribuzione richiesta da molte licenze dati). */
    val displayName: String

    val capabilities: Set<Capability>
}

enum class Capability {
    Forecast,
    Ensemble,
    AirQuality,
    Alerts,
    Radar,
    Geocoding,
    Observation, // misure reali, es. la tua stazione meteo (milestone 8)
}
