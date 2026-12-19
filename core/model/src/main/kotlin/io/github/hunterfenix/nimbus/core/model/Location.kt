package io.github.hunterfenix.nimbus.core.model

/** Località salvata dall'utente (modalità principale dell'app: niente GPS). */
data class SavedLocation(
    val id: Long,
    val name: String,
    /** Regione/provincia/paese, già pronta per la UI (es. "Lazio, Italia"). */
    val subtitle: String,
    val countryCode: String?,
    val point: GeoPoint,
    val elevation: Double?,
    /** ID IANA (es. "Europe/Rome"): gli orari si mostrano nel fuso della località, non del telefono. */
    val timezone: String?,
    /** Modello meteo scelto per questa località (id dell'API Open-Meteo, es. "best_match"). */
    val modelId: String,
    val sortOrder: Int,
    /** true = "La mia posizione" (dal GPS/rete del telefono), sempre in cima alla lista. */
    val isDeviceLocation: Boolean = false,
)

/** Risultato di una ricerca di località (geocoding). */
data class PlaceSearchResult(
    /** ID GeoNames: stabile, usato per non salvare due volte la stessa località. */
    val geonameId: Long,
    val name: String,
    val admin1: String?,
    val admin2: String?,
    val country: String?,
    val countryCode: String?,
    val point: GeoPoint,
    val elevation: Double?,
    val timezone: String?,
    val population: Long?,
) {
    /** Punto scritto come coordinate (id negativo), non un toponimo GeoNames. */
    val isCoordinate: Boolean get() = geonameId < 0

    /** "Provincia di Roma, Lazio, Italia" senza ripetizioni né buchi. */
    val subtitle: String
        get() = listOfNotNull(admin2, admin1, country)
            .filter { it.isNotBlank() && it != name }
            .distinct()
            .joinToString(", ")
}
