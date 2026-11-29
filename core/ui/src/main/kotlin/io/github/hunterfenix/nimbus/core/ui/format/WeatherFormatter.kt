package io.github.hunterfenix.nimbus.core.ui.format

import io.github.hunterfenix.nimbus.core.domain.units.UnitConverter
import io.github.hunterfenix.nimbus.core.model.PrecipitationUnit
import io.github.hunterfenix.nimbus.core.model.PressureUnit
import io.github.hunterfenix.nimbus.core.model.TemperatureUnit
import io.github.hunterfenix.nimbus.core.model.UnitPreferences
import io.github.hunterfenix.nimbus.core.model.WindSpeedUnit
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.chrono.IsoChronology
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Formattazione di valori meteo secondo unità e lingua. Puro Kotlin/JVM (nessuna risorsa
 * Android) così si può testare senza emulatore. Un valore null diventa "–": meglio dire
 * "non disponibile" che mostrare 0.
 */
class WeatherFormatter(
    private val units: UnitPreferences = UnitPreferences(),
    private val locale: Locale = Locale.getDefault(),
) {
    private val oneDecimal = NumberFormat.getNumberInstance(locale).apply {
        minimumFractionDigits = 0
        maximumFractionDigits = 1
    }
    // Per gli assi dei grafici: niente separatore delle migliaia ("1015", non "1.015").
    private val axisFormat = NumberFormat.getNumberInstance(locale).apply {
        minimumFractionDigits = 0
        maximumFractionDigits = 1
        isGroupingUsed = false
    }
    private val timeFormat = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)

    /**
     * Ora "piena" compatta per le etichette orarie: "11 AM" nelle lingue a 12 ore (invece di
     * "11:00 AM", che affianca male), "11:00" in quelle a 24 ore.
     */
    private val hourFormat: DateTimeFormatter = run {
        val pattern = DateTimeFormatterBuilder.getLocalizedDateTimePattern(null, FormatStyle.SHORT, IsoChronology.INSTANCE, locale)
        if (pattern.contains('a')) DateTimeFormatter.ofPattern(pattern.replace(":mm", "").replace(".mm", ""), locale) else timeFormat
    }

    fun temperature(c: Double?): String =
        c?.let { "${UnitConverter.temperature(it, units.temperature).roundToInt()}°" } ?: DASH

    /** Intervallo compatto "8–12°" (es. P10–P90 dell'ensemble), nell'unità scelta. */
    fun temperatureRange(lowC: Double, highC: Double): String {
        val lo = UnitConverter.temperature(minOf(lowC, highC), units.temperature).roundToInt()
        val hi = UnitConverter.temperature(maxOf(lowC, highC), units.temperature).roundToInt()
        return if (lo == hi) "$lo°" else "$lo–$hi°"
    }

    fun temperatureWithUnit(c: Double?): String = c?.let {
        val unit = if (units.temperature == TemperatureUnit.Celsius) "°C" else "°F"
        "${UnitConverter.temperature(it, units.temperature).roundToInt()} $unit"
    } ?: DASH

    fun windSpeed(kmh: Double?): String = kmh?.let {
        val v = UnitConverter.windSpeed(it, units.windSpeed)
        val unit = when (units.windSpeed) {
            WindSpeedUnit.KilometersPerHour -> "km/h"
            WindSpeedUnit.MetersPerSecond -> "m/s"
            WindSpeedUnit.Knots -> "kn"
        }
        "${v.roundToInt()} $unit"
    } ?: DASH

    fun precipitation(mm: Double?): String = mm?.let {
        val v = UnitConverter.precipitation(it, units.precipitation)
        when (units.precipitation) {
            PrecipitationUnit.Millimeters -> "${oneDecimal.format(v)} mm"
            PrecipitationUnit.Inches -> "${NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 2 }.format(v)} in"
        }
    } ?: DASH

    fun pressure(hPa: Double?): String = hPa?.let {
        val v = UnitConverter.pressure(it, units.pressure)
        when (units.pressure) {
            PressureUnit.Hectopascal -> "${v.roundToInt()} hPa"
            PressureUnit.MillimetersOfMercury -> "${v.roundToInt()} mmHg"
        }
    } ?: DASH

    /** Numero per gli assi: intero se tondo, altrimenti un decimale, col separatore della lingua. */
    fun axisNumber(v: Double): String = axisFormat.format(v)

    fun percent(p: Double?): String = p?.let { "${it.roundToInt()}%" } ?: DASH

    fun uv(index: Double?): String = index?.let { oneDecimal.format(it) } ?: DASH

    /** Visibilità: metri sotto 1 km, poi km senza decimali oltre 10 km. */
    fun visibility(m: Double?): String = m?.let {
        when {
            it < 1000 -> "${(it / 10).roundToInt() * 10} m"
            it < 10_000 -> "${oneDecimal.format(it / 1000)} km"
            else -> "${(it / 1000).roundToInt()} km"
        }
    } ?: DASH

    /** Ora nel fuso della LOCALITÀ (non del telefono): "14:00" in italiano, "2:00 PM" in inglese US. */
    fun time(instant: Instant?, zone: ZoneId): String = instant?.let { timeFormat.format(it.atZone(zone)) } ?: DASH

    fun hour(instant: Instant, zone: ZoneId): String = timeFormat.format(instant.atZone(zone))

    /** Ora piena per le etichette orarie ("11 AM" o "11:00", secondo la lingua). */
    fun hourLabel(instant: Instant, zone: ZoneId): String = hourFormat.format(instant.atZone(zone))

    /** Ora a due cifre per gli assi dei grafici ("06", "18"). */
    fun hourShort(instant: Instant, zone: ZoneId): String = "%02d".format(instant.atZone(zone).hour)

    /** "mar 13:00": giorno e ora, nel fuso indicato. */
    fun dayTime(instant: Instant, zone: ZoneId): String =
        "${weekdayShort(instant.atZone(zone).toLocalDate())} ${timeFormat.format(instant.atZone(zone))}"

    fun weekdayShort(date: LocalDate): String =
        date.dayOfWeek.getDisplayName(TextStyle.SHORT, locale).replaceFirstChar { it.titlecase(locale) }

    fun dayMonth(date: LocalDate): String = DateTimeFormatter.ofPattern("d MMM", locale).format(date)

    fun durationHoursMinutes(seconds: Double?): String = seconds?.let {
        val total = it.roundToInt() / 60
        "%d h %02d min".format(locale, total / 60, total % 60)
    } ?: DASH

    companion object {
        const val DASH = "–"
    }
}
