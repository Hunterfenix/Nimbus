package io.github.hunterfenix.nimbus.widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.hunterfenix.nimbus.core.data.repository.ForecastRepository
import io.github.hunterfenix.nimbus.core.data.repository.ForecastUpdateListener
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException
import org.koin.core.context.GlobalContext

/**
 * Aggiornamento in background. WorkManager (non AlarmManager) perché rispetta Doze, App
 * Standby e risparmio energetico: il sistema raggruppa i lavori di più app e li esegue
 * quando conviene. Il prezzo è che "ogni ora" è approssimativo.
 *
 * Nessun download superfluo: [ForecastRepository.refreshAll] passa per la RefreshPolicy,
 * quindi se l'app ha appena aggiornato il worker non scarica nulla.
 */
class ForecastRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        GlobalContext.get().get<ForecastRepository>().refreshAll()
        // Ridisegna comunque: anche senza download, "ora corrente" e prossime ore avanzano.
        WidgetUpdater.updateAll(applicationContext)
        Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // Gli errori di rete sono già gestiti (e ritentati) dalla RefreshPolicy: qui arrivano
        // solo imprevisti. retry() → WorkManager riprova con il proprio backoff esponenziale.
        Result.retry()
    }
}

object ForecastRefreshWork {
    private const val PERIODIC = "forecast-refresh"
    private const val ONCE = "forecast-refresh-once"

    private val constraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .setRequiresBatteryNotLow(true)
        .build()

    /** Idempotente: chiamarlo a ogni avvio non crea duplicati (lavoro "unico" per nome). */
    fun schedule(context: Context, intervalMinutes: Long = 60) {
        val request = PeriodicWorkRequestBuilder<ForecastRefreshWorker>(intervalMinutes, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    fun runOnce(context: Context) {
        val request = OneTimeWorkRequestBuilder<ForecastRefreshWorker>().setConstraints(constraints).build()
        WorkManager.getInstance(context).enqueueUniqueWork(ONCE, ExistingWorkPolicy.KEEP, request)
    }
}

/** Ridisegna tutti i widget. Se non ce n'è nessuno sulla home, updateAll non fa nulla. */
object WidgetUpdater {
    suspend fun updateAll(context: Context) {
        CompactWeatherWidget().updateAll(context)
        LargeWeatherWidget().updateAll(context)
    }

    /** Collega i widget al repository: ogni download riuscito li aggiorna subito. */
    fun listener(context: Context) = ForecastUpdateListener {
        try {
            updateAll(context.applicationContext)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Un widget che non si aggiorna non deve far fallire il refresh dei dati.
        }
    }
}
