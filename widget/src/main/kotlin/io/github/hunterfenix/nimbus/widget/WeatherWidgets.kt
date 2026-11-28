package io.github.hunterfenix.nimbus.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle

// ---------------------------------------------------------------------------------------
// Widget compatto: temperatura, icona, località, max/min, ora del dato.
// ---------------------------------------------------------------------------------------

class CompactWeatherWidget : GlanceAppWidget() {
    // Responsive: Glance prepara un layout per ciascuna dimensione e il launcher sceglie
    // quello che entra, senza dover risvegliare l'app quando l'utente ridimensiona.
    override val sizeMode = SizeMode.Responsive(setOf(SMALL, MEDIUM))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val state = WidgetSnapshotLoader.load(context)
        provideContent { GlanceTheme { WidgetFrame { CompactContent(state) } } }
    }

    companion object {
        val SMALL = DpSize(60.dp, 60.dp)
        val MEDIUM = DpSize(160.dp, 60.dp)
    }
}

class CompactWeatherWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = CompactWeatherWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        ForecastRefreshWork.runOnce(context) // primo widget aggiunto: dati freschi subito
    }
}

@Composable
private fun CompactContent(state: WidgetContentState) {
    val s = (state as? WidgetContentState.Ready)?.snapshot ?: return Placeholder(state)
    if (LocalSize.current.width < CompactWeatherWidget.MEDIUM.width) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = GlanceModifier.fillMaxSize()) {
            Image(ImageProvider(s.iconRes), s.condition, GlanceModifier.size(28.dp))
            Text(s.temperature, style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 18.sp, fontWeight = FontWeight.Medium))
        }
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = GlanceModifier.fillMaxSize()) {
        Image(ImageProvider(s.iconRes), s.condition, GlanceModifier.size(40.dp))
        Spacer(GlanceModifier.width(8.dp))
        Text(s.temperature, style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 30.sp))
        Spacer(GlanceModifier.width(10.dp))
        Column(GlanceModifier.defaultWeight()) {
            Text(s.locationName, maxLines = 1, style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Medium))
            Text(s.maxMin, maxLines = 1, style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp))
            Text(s.updatedAt, maxLines = 1, style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 11.sp))
        }
    }
}

// ---------------------------------------------------------------------------------------
// Widget grande: intestazione + prossime 6 ore (+ 4 giorni se c'è spazio).
// ---------------------------------------------------------------------------------------

class LargeWeatherWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(WIDE, TALL))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val state = WidgetSnapshotLoader.load(context)
        provideContent { GlanceTheme { WidgetFrame { LargeContent(state) } } }
    }

    companion object {
        val WIDE = DpSize(250.dp, 110.dp)
        val TALL = DpSize(250.dp, 220.dp)
    }
}

class LargeWeatherWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = LargeWeatherWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        ForecastRefreshWork.runOnce(context)
    }
}

@Composable
private fun LargeContent(state: WidgetContentState) {
    val s = (state as? WidgetContentState.Ready)?.snapshot ?: return Placeholder(state)
    Column(GlanceModifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = GlanceModifier.fillMaxWidth()) {
            Image(ImageProvider(s.iconRes), s.condition, GlanceModifier.size(40.dp))
            Spacer(GlanceModifier.width(8.dp))
            Text(s.temperature, style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 30.sp))
            Spacer(GlanceModifier.width(10.dp))
            Column(GlanceModifier.defaultWeight()) {
                Text(s.locationName, maxLines = 1, style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium))
                Text("${s.condition} · ${s.maxMin}", maxLines = 1, style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp))
            }
            Text(s.updatedAt, style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 11.sp))
        }
        Spacer(GlanceModifier.height(8.dp))
        Row(GlanceModifier.fillMaxWidth()) {
            s.hours.forEach { CellView(it, GlanceModifier.defaultWeight()) }
        }
        if (LocalSize.current.height >= LargeWeatherWidget.TALL.height && s.days.isNotEmpty()) {
            Spacer(GlanceModifier.height(8.dp))
            Row(GlanceModifier.fillMaxWidth()) {
                s.days.forEach { CellView(it, GlanceModifier.defaultWeight()) }
            }
        }
    }
}

@Composable
private fun CellView(cell: WidgetSnapshot.Cell, modifier: GlanceModifier) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier) {
        Text(cell.label, maxLines = 1, style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 11.sp))
        Image(ImageProvider(cell.iconRes), null, GlanceModifier.size(24.dp))
        Text(cell.value, maxLines = 1, style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 12.sp, fontWeight = FontWeight.Medium))
        Text(cell.extra ?: " ", maxLines = 1, style = TextStyle(color = GlanceTheme.colors.primary, fontSize = 10.sp))
    }
}

// ---------------------------------------------------------------------------------------
// Comuni
// ---------------------------------------------------------------------------------------

/** Sfondo con angoli arrotondati e tap → apre l'app (via launch intent: il modulo non conosce MainActivity). */
@Composable
private fun WidgetFrame(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val launch: Intent? = context.packageManager.getLaunchIntentForPackage(context.packageName)
    var modifier = GlanceModifier
        .fillMaxSize()
        .background(GlanceTheme.colors.widgetBackground)
        .cornerRadius(20.dp)
        .padding(12.dp)
    if (launch != null) modifier = modifier.clickable(actionStartActivity(launch))
    Column(modifier = modifier, verticalAlignment = Alignment.CenterVertically) { content() }
}

@Composable
private fun Placeholder(state: WidgetContentState) {
    val context = LocalContext.current
    val text = when (state) {
        is WidgetContentState.NoData -> "${state.locationName}\n${context.getString(R.string.widget_no_data)}"
        else -> context.getString(R.string.widget_no_location)
    }
    Text(text, style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp))
}
