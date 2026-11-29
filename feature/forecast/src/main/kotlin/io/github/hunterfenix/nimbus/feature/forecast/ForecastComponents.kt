package io.github.hunterfenix.nimbus.feature.forecast

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.hunterfenix.nimbus.core.domain.forecast.ForecastSelectors
import io.github.hunterfenix.nimbus.core.domain.forecast.ForecastSelectors.NowcastSummary
import io.github.hunterfenix.nimbus.core.domain.units.UnitConverter
import io.github.hunterfenix.nimbus.core.model.CurrentConditions
import io.github.hunterfenix.nimbus.core.model.DailyPoint
import io.github.hunterfenix.nimbus.core.model.EnsembleDay
import io.github.hunterfenix.nimbus.core.model.Reliability
import io.github.hunterfenix.nimbus.core.model.WeatherCode
import io.github.hunterfenix.nimbus.core.model.Forecast
import io.github.hunterfenix.nimbus.core.model.HourlyPoint
import io.github.hunterfenix.nimbus.core.model.NowcastStep
import io.github.hunterfenix.nimbus.core.source.SourceError
import io.github.hunterfenix.nimbus.core.ui.format.WeatherFormatter
import io.github.hunterfenix.nimbus.core.ui.weather.WeatherIcon
import io.github.hunterfenix.nimbus.core.ui.weather.labelRes
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt
import io.github.hunterfenix.nimbus.core.ui.R as UiR
import androidx.compose.ui.graphics.vector.ImageVector
import io.github.hunterfenix.nimbus.core.ui.icons.InfoIcons
import androidx.compose.material3.Icon

// Colori "semantici" fissi: la pioggia è blu e le temperature vanno dal freddo al caldo
// indipendentemente dal tema dinamico (il significato non deve cambiare con lo sfondo).
private val RainBlue = Color(0xFF3D8BE0)
private val ColdBlue = Color(0xFF4FA3E0)
private val WarmOrange = Color(0xFFF28C38)

private const val STALE_AFTER_HOURS = 3L

// ---------------------------------------------------------------------------------------
// Stato dell'aggiornamento
// ---------------------------------------------------------------------------------------

@Composable
internal fun StatusLine(fetchedAt: Instant?, now: Instant, error: SourceError?, zone: ZoneId, fmt: WeatherFormatter) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (fetchedAt != null) {
            val age = Duration.between(fetchedAt, now)
            val stale = age.toHours() >= STALE_AFTER_HOURS
            val text = when {
                age.toMinutes() < 1 -> stringResource(R.string.updated_just_now)
                age.toMinutes() < 60 -> stringResource(R.string.updated_minutes_ago, age.toMinutes())
                else -> stringResource(R.string.updated_at, fmt.time(fetchedAt, ZoneId.systemDefault()))
            }
            Text(
                if (stale) stringResource(R.string.stale_data, age.toHours()) else text,
                style = MaterialTheme.typography.labelMedium,
                color = if (stale) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (error != null) {
            Text(errorMessage(error), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
internal fun errorMessage(error: SourceError): String = when (error) {
    SourceError.Network -> stringResource(R.string.error_network)
    is SourceError.RateLimited -> stringResource(R.string.error_rate_limited)
    is SourceError.Api -> stringResource(R.string.error_api, error.reason ?: error.status.toString())
    is SourceError.Http -> stringResource(R.string.error_http, error.status)
    is SourceError.Parse -> stringResource(R.string.error_parse)
}

// ---------------------------------------------------------------------------------------
// Condizioni attuali
// ---------------------------------------------------------------------------------------

@Composable
internal fun CurrentHeader(current: CurrentConditions?, hour: HourlyPoint?, today: DailyPoint?, fmt: WeatherFormatter) {
    // Codice "attuale" sconosciuto (modello che non lo fornisce) → quello dell'ora corrente.
    val code = current?.weatherCode?.takeIf { it != WeatherCode.Unknown } ?: hour?.weatherCode ?: return
    val isDay = current?.isDay ?: hour?.isDay ?: true
    val temp = current?.temperature ?: hour?.temperature
    val apparent = current?.apparentTemperature ?: hour?.apparentTemperature
    val condition = stringResource(code.labelRes())

    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f)) {
            Text(
                fmt.temperature(temp),
                style = MaterialTheme.typography.displayLarge,
                fontWeight = FontWeight.Light,
            )
            Text(condition, style = MaterialTheme.typography.titleLarge)
            Text(
                stringResource(R.string.feels_like, fmt.temperature(apparent)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (today != null) {
                Text(
                    stringResource(R.string.max_min, fmt.temperature(today.temperatureMax), fmt.temperature(today.temperatureMin)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        WeatherIcon(code, isDay, size = 88.dp, decorative = true)
    }
}

// ---------------------------------------------------------------------------------------
// Prossime 2 ore (15 minuti)
// ---------------------------------------------------------------------------------------

@Composable
internal fun NowcastCard(summary: NowcastSummary, steps: List<NowcastStep>, zone: ZoneId, fmt: WeatherFormatter) {
    val text = when (summary) {
        NowcastSummary.Dry -> stringResource(R.string.nowcast_dry)
        is NowcastSummary.RainStarts -> stringResource(R.string.nowcast_starts, fmt.time(summary.at, zone))
        is NowcastSummary.RainingNow -> summary.stopsAt?.let { stringResource(R.string.nowcast_until, fmt.time(it, zone)) }
            ?: stringResource(R.string.nowcast_ongoing)
    }
    SectionCard(stringResource(R.string.section_nowcast), InfoIcons.Nowcast) {
        Text(text, style = MaterialTheme.typography.bodyLarge)
        if (summary !is NowcastSummary.Dry) {
            val maxMm = max(1.0, steps.maxOf { it.precipitation ?: 0.0 })
            val trackColor = MaterialTheme.colorScheme.surfaceVariant
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(top = 8.dp)
                    // Il grafico è un'immagine: per TalkBack basta il testo sopra.
                    .clearAndSetSemantics { },
            ) {
                val slot = size.width / steps.size
                val barWidth = slot * 0.7f
                steps.forEachIndexed { i, s ->
                    val x = i * slot + (slot - barWidth) / 2
                    drawRoundRect(trackColor, Offset(x, 0f), Size(barWidth, size.height), CornerRadius(4f))
                    val h = ((s.precipitation ?: 0.0) / maxMm).toFloat().coerceIn(0f, 1f) * size.height
                    if (h > 0f) drawRoundRect(RainBlue, Offset(x, size.height - h), Size(barWidth, h), CornerRadius(4f))
                }
            }
            Row(Modifier.fillMaxWidth()) {
                Text(fmt.time(steps.first().time.minus(Duration.ofMinutes(15)), zone), style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.weight(1f))
                Text(fmt.time(steps.last().time, zone), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------
// Orario 48 h
// ---------------------------------------------------------------------------------------

@Composable
internal fun HourlyCard(
    hours: List<HourlyPoint>,
    zone: ZoneId,
    fmt: WeatherFormatter,
    ensembleProbability: Map<Instant, Double> = emptyMap(),
    /** P10–P90 della temperatura: mostrato sotto la temperatura, se l'ensemble c'è. */
    ensembleRange: Map<Instant, Pair<Double, Double>> = emptyMap(),
) {
    if (hours.isEmpty()) return
    val showRange = hours.any { it.time in ensembleRange }
    SectionCard(stringResource(R.string.section_hourly), InfoIcons.Hourly) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(hours, key = { it.time.epochSecond }) { h ->
                val local = h.time.atZone(zone)
                val label = when {
                    h == hours.first() -> stringResource(R.string.now)
                    local.hour == 0 -> fmt.weekdayShort(local.toLocalDate())
                    else -> fmt.hourLabel(h.time, zone)
                }
                // Probabilità contata sui membri dell'ensemble quando c'è (più informativa di quella del modello).
                HourItem(
                    label, h, fmt, ensembleProbability[h.time] ?: h.precipitationProbability,
                    range = ensembleRange[h.time]?.let { (lo, hi) -> fmt.temperatureRange(lo, hi) },
                    showRange = showRange,
                )
            }
        }
        if (showRange) {
            Text(
                stringResource(R.string.hourly_range_note),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun HourItem(label: String, h: HourlyPoint, fmt: WeatherFormatter, pop: Double?, range: String?, showRange: Boolean) {
    val condition = stringResource(h.weatherCode.labelRes())
    val rangeDescription = range?.let { stringResource(R.string.hourly_range_description, it) }
    val description = buildString {
        append(label).append(", ").append(condition).append(", ").append(fmt.temperatureWithUnit(h.temperature))
        if (rangeDescription != null) append(", ").append(rangeDescription)
        if (pop != null && pop >= 10) append(", ").append(fmt.percent(pop))
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .widthIn(min = 56.dp)
            .padding(vertical = 4.dp)
            .clearAndSetSemantics { contentDescription = description },
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        WeatherIcon(h.weatherCode, h.isDay, size = 28.dp, decorative = true)
        Text(fmt.temperature(h.temperature), style = MaterialTheme.typography.titleMedium)
        // P10–P90 dell'ensemble: 8 membri su 10 stanno in questo intervallo. Riga vuota dove
        // manca (oltre l'orizzonte dell'ensemble), così le colonne restano allineate.
        if (showRange) {
            Text(range ?: " ", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // Probabilità mostrata solo se significativa: sotto il 10% è rumore visivo.
        Text(
            if (pop != null && pop >= 10) fmt.percent(pop) else " ",
            style = MaterialTheme.typography.labelSmall,
            color = RainBlue,
        )
    }
}

// ---------------------------------------------------------------------------------------
// Dettagli
// ---------------------------------------------------------------------------------------

private data class Tile(val icon: ImageVector, val title: String, val value: String, val detail: String?, val windFrom: Double? = null)

@Composable
internal fun DetailsGrid(
    forecast: Forecast,
    hour: HourlyPoint?,
    today: DailyPoint?,
    now: Instant,
    fmt: WeatherFormatter,
    camsUv: Pair<Double?, Double?> = null to null,
) {
    val current = forecast.current
    val compass = stringArrayResource(UiR.array.compass_16)
    val windDir = current?.windDirection ?: hour?.windDirection
    val tendency = ForecastSelectors.pressureTendency(forecast, now)

    val tiles = listOf(
        Tile(
            InfoIcons.Wind,
            stringResource(R.string.tile_wind),
            fmt.windSpeed(current?.windSpeed ?: hour?.windSpeed),
            listOfNotNull(
                windDir?.let { stringResource(UiR.string.wind_from, compass[UnitConverter.compassSector(it)]) },
                stringResource(R.string.gusts, fmt.windSpeed(current?.windGusts ?: hour?.windGusts)),
            ).joinToString(" · "),
            windFrom = windDir,
        ),
        Tile(
            InfoIcons.Humidity,
            stringResource(R.string.tile_humidity),
            fmt.percent(current?.relativeHumidity ?: hour?.relativeHumidity),
            stringResource(R.string.dew_point, fmt.temperature(hour?.dewPoint)),
        ),
        Tile(
            InfoIcons.Pressure,
            stringResource(R.string.tile_pressure),
            fmt.pressure(current?.pressureMsl ?: hour?.pressureMsl),
            tendency?.let {
                val trend = when (it.trend) {
                    ForecastSelectors.PressureTrend.Rising -> stringResource(R.string.pressure_rising)
                    ForecastSelectors.PressureTrend.Falling -> stringResource(R.string.pressure_falling)
                    ForecastSelectors.PressureTrend.Steady -> stringResource(R.string.pressure_steady)
                }
                "$trend (${fmt.pressureChange(it.deltaHPa)}/3h)"
            },
        ),
        Tile(
            InfoIcons.Clouds,
            stringResource(R.string.tile_clouds),
            fmt.percent(current?.cloudCover ?: hour?.cloudCover),
            stringResource(
                R.string.cloud_layers,
                fmt.percent(hour?.cloudCoverLow), fmt.percent(hour?.cloudCoverMid), fmt.percent(hour?.cloudCoverHigh),
            ),
        ),
        run {
            // Se il modello non fornisce l'UV (ICON-2I, ECMWF IFS), si usa quello di CAMS.
            val fromModel = hour?.uvIndex != null
            val uvNow = hour?.uvIndex ?: camsUv.first
            val uvMax = today?.uvIndexMax ?: camsUv.second
            Tile(
                InfoIcons.Uv,
                stringResource(R.string.tile_uv),
                fmt.uv(uvNow),
                listOfNotNull(
                    uvMax?.let { stringResource(R.string.uv_max_today, fmt.uv(it)) },
                    if (!fromModel && uvNow != null) stringResource(R.string.uv_source_cams) else null,
                ).joinToString(" · ").ifEmpty { null },
            )
        },
        Tile(InfoIcons.Visibility, stringResource(R.string.tile_visibility), fmt.visibility(hour?.visibility), null),
        Tile(
            InfoIcons.Sun,
            stringResource(R.string.tile_sun),
            "${fmt.time(today?.sunrise, forecast.zone)} – ${fmt.time(today?.sunset, forecast.zone)}",
            today?.daylightDurationSeconds?.let { stringResource(R.string.daylight, fmt.durationHoursMinutes(it)) },
        ),
        Tile(
            InfoIcons.Precipitation,
            stringResource(R.string.tile_precip_today),
            fmt.precipitation(today?.precipitationSum),
            today?.precipitationProbabilityMax?.let { stringResource(R.string.precip_prob_max, fmt.percent(it)) },
        ),
    )

    // Due colonne sui telefoni, di più su schermi larghi (tablet, pieghevoli aperti, orizzontale).
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = when {
            maxWidth >= 840.dp -> 4
            maxWidth >= 560.dp -> 3
            else -> 2
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            tiles.chunked(columns).forEach { row ->
                // IntrinsicSize.Min + fillMaxHeight: le schede di una riga sono alte quanto la più
                // alta. Senza, ognuna prende l'altezza del proprio testo (es. "Vento" va su due
                // righe e "Umidità" no) e la griglia risulta disallineata.
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                ) {
                    row.forEach { DetailTile(it, Modifier.weight(1f).fillMaxHeight()) }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

internal const val DETAIL_TILE_TAG = "detail_tile"

@Composable
private fun DetailTile(tile: Tile, modifier: Modifier) {
    Card(modifier = modifier.testTag(DETAIL_TILE_TAG).semantics(mergeDescendants = true) { }) {
        Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(tile.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(tile.title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tile.value, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f, fill = false))
                if (tile.windFrom != null) {
                    Spacer(Modifier.width(8.dp))
                    WindArrow(tile.windFrom, 20.dp, MaterialTheme.colorScheme.primary)
                }
            }
            if (tile.detail != null) {
                Text(tile.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * Freccia del vento. In meteorologia la direzione è quella DA CUI soffia (220° = libeccio,
 * da SO): la freccia punta dove il vento VA, quindi si ruota di direzione + 180°.
 */
@Composable
private fun WindArrow(fromDegrees: Double, size: Dp, color: Color) {
    Canvas(Modifier.size(size).rotate((fromDegrees + 180).toFloat()).clearAndSetSemantics { }) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w / 2, 0f)
            lineTo(w * 0.85f, h)
            lineTo(w / 2, h * 0.72f)
            lineTo(w * 0.15f, h)
            close()
        }
        drawPath(path, color)
    }
}

// ---------------------------------------------------------------------------------------
// 16 giorni
// ---------------------------------------------------------------------------------------

@Composable
internal fun DailyCard(
    days: List<DailyPoint>,
    now: Instant,
    zone: ZoneId,
    fmt: WeatherFormatter,
    ensembleDays: Map<java.time.LocalDate, EnsembleDay> = emptyMap(),
) {
    if (days.isEmpty()) return
    // Scala comune a tutti i giorni: le barre sono confrontabili tra loro (come in iOS/Breezy).
    val lo = days.mapNotNull { it.temperatureMin }.minOrNull() ?: return
    val hi = days.mapNotNull { it.temperatureMax }.maxOrNull() ?: return
    val todayDate = now.atZone(zone).toLocalDate()

    SectionCard(stringResource(R.string.section_daily, days.size), InfoIcons.Daily) {
        days.forEachIndexed { index, d ->
            if (index > 0) HorizontalDivider()
            DayRow(d, if (d.date == todayDate) stringResource(R.string.today) else fmt.weekdayShort(d.date), lo, hi, fmt, ensembleDays[d.date])
        }
    }
}

@Composable
private fun DayRow(d: DailyPoint, dayLabel: String, lo: Double, hi: Double, fmt: WeatherFormatter, ens: EnsembleDay?) {
    // Con l'ensemble: probabilità di giornata piovosa (≥ 1 mm) contata sui membri.
    val pop = ens?.rainDayProbability ?: d.precipitationProbabilityMax
    val condition = stringResource(d.weatherCode.labelRes())
    val reliabilityText = ens?.reliability?.let { stringResource(reliabilityLabel(it)) }
    val description = buildString {
        append(dayLabel).append(' ').append(fmt.dayMonth(d.date)).append(", ").append(condition)
        append(", min ").append(fmt.temperatureWithUnit(d.temperatureMin))
        append(", max ").append(fmt.temperatureWithUnit(d.temperatureMax))
        if (pop != null && pop >= 20) append(", ").append(fmt.percent(pop))
        if (reliabilityText != null) append(", ").append(reliabilityText)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .clearAndSetSemantics { contentDescription = description },
    ) {
        Column(Modifier.width(64.dp)) {
            Text(dayLabel, style = MaterialTheme.typography.bodyLarge)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(fmt.dayMonth(d.date), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                ens?.reliability?.let { ReliabilityDots(it, Modifier.padding(start = 4.dp)) }
            }
        }
        WeatherIcon(d.weatherCode, isDay = true, size = 28.dp, decorative = true)
        Text(
            if (pop != null && pop >= 20) fmt.percent(pop) else "",
            style = MaterialTheme.typography.labelMedium,
            color = RainBlue,
            textAlign = TextAlign.End,
            modifier = Modifier.width(44.dp),
        )
        Text(
            fmt.temperature(d.temperatureMin),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            modifier = Modifier.width(40.dp),
        )
        TemperatureRangeBar(d.temperatureMin, d.temperatureMax, lo, hi, Modifier.weight(1f).padding(horizontal = 8.dp))
        Text(fmt.temperature(d.temperatureMax), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.width(36.dp))
    }
}

@Composable
private fun TemperatureRangeBar(min: Double?, max: Double?, lo: Double, hi: Double, modifier: Modifier) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    Box(modifier.height(6.dp)) {
        Canvas(Modifier.fillMaxWidth().height(6.dp)) {
            val r = CornerRadius(size.height / 2)
            drawRoundRect(track, cornerRadius = r)
            if (min == null || max == null || hi <= lo) return@Canvas
            val x0 = ((min - lo) / (hi - lo)).toFloat() * size.width
            val x1 = ((max - lo) / (hi - lo)).toFloat() * size.width
            drawRoundRect(
                Brush.horizontalGradient(listOf(ColdBlue, WarmOrange), startX = 0f, endX = size.width),
                topLeft = Offset(x0, 0f),
                size = Size(max(x1 - x0, size.height), size.height),
                cornerRadius = r,
            )
        }
    }
}

/** Affidabilità come tre pallini (●●● alta, ●●○ media, ●○○ bassa): leggibile anche senza colore. */
@Composable
internal fun ReliabilityDots(r: Reliability, modifier: Modifier = Modifier) {
    val filled = when (r) {
        Reliability.High -> 3
        Reliability.Medium -> 2
        Reliability.Low -> 1
    }
    val color = when (r) {
        Reliability.High -> ReliableGreen
        Reliability.Medium -> MaterialTheme.colorScheme.tertiary
        Reliability.Low -> MaterialTheme.colorScheme.error
    }
    Canvas(modifier.size(width = 18.dp, height = 6.dp).clearAndSetSemantics { }) {
        val r0 = size.height / 2
        repeat(3) { i ->
            val c = Offset(r0 + i * (size.width - 2 * r0) / 2, r0)
            if (i < filled) drawCircle(color, r0, c) else drawCircle(color.copy(alpha = 0.25f), r0, c)
        }
    }
}

internal fun reliabilityLabel(r: Reliability) = when (r) {
    Reliability.High -> R.string.reliability_high
    Reliability.Medium -> R.string.reliability_medium
    Reliability.Low -> R.string.reliability_low
}

private val ReliableGreen = Color(0xFF2E9E5B)

// ---------------------------------------------------------------------------------------
// Comuni
// ---------------------------------------------------------------------------------------

@Composable
internal fun SectionCard(title: String, icon: ImageVector? = null, content: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Icona decorativa: il titolo dice già di cosa si tratta (TalkBack legge solo quello).
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.semantics(mergeDescendants = true) { heading() }) {
                if (icon != null) {
                    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                }
                Text(title, style = MaterialTheme.typography.titleMedium)
            }
            content()
        }
    }
}

@Composable
internal fun Footer(forecast: Forecast, modelLabel: String?) {
    Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        val grid = String.format(
            Locale.ROOT, "%.2f, %.2f · %d m",
            forecast.gridPoint.latitude, forecast.gridPoint.longitude, (forecast.elevation ?: 0.0).roundToInt(),
        )
        Text(
            stringResource(R.string.footer_model, modelLabel ?: "best_match", grid),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            stringResource(R.string.footer_attribution),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
