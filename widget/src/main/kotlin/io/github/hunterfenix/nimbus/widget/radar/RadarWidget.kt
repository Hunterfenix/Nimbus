package io.github.hunterfenix.nimbus.widget.radar

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.core.content.edit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.ContentScale
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.hunterfenix.nimbus.widget.R
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException
import org.koin.core.context.GlobalContext

/** Extra dell'intent che apre direttamente la schermata radar. */
const val EXTRA_OPEN = "io.github.hunterfenix.nimbus.OPEN"
const val OPEN_RADAR = "radar"

/**
 * Widget radar "alla Cirrus": mostra l'immagine composta dal worker. Il widget non scarica
 * nulla: legge il PNG già pronto, così ridisegnarlo (rotazione, cambio tema) è istantaneo.
 */
class RadarWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val file = File(context.filesDir, "radar_widget.png")
        val bitmap = if (file.exists()) BitmapFactory.decodeFile(file.path) else null
        val meta = RadarWidgetMeta.read(context)
        provideContent { GlanceTheme { Content(bitmap, meta) } }
    }

    @Composable
    private fun Content(bitmap: android.graphics.Bitmap?, meta: RadarWidgetMeta?) {
        val context = LocalContext.current
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.putExtra(EXTRA_OPEN, OPEN_RADAR)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        var modifier = GlanceModifier.fillMaxSize().cornerRadius(20.dp).background(GlanceTheme.colors.widgetBackground)
        if (open != null) modifier = modifier.clickable(actionStartActivity(open))
        Box(modifier = modifier, contentAlignment = Alignment.BottomStart) {
            if (bitmap != null) {
                Image(
                    ImageProvider(bitmap),
                    contentDescription = context.getString(R.string.widget_radar_description),
                    contentScale = ContentScale.Crop,
                    modifier = GlanceModifier.fillMaxSize(),
                )
            } else {
                Box(GlanceModifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(context.getString(R.string.widget_radar_loading), style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant))
                }
            }
            if (meta != null) {
                // Ora del DATO radar, sempre visibile (richiesta esplicita per i widget).
                Text(
                    "${meta.place} · ${meta.timeLabel()}",
                    style = TextStyle(color = ColorProvider(androidx.compose.ui.graphics.Color.White), fontSize = 12.sp),
                    modifier = GlanceModifier.padding(8.dp).background(ColorProvider(androidx.compose.ui.graphics.Color(0x99000000))).padding(4.dp),
                )
            }
        }
    }
}

internal data class RadarWidgetMeta(val place: String, val frameTime: Instant) {
    fun timeLabel(): String = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault()).format(frameTime)

    companion object {
        private const val PREFS = "radar_widget"
        fun read(context: Context): RadarWidgetMeta? {
            val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val t = p.getLong("time", 0L).takeIf { it > 0 } ?: return null
            return RadarWidgetMeta(p.getString("place", "").orEmpty(), Instant.ofEpochSecond(t))
        }
        fun write(context: Context, place: String, time: Instant) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
                putString("place", place)
                putLong("time", time.epochSecond)
            }
        }
    }
}

class RadarWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = RadarWidget()

    /** Primo widget radar aggiunto: lavoro periodico + un aggiornamento subito. */
    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        RadarWidgetWork.schedule(context)
    }

    /** Ultimo widget rimosso: niente più download in background. */
    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        RadarWidgetWork.cancel(context)
    }
}

class RadarWidgetWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        val koin = GlobalContext.get()
        val snapshot = RadarSnapshotRenderer(
            applicationContext, koin.get(), koin.get(), koin.get(), koin.get(),
        ).render()
        if (snapshot != null) RadarWidgetMeta.write(applicationContext, snapshot.placeName, snapshot.frameTime)
        RadarWidget().updateAll(applicationContext)
        Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.retry()
    }
}

object RadarWidgetWork {
    private const val PERIODIC = "radar-widget"
    private const val ONCE = "radar-widget-once"
    private val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** 15 minuti è il minimo di WorkManager; i radar escono ogni 5-10 minuti. */
    fun schedule(context: Context) {
        val wm = WorkManager.getInstance(context)
        wm.enqueueUniquePeriodicWork(
            PERIODIC, ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<RadarWidgetWorker>(15, TimeUnit.MINUTES).setConstraints(constraints).build(),
        )
        wm.enqueueUniqueWork(ONCE, ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<RadarWidgetWorker>().setConstraints(constraints).build())
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC)
    }
}
