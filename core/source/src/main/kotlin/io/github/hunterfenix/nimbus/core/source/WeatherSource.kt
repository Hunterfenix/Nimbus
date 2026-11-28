package io.github.hunterfenix.nimbus.core.source

import io.github.hunterfenix.nimbus.core.model.EnsembleForecast
import io.github.hunterfenix.nimbus.core.model.Forecast
import io.github.hunterfenix.nimbus.core.model.ModelRun
import io.github.hunterfenix.nimbus.core.model.WeatherModel
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.model.PlaceSearchResult

/**
 * Contratto comune a tutte le fonti dati (ispirato all'idea di Breezy Weather, non al suo codice).
 *
 * Una fonte dichiara cosa sa fare tramite [capabilities] e implementa le interfacce
 * corrispondenti. Il repository sceglie la fonte per capacità, non per nome: aggiungere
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

/**
 * Fonte di previsioni. Il download ([fetchRaw]) e l'interpretazione ([parse]) sono separati
 * di proposito: in cache si salva la risposta ORIGINALE del server, e la si reinterpreta a
 * ogni lettura. Così un cambio del modello di dominio non richiede migrazioni del database,
 * e la cache è sempre la "verità" ricevuta, utile anche per il debug.
 */
interface ForecastSource : WeatherSource {
    /** @throws WeatherSourceException */
    suspend fun fetchRaw(point: GeoPoint, modelId: String): String

    /** @throws WeatherSourceException con [SourceError.Parse] se il contenuto non è valido. */
    fun parse(raw: String, modelId: String): Forecast
}

/** Ensemble: molti membri per la banda d'incertezza e la probabilità di pioggia. */
interface EnsembleSource : WeatherSource {
    suspend fun fetchRaw(point: GeoPoint): String
    fun parse(raw: String): EnsembleForecast
}

/** Più modelli deterministici affiancati, per il confronto. */
interface ComparisonSource : WeatherSource {
    suspend fun fetchRaw(point: GeoPoint, modelIds: List<String>): String
    fun parse(raw: String, modelIds: List<String>): Map<String, Forecast>
}

/** Ora dell'ultima corsa di un modello. */
interface ModelRunSource {
    suspend fun latestRun(model: WeatherModel): ModelRun?
}

interface GeocodingSource : WeatherSource {
    /** @throws WeatherSourceException */
    suspend fun search(query: String, language: String, count: Int = 10): List<PlaceSearchResult>
}
