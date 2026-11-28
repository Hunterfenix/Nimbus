package io.github.hunterfenix.nimbus.core.source.openmeteo

/**
 * URL base delle API Open-Meteo. Sono funzioni, non costanti: verranno lette dalle
 * impostazioni a ogni richiesta, così cambiare server (istanza self-hosted, milestone 8)
 * non richiede di ricreare il client.
 *
 * Il geocoding ha un URL separato perché l'immagine Docker di Open-Meteo NON include il
 * servizio di geocoding: con un'istanza propria le previsioni vanno al tuo server, la
 * ricerca località resta su geocoding-api.open-meteo.com (o si disattiva).
 */
class OpenMeteoConfig(
    val forecastBaseUrl: () -> String = { DEFAULT_FORECAST_BASE_URL },
    val geocodingBaseUrl: () -> String = { DEFAULT_GEOCODING_BASE_URL },
    val ensembleBaseUrl: () -> String = { DEFAULT_ENSEMBLE_BASE_URL },
) {
    companion object {
        const val DEFAULT_FORECAST_BASE_URL = "https://api.open-meteo.com"
        const val DEFAULT_GEOCODING_BASE_URL = "https://geocoding-api.open-meteo.com"
        const val DEFAULT_ENSEMBLE_BASE_URL = "https://ensemble-api.open-meteo.com"
    }
}
