package io.github.hunterfenix.nimbus.core.model

/** Come l'app usa la posizione del dispositivo. Default: [Off] (solo località manuali). */
enum class LocationMode {
    /** Nessun accesso alla posizione: nessun permesso richiesto. */
    Off,

    /** Posizione del dispositivo ridotta a una griglia di ~2 km prima di qualsiasi invio. */
    Approximate,

    /** Coordinate esatte (comunque arrotondate a 4 decimali, ~11 m). */
    Precise,
}
