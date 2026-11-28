package io.github.hunterfenix.nimbus.core.domain.air

import io.github.hunterfenix.nimbus.core.model.AqiLevel
import io.github.hunterfenix.nimbus.core.model.Pollen

/**
 * Classi dell'European Air Quality Index, con le soglie della documentazione Open-Meteo
 * (che riprende l'Agenzia Europea dell'Ambiente). Valori orari in µg/m³:
 *
 *            Buona  Discreta Moderata Scadente Molto sc. Estr. scadente
 *   EAQI     0-20   20-40    40-60    60-80    80-100    >100
 *   PM2.5    0-5    5-15     15-50    50-90    90-140    >140
 *   PM10     0-15   15-45    45-120   120-195  195-270   >270
 *   NO2      0-10   10-25    25-60    60-100   100-150   >150
 *   O3       0-60   60-100   100-120  120-160  160-180   >180
 *   SO2      0-20   20-40    40-125   125-190  190-275   >275
 *
 * L'indice complessivo è il PEGGIORE tra quelli dei singoli inquinanti.
 */
object AirQualityScale {
    enum class Pollutant(internal val upper: DoubleArray) {
        Aqi(doubleArrayOf(20.0, 40.0, 60.0, 80.0, 100.0)),
        Pm25(doubleArrayOf(5.0, 15.0, 50.0, 90.0, 140.0)),
        Pm10(doubleArrayOf(15.0, 45.0, 120.0, 195.0, 270.0)),
        NitrogenDioxide(doubleArrayOf(10.0, 25.0, 60.0, 100.0, 150.0)),
        Ozone(doubleArrayOf(60.0, 100.0, 120.0, 160.0, 180.0)),
        SulphurDioxide(doubleArrayOf(20.0, 40.0, 125.0, 190.0, 275.0)),
    }

    /** Il limite superiore è escluso: 20 è già "discreta" (come in "0-20, 20-40"). */
    fun level(value: Double?, pollutant: Pollutant): AqiLevel? {
        if (value == null) return null
        val i = pollutant.upper.indexOfFirst { value < it }
        return if (i < 0) AqiLevel.ExtremelyPoor else AqiLevel.entries[i]
    }

    enum class PollenLevel { None, Low, Moderate, High, VeryHigh }

    /**
     * Pollini: non esiste una scala europea unica; queste soglie (grani/m³) sono
     * un'approssimazione delle classi usate dalle reti aerobiologiche (es. EAN, Polleninfo).
     * Le graminacee causano sintomi a concentrazioni più basse degli alberi.
     */
    fun pollenLevel(value: Double?, pollen: Pollen): PollenLevel? {
        if (value == null) return null
        val (low, moderate, high) = when (pollen) {
            Pollen.Grass, Pollen.Ragweed, Pollen.Mugwort -> Triple(5.0, 20.0, 50.0)
            Pollen.Alder, Pollen.Birch, Pollen.Olive -> Triple(10.0, 50.0, 200.0)
        }
        return when {
            value < 1.0 -> PollenLevel.None
            value < low -> PollenLevel.Low
            value < moderate -> PollenLevel.Moderate
            value < high -> PollenLevel.High
            else -> PollenLevel.VeryHigh
        }
    }
}
