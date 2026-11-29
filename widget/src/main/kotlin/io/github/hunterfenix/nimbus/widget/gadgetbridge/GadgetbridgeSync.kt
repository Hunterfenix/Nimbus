package io.github.hunterfenix.nimbus.widget.gadgetbridge

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import io.github.hunterfenix.nimbus.core.data.export.WeatherExporter
import io.github.hunterfenix.nimbus.core.data.repository.AirQualityRepository
import io.github.hunterfenix.nimbus.core.data.repository.ForecastRepository
import io.github.hunterfenix.nimbus.core.data.repository.LocationRepository
import io.github.hunterfenix.nimbus.core.data.settings.SettingsRepository
import io.github.hunterfenix.nimbus.core.ui.weather.labelRes
import java.time.Clock
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import io.github.hunterfenix.nimbus.core.ui.R as UiR

/**
 * Invia il meteo di tutte le località a Gadgetbridge, che lo inoltra a orologi e braccialetti.
 *
 * Il canale è il broadcast `ACTION_GENERIC_WEATHER` che Gadgetbridge espone (receiver
 * esportato nel suo manifest, senza permessi): lo stesso usato da Breezy Weather e altre app.
 * È una comunicazione locale tra app sul telefono, nessun dato esce verso la rete.
 *
 * Il broadcast è **esplicito** (`setPackage`) verso ciascuna variante di Gadgetbridge
 * installata: da Android 8 i broadcast impliciti non svegliano i receiver dichiarati nel
 * manifest, e da Android 11 un'app vede solo i pacchetti elencati in `<queries>`.
 */
class GadgetbridgeSync(
    context: Context,
    private val locations: LocationRepository,
    private val forecasts: ForecastRepository,
    private val air: AirQualityRepository,
    private val settings: SettingsRepository,
    private val scope: CoroutineScope,
    private val clock: Clock,
) : WeatherExporter {
    private val context = context.applicationContext
    private var pending: Job? = null

    sealed interface Result {
        data class Sent(val locations: Int, val packages: List<String>) : Result
        data object NotInstalled : Result
        data object NoData : Result
        data object Disabled : Result
    }

    override fun isAvailable(): Boolean = installedPackages().isNotEmpty()

    override suspend fun sendNow(): Int = (send(force = true) as? Result.Sent)?.locations ?: 0

    /** Varianti di Gadgetbridge installate (stabile, nightly, Bangle.js…). */
    fun installedPackages(): List<String> = PACKAGES.filter { pkg ->
        try {
            context.packageManager.getPackageInfo(pkg, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    /**
     * Dopo un aggiornamento: il refresh periodico aggiorna le località una dopo l'altra,
     * quindi si aspetta qualche secondo e si invia una volta sola (l'orologio riceve un solo
     * pacchetto Bluetooth invece di uno per località).
     */
    fun schedule() {
        pending?.cancel()
        pending = scope.launch {
            delay(DEBOUNCE_MS)
            try {
                send()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Un problema con Gadgetbridge non deve far fallire il refresh delle previsioni.
            }
        }
    }

    suspend fun send(force: Boolean = false): Result {
        if (!force && !settings.gadgetbridge.first()) return Result.Disabled
        val packages = installedPackages()
        if (packages.isEmpty()) return Result.NotInstalled
        val now = clock.instant()
        // Ordine della lista località: la prima (di solito "La mia posizione") è la principale.
        val specs = locations.observeLocations().first().mapNotNull { loc ->
            val forecast = forecasts.observe(loc.id).first().forecast ?: return@mapNotNull null
            val name = loc.name.ifBlank { context.getString(UiR.string.my_location) }
            GadgetbridgeWeather.toWeatherSpec(
                loc, name, forecast, air.observe(loc.id).first(), now,
                conditionText = { context.getString(it.labelRes()) },
            )
        }
        if (specs.isEmpty()) return Result.NoData
        val primary = specs.first().toString()
        val secondary = JsonArray(specs.drop(1)).toString()
        packages.forEach { pkg ->
            context.sendBroadcast(
                Intent(ACTION_GENERIC_WEATHER)
                    .setPackage(pkg)
                    // Consegna anche se Gadgetbridge non è mai stato aperto dopo l'installazione.
                    .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                    .putExtra(EXTRA_WEATHER_JSON, primary)
                    .putExtra(EXTRA_WEATHER_SECONDARY_JSON, secondary),
            )
        }
        return Result.Sent(specs.size, packages)
    }

    companion object {
        const val ACTION_GENERIC_WEATHER = "nodomain.freeyourgadget.gadgetbridge.ACTION_GENERIC_WEATHER"

        // Gli extra JSON in chiaro sono supportati da tutte le versioni; "WeatherGz" (array
        // compresso) esiste solo nelle più recenti, e con poche località non serve.
        const val EXTRA_WEATHER_JSON = "WeatherJson"
        const val EXTRA_WEATHER_SECONDARY_JSON = "WeatherSecondaryJson"
        private const val DEBOUNCE_MS = 5_000L

        /** applicationId delle varianti (flavor × build type nel build.gradle.kts di Gadgetbridge). */
        val PACKAGES = listOf(
            "nodomain.freeyourgadget.gadgetbridge",
            "nodomain.freeyourgadget.gadgetbridge.nightly",
            "nodomain.freeyourgadget.gadgetbridge.nightly_nopebble",
            "com.espruino.gadgetbridge.banglejs",
            "com.espruino.gadgetbridge.banglejs.nightly",
            "com.espruino.gadgetbridge.banglejs.nightly_nopebble",
        )
    }
}
