package io.github.hunterfenix.nimbus.widget.snow

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import io.github.hunterfenix.nimbus.core.data.repository.ForecastRepository
import io.github.hunterfenix.nimbus.core.data.repository.LocationRepository
import io.github.hunterfenix.nimbus.core.data.repository.RadarRepository
import io.github.hunterfenix.nimbus.core.data.settings.SettingsRepository
import io.github.hunterfenix.nimbus.core.domain.snow.RadarWindow
import io.github.hunterfenix.nimbus.core.domain.snow.SnowAction
import io.github.hunterfenix.nimbus.core.domain.snow.SnowCheck
import io.github.hunterfenix.nimbus.core.domain.snow.SnowDetector
import io.github.hunterfenix.nimbus.core.domain.snow.SnowIntensity
import io.github.hunterfenix.nimbus.core.domain.snow.SnowTrackerPolicy
import io.github.hunterfenix.nimbus.core.domain.snow.SnowVerdict
import io.github.hunterfenix.nimbus.core.model.Forecast
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.model.PrecipitationUnit
import io.github.hunterfenix.nimbus.core.model.RadarFrame
import io.github.hunterfenix.nimbus.core.model.RadarProvider
import io.github.hunterfenix.nimbus.core.model.RadarTimeline
import io.github.hunterfenix.nimbus.core.model.SavedLocation
import io.github.hunterfenix.nimbus.core.ui.format.WeatherFormatter
import io.github.hunterfenix.nimbus.core.ui.locale.AppLocales
import io.github.hunterfenix.nimbus.core.ui.units.RegionalUnits
import io.github.hunterfenix.nimbus.widget.R
import io.github.hunterfenix.nimbus.widget.radar.TileMath
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.readRawBytes
import io.ktor.http.isSuccess
import java.time.Duration
import java.time.Instant
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.first
import org.koin.core.context.GlobalContext
import io.github.hunterfenix.nimbus.core.ui.R as UiR

/**
 * Snow tracker, ogni 15 minuti:
 *  1. **filtro offline** sulla previsione in cache ([SnowDetector.snowPossible]): nella stragrande
 *     maggioranza dei controlli finisce qui, senza rete né batteria spesa;
 *  2. se la neve è possibile: previsione aggiornata (se più vecchia di 20 minuti) e ultimo
 *     fotogramma radar osservato, letto in un cerchio di 2,5 km attorno alla località;
 *  3. verdetto a tre fonti ([SnowDetector.evaluate]) e isteresi ([SnowTrackerPolicy]):
 *     una notifica quando inizia a nevicare, ritirata un'ora dopo che smette.
 *
 * Rete: solo Open-Meteo (già usato) e il server radar scelto nelle impostazioni (LibreWXR,
 * anche self-hosted), con RainViewer come riserva. Il radar DPC non distingue la neve: non serve.
 */
class SnowCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        val koin = GlobalContext.get()
        val settings = koin.get<SettingsRepository>()
        if (!settings.snowTracker.first()) return Result.success()
        val forecasts = koin.get<ForecastRepository>()
        val now = Instant.now()
        val places = koin.get<LocationRepository>().observeLocations().first()
        val state = settings.snowState.first().filterKeys { id -> places.any { it.id == id } }.toMutableMap()
        val radar = RadarReader(koin.get(), koin.get())

        for (place in places) {
            var current = forecasts.observe(place.id).first { !it.isLoading }
            var forecast = current.forecast ?: continue
            val verdict: SnowCheck? = if (!SnowDetector.snowPossible(forecast, now)) {
                null
            } else {
                // Il controllo vero usa dati freschi: "current" di Open-Meteo è al quarto d'ora.
                if (current.fetchedAt?.let { Duration.between(it, now) > FRESH } != false) {
                    forecasts.refresh(place.id)
                    current = forecasts.observe(place.id).first { !it.isLoading }
                    forecast = current.forecast ?: forecast
                }
                radar.check(place.point, forecast, now)
            }
            val action = SnowTrackerPolicy.decide(state[place.id], verdict?.verdict ?: SnowVerdict.Dry, now)
            when (action) {
                SnowAction.Notify -> {
                    state[place.id] = now
                    SnowNotifier.show(applicationContext, place, forecast, verdict!!)
                }
                SnowAction.StillSnowing -> state[place.id] = now
                SnowAction.Clear -> {
                    state.remove(place.id)
                    SnowNotifier.cancel(applicationContext, place.id)
                }
                SnowAction.Nothing -> Unit
            }
        }
        settings.setSnowState(state)
        Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.retry()
    }

    private companion object {
        val FRESH: Duration = Duration.ofMinutes(20)
    }
}

/**
 * Lettura dei tile radar per più località nello stesso controllo: ogni tile si scarica una volta
 * sola (due località vicine condividono lo stesso tile).
 */
internal class RadarReader(private val repo: RadarRepository, private val http: HttpClient) {
    private var frame: Pair<RadarTimeline, RadarFrame>? = null
    private var frameLoaded = false
    private val tiles = HashMap<String, IntArray?>()

    suspend fun check(point: GeoPoint, forecast: Forecast, now: Instant): SnowCheck {
        val (timeline, latest) = latestFrame(now) ?: return SnowDetector.evaluate(forecast, now, null, null)
        val z = minOf(timeline.maxZoom, MAX_ZOOM)
        val (cx, cy) = TileMath.pixel(point.latitude, point.longitude, z)
        val radius = SnowDetector.RADIUS_METERS / RadarWindow.metersPerPixel(point.latitude, z)
        val world = 1 shl z
        // Si scaricano prima i tile toccati dal cerchio (1, al massimo 4), poi si legge.
        val needed = buildSet {
            for (dx in listOf(-radius, radius)) for (dy in listOf(-radius, radius)) {
                add(TileMath.tileOf(cx + dx) to TileMath.tileOf(cy + dy))
            }
        }
        val url = latest.tileUrl.replace("/1_1.png", "/0_1.png") // senza smoothing: colori esatti
        val pixels = needed.associateWith { (x, y) ->
            if (y !in 0 until world) null else tile(TileMath.fill(url, z, Math.floorMod(x, world), y))
        }
        val window = RadarWindow.analyze(cx, cy, radius) { gx, gy ->
            val tx = Math.floorDiv(gx, TileMath.TILE)
            val ty = Math.floorDiv(gy, TileMath.TILE)
            pixels[tx to ty]?.get((gy - ty * TileMath.TILE) * TileMath.TILE + (gx - tx * TileMath.TILE))
        }
        return SnowDetector.evaluate(forecast, now, window, latest.time)
    }

    /** Server scelto (LibreWXR) e, se non risponde o è fermo, RainViewer. */
    private suspend fun latestFrame(now: Instant): Pair<RadarTimeline, RadarFrame>? {
        if (frameLoaded) return frame
        frameLoaded = true
        for (provider in listOf(RadarProvider.LibreWxr, RadarProvider.RainViewer)) {
            val timeline = try {
                repo.timeline(provider)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                continue
            }
            val latest = timeline.frames.filter { !it.nowcast && "{z}" in it.tileUrl }.maxByOrNull { it.time } ?: continue
            if (Duration.between(latest.time, now) > SnowDetector.MAX_RADAR_AGE) continue
            frame = timeline to latest
            return frame
        }
        return null
    }

    private suspend fun tile(url: String): IntArray? = tiles.getOrPut(url) {
        try {
            val response = http.get(url)
            if (!response.status.isSuccess()) return@getOrPut null
            val bytes = response.readRawBytes()
            // Colori non premoltiplicati: servono i valori esatti della palette, anche dei pixel semitrasparenti.
            val opts = BitmapFactory.Options().apply { inPremultiplied = false }
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return@getOrPut null
            if (bmp.width != TileMath.TILE || bmp.height != TileMath.TILE) return@getOrPut null
            IntArray(TileMath.TILE * TileMath.TILE).also {
                bmp.getPixels(it, 0, TileMath.TILE, 0, 0, TileMath.TILE, TileMath.TILE)
                bmp.recycle()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private companion object {
        /** z8 ≈ 450 m/pixel alle nostre latitudini: un cerchio di 2,5 km sono ~100 pixel. */
        const val MAX_ZOOM = 8
    }
}

object SnowNotifier {
    private const val CHANNEL = "snow_tracker"
    private const val ID_BASE = 0x5000

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) != null) return
        val ctx = AppLocales.wrap(context)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, ctx.getString(R.string.snow_channel_name), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = ctx.getString(R.string.snow_channel_description)
            },
        )
    }

    suspend fun show(context: Context, place: SavedLocation, forecast: Forecast, check: SnowCheck) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        ensureChannel(context)
        val ctx = AppLocales.wrap(context)
        val locale = AppLocales.resolve(ctx.resources)
        val units = RegionalUnits.resolve(GlobalContext.get().get<SettingsRepository>().unitSettings.first())
        val fmt = WeatherFormatter(units, locale)
        val name = if (place.isDeviceLocation) ctx.getString(UiR.string.my_location) else place.name

        val intensity = when (check.intensity) {
            SnowIntensity.Heavy -> R.string.snow_intensity_heavy
            SnowIntensity.Moderate -> R.string.snow_intensity_moderate
            else -> R.string.snow_intensity_light
        }
        val lines = buildList {
            add(ctx.getString(R.string.snow_detail_radar, ctx.getString(intensity)))
            if (check.temperature != null && check.wetBulb != null) {
                add(ctx.getString(R.string.snow_detail_temperature, fmt.temperature(check.temperature), fmt.temperature(check.wetBulb)))
            }
            check.nextHourSnowCm?.takeIf { it > 0.0 }?.let { cm ->
                val amount = if (units.precipitation == PrecipitationUnit.Inches) {
                    String.format(locale, "%.1f in", cm / 2.54)
                } else {
                    String.format(locale, "%.1f cm", cm)
                }
                add(ctx.getString(R.string.snow_detail_next_hour, amount))
            }
        }
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pending = open?.let {
            PendingIntent.getActivity(context, ID_BASE + place.id.toInt(), it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_snow)
            .setColor(0xFF5F9FFF.toInt())
            .setContentTitle(ctx.getString(R.string.snow_title, name))
            .setContentText(lines.first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(lines.joinToString("\n")))
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setTimeoutAfter(Duration.ofHours(3).toMillis())
            .setAutoCancel(true)
            .apply { if (pending != null) setContentIntent(pending) }
            .build()
        NotificationManagerCompat.from(context).notify(notificationId(place.id), notification)
    }

    fun cancel(context: Context, placeId: Long) {
        NotificationManagerCompat.from(context).cancel(notificationId(placeId))
    }

    private fun notificationId(placeId: Long) = ID_BASE + placeId.toInt()
}
