package io.github.hunterfenix.nimbus.core.model

/** Rettangolo lat/lon (gradi) che approssima il dominio di un modello ad area limitata. */
data class BoundingBox(val south: Double, val west: Double, val north: Double, val east: Double) {
    operator fun contains(p: GeoPoint) = p.latitude in south..north && p.longitude in west..east
}

/**
 * Un modello di previsione selezionabile.
 *
 * @param id nome per il parametro `models` di Open-Meteo (con prefisso del centro, es. `dwd_icon_eu`).
 * @param metaName nome della cartella in `/data/<metaName>/static/meta.json` (ora della corsa).
 * @param domain null = globale. I rettangoli vengono dai `meta.json` di Open-Meteo (campo BBOX).
 */
data class WeatherModel(
    val id: String,
    val label: String,
    val provider: String,
    val resolutionKm: Double?,
    val horizonHours: Int?,
    val metaName: String?,
    val domain: BoundingBox? = null,
) {
    fun covers(p: GeoPoint) = domain == null || p in domain
}

object WeatherModels {
    const val BEST_MATCH = "best_match"

    /** Composito locale: ICON-2I finché c'è (≈72 h), poi ECMWF IFS. Non è un nome dell'API. */
    const val AUTO_ITALIA = "auto_italia"

    val ICON_2I = WeatherModel(
        "italia_meteo_arpae_icon_2i", "ICON-2I", "ItaliaMeteo-ARPAE", 2.2, 72,
        "italia_meteo_arpae_icon_2i", BoundingBox(33.7, 3.0, 48.9, 22.0),
    )
    val ECMWF_IFS = WeatherModel("ecmwf_ifs", "ECMWF IFS", "ECMWF", 9.0, 360, "ecmwf_ifs")
    val ICON_EU = WeatherModel(
        "dwd_icon_eu", "ICON-EU", "DWD", 7.0, 120, "dwd_icon_eu", BoundingBox(29.5, -23.5, 70.5, 62.5),
    )
    val ICON_D2 = WeatherModel(
        "dwd_icon_d2", "ICON-D2", "DWD", 2.2, 48, "dwd_icon_d2", BoundingBox(43.18, -3.94, 58.08, 20.34),
    )
    val ICON_SEAMLESS = WeatherModel("dwd_icon_seamless", "ICON (seamless)", "DWD", null, 180, null)
    val AROME_HD = WeatherModel(
        "meteofrance_arome_france_hd", "AROME HD", "Météo-France", 1.5, 48,
        "meteofrance_arome_france_hd", BoundingBox(37.5, -12.0, 55.4, 16.0),
    )
    val ARPEGE_EU = WeatherModel(
        "meteofrance_arpege_europe", "ARPEGE Europe", "Météo-France", 11.0, 102, "meteofrance_arpege_europe",
        BoundingBox(20.0, -32.0, 72.0, 42.0),
    )
    val GFS = WeatherModel("ncep_gfs_seamless", "GFS", "NOAA", 13.0, 384, "ncep_gfs013")

    /** Scelte possibili come modello principale di una località (oltre a best_match e Auto Italia). */
    val selectable = listOf(ICON_2I, ECMWF_IFS, ICON_EU, ICON_D2, ICON_SEAMLESS, AROME_HD, ARPEGE_EU, GFS)

    /** Modelli per il confronto, in ordine di risoluzione; si mostrano solo quelli che coprono il punto. */
    val comparable = listOf(AROME_HD, ICON_2I, ICON_D2, ICON_EU, ECMWF_IFS, ARPEGE_EU, GFS)

    fun byId(id: String): WeatherModel? = selectable.firstOrNull { it.id == id }

    /** Default per una località nuova: Auto Italia dentro il dominio di ICON-2I, altrimenti best_match. */
    fun defaultFor(p: GeoPoint): String = if (ICON_2I.covers(p)) AUTO_ITALIA else BEST_MATCH

    /** Modelli effettivamente richiesti all'API per un id "logico". */
    fun apiModels(modelId: String): List<String> = when (modelId) {
        AUTO_ITALIA -> listOf(ICON_2I.id, ECMWF_IFS.id)
        BEST_MATCH -> emptyList()
        else -> listOf(modelId)
    }

    /** Modelli di cui mostrare l'ora della corsa nel badge. */
    fun runInfoModels(modelId: String): List<WeatherModel> = when (modelId) {
        AUTO_ITALIA -> listOf(ICON_2I, ECMWF_IFS)
        else -> listOfNotNull(byId(modelId)?.takeIf { it.metaName != null })
    }
}
