package io.github.hunterfenix.nimbus.core.model

import java.time.LocalDate

/** Neve fresca caduta in un giorno secondo il modello (giorno nel fuso della località). */
data class SnowfallDay(val date: LocalDate, val cm: Double)

/** Satelliti con il prodotto NDSI Snow Cover giornaliero su NASA GIBS (tutti a 500 m circa). */
enum class SnowSatellite(val layer: String, val label: String) {
    // MODIS Terra e VIIRS Suomi-NPP non sono più aggiornati (verificato a dicembre 2026).
    Aqua("MODIS_Aqua_NDSI_Snow_Cover", "MODIS Aqua"),
    Noaa20("VIIRS_NOAA20_NDSI_Snow_Cover", "VIIRS NOAA-20"),
    Noaa21("VIIRS_NOAA21_NDSI_Snow_Cover", "VIIRS NOAA-21"),
}
