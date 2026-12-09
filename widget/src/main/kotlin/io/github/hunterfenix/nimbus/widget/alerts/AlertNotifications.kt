package io.github.hunterfenix.nimbus.widget.alerts

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.hunterfenix.nimbus.core.data.alerts.AlertRepository
import io.github.hunterfenix.nimbus.core.data.alerts.BackgroundScheduler
import io.github.hunterfenix.nimbus.core.data.repository.LocationRepository
import io.github.hunterfenix.nimbus.core.data.settings.SettingsRepository
import io.github.hunterfenix.nimbus.core.model.AlertLevel
import io.github.hunterfenix.nimbus.core.model.WeatherAlert
import io.github.hunterfenix.nimbus.widget.R
import io.github.hunterfenix.nimbus.widget.snow.SnowCheckWorker
import io.github.hunterfenix.nimbus.widget.snow.SnowNotifier
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.first
import org.koin.core.context.GlobalContext

/**
 * Controllo periodico delle allerte. Logica:
 *  1. regioni di TUTTE le località salvate (una richiesta al feed, condivisa);
 *  2. allerte non scadute di livello ≥ giallo;
 *  3. notifica solo quelle con identificatore mai notificato (persistente in DataStore).
 * Un'allerta aggiornata da MeteoAlarm ha un nuovo identificatore → nuova notifica: è voluto,
 * un cambio di livello o di orario va comunicato.
 */
class AlertCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        val koin = GlobalContext.get()
        val settings = koin.get<SettingsRepository>()
        if (!settings.alertNotifications.first()) return Result.success()
        val repo = koin.get<AlertRepository>()
        val now = Instant.now()
        val places = koin.get<LocationRepository>().observeLocations().first()
        // Una sola voce per regione: due località nel Lazio non producono notifiche doppie.
        val byRegion = places.mapNotNull { p -> repo.regionOf(p.point)?.let { it to p } }.distinctBy { it.first.emmaId }
        val alerts = byRegion.flatMap { (_, place) -> repo.alertsFor(place.point).alerts }
            .filter { it.isActiveOrUpcoming(now) && it.level >= AlertLevel.Yellow }
            .distinctBy { it.id }
        val notified = settings.notifiedAlerts.first()
        val fresh = alerts.filter { it.id !in notified }
        fresh.forEach { AlertNotifier.show(applicationContext, it) }
        settings.markNotified(fresh.map { it.id }.toSet(), keep = alerts.map { it.id }.toSet())
        Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.retry()
    }
}

object AlertNotifier {
    private const val CHANNEL = "weather_alerts"

    /** Canale dedicato: da Impostazioni di Android si sceglie suono, vibrazione, importanza. */
    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.alert_channel_name), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = context.getString(R.string.alert_channel_description)
            },
        )
    }

    fun show(context: Context, alert: WeatherAlert) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return // permesso revocato: nessuna notifica (l'app non insiste)
        }
        ensureChannel(context)
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pending = open?.let {
            PendingIntent.getActivity(context, alert.id.hashCode(), it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        val time = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault())
        val window = context.getString(R.string.alert_notification_window, alert.onset?.let(time::format) ?: "", time.format(alert.expires))
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_alert)
            .setColor(
                when (alert.level) {
                    AlertLevel.Red -> 0xFFD7263D.toInt()
                    AlertLevel.Orange -> 0xFFF2852B.toInt()
                    else -> 0xFFF2C200.toInt()
                },
            )
            .setContentTitle(alert.headline)
            .setContentText(window)
            .setStyle(NotificationCompat.BigTextStyle().bigText(listOfNotNull(window, alert.instruction).joinToString("\n")))
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setPriority(if (alert.level >= AlertLevel.Orange) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setTimeoutAfter(maxOf(0L, alert.expires.toEpochMilli() - System.currentTimeMillis())) // sparisce quando scade
            .setAutoCancel(true)
            .apply { if (pending != null) setContentIntent(pending) }
            .build()
        NotificationManagerCompat.from(context).notify(alert.id.hashCode(), notification)
    }
}

/** Implementazione di [BackgroundScheduler] con WorkManager. */
class WorkBackgroundScheduler(private val context: Context) : BackgroundScheduler {
    override fun setAlertChecks(enabled: Boolean) {
        val wm = WorkManager.getInstance(context)
        if (!enabled) {
            wm.cancelUniqueWork(WORK)
            return
        }
        AlertNotifier.ensureChannel(context)
        wm.enqueueUniquePeriodicWork(
            WORK, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<AlertCheckWorker>(30, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build(),
        )
    }

    override fun setSnowChecks(enabled: Boolean) {
        val wm = WorkManager.getInstance(context)
        if (!enabled) {
            wm.cancelUniqueWork(SNOW_WORK)
            return
        }
        SnowNotifier.ensureChannel(context)
        // 15 minuti è il minimo di WorkManager; il primo filtro è offline, quindi costa poco.
        wm.enqueueUniquePeriodicWork(
            SNOW_WORK, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SnowCheckWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build(),
        )
    }

    private companion object {
        const val WORK = "alert-check"
        const val SNOW_WORK = "snow-check"
    }
}
