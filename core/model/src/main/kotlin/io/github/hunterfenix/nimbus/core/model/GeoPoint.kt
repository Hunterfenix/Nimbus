package io.github.hunterfenix.nimbus.core.model

/**
 * Punto geografico WGS84 in gradi decimali.
 * Il costruttore rifiuta valori fuori intervallo: un errore qui è sempre un bug a monte
 * (parsing, input utente), meglio farlo emergere subito che mandarlo all'API.
 */
data class GeoPoint(val latitude: Double, val longitude: Double) {
    init {
        require(latitude in -90.0..90.0) { "latitude out of range: $latitude" }
        require(longitude in -180.0..180.0) { "longitude out of range: $longitude" }
    }
}
