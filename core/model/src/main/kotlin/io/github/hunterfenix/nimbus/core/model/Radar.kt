package io.github.hunterfenix.nimbus.core.model

import java.time.Instant

/** Sorgenti radar supportate. L'id è salvato nelle impostazioni: non cambiarlo. */
enum class RadarProvider(val id: String) {
    /** Open source (AGPL), API compatibile RainViewer v2; include il composito DPC sull'Italia. */
    LibreWxr("librewxr"),

    /** Gratuito solo per uso personale: zoom max 7, un solo schema colore, niente nowcast. */
    RainViewer("rainviewer"),

    /** Protezione Civile (Radar-DPC), solo Italia, WMS ogni 5 minuti. */
    Dpc("dpc"),
    ;

    companion object {
        fun fromId(id: String?) = entries.firstOrNull { it.id == id } ?: LibreWxr
    }
}

/**
 * Un fotogramma radar. [tileUrl] è un modello di URL nel formato di MapLibre:
 * `{z}/{x}/{y}` per i tile XYZ, oppure `{bbox-epsg-3857}` per un WMS.
 */
data class RadarFrame(val time: Instant, val nowcast: Boolean, val tileUrl: String)

data class RadarTimeline(
    val provider: RadarProvider,
    val frames: List<RadarFrame>,
    /** Zoom massimo dei dati: oltre, MapLibre ingrandisce l'ultimo livello ("overzoom"). */
    val maxZoom: Int,
    val attribution: String,
    val coverage: BoundingBox? = null,
)
