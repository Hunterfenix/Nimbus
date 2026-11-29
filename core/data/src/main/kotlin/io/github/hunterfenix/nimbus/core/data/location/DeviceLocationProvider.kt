package io.github.hunterfenix.nimbus.core.data.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import android.os.CancellationSignal
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/** Astrazione sulla posizione del telefono: i test usano un'implementazione finta. */
interface DeviceLocationProvider {
    fun hasPermission(): Boolean
    fun hasPrecisePermission(): Boolean
    fun isLocationEnabled(): Boolean

    /** null = nessuna posizione ottenibile ora (provider spenti, al chiuso senza rete, timeout). */
    suspend fun currentLocation(): GeoPoint?
}

/**
 * Implementazione con il [LocationManager] di AOSP: niente Google Play Services, quindi
 * funziona anche su dispositivi senza servizi Google (AOSP, LineageOS, GrapheneOS, /e/OS…).
 * Strategia, dalla più economica alla più costosa:
 *  1. ultima posizione nota di qualunque provider, se recente (< 10 min): istantanea, zero batteria;
 *  2. un fix nuovo, provando fused → network → gps con un timeout ciascuno;
 *  3. ultima posizione nota "vecchia" (< 6 h) come ripiego, meglio di niente per il meteo.
 *
 * Con il solo permesso COARSE Android stesso restituisce posizioni sfumate (~2-3 km) e
 * `getProviders(true)` elenca solo i provider consentiti: la logica non cambia.
 */
class AndroidDeviceLocationProvider(context: Context) : DeviceLocationProvider {
    private val context = context.applicationContext
    private val manager = this.context.getSystemService(LocationManager::class.java)
    private val executor = Executors.newSingleThreadExecutor()

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    override fun hasPermission() =
        granted(Manifest.permission.ACCESS_COARSE_LOCATION) || granted(Manifest.permission.ACCESS_FINE_LOCATION)

    override fun hasPrecisePermission() = granted(Manifest.permission.ACCESS_FINE_LOCATION)

    override fun isLocationEnabled() = manager != null && LocationManagerCompat.isLocationEnabled(manager)

    @SuppressLint("MissingPermission") // verificato da hasPermission()
    override suspend fun currentLocation(): GeoPoint? {
        val lm = manager ?: return null
        if (!hasPermission()) return null
        val providers = try {
            lm.getProviders(true)
        } catch (_: SecurityException) {
            return null
        }

        val known = providers.mapNotNull { p ->
            try { lm.getLastKnownLocation(p) } catch (_: SecurityException) { null }
        }
        known.filter { ageMillis(it) < FRESH_MS }.minByOrNull { it.accuracy }?.let { return it.toPoint() }

        val order = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.GPS_PROVIDER)
        }.filter { it in providers }

        for (provider in order) {
            val timeout = if (provider == LocationManager.GPS_PROVIDER) GPS_TIMEOUT_MS else OTHER_TIMEOUT_MS
            val fix = withTimeoutOrNull(timeout) { requestSingle(lm, provider) }
            if (fix != null) return fix.toPoint()
        }

        return known.filter { ageMillis(it) < STALE_MS }.maxByOrNull { it.elapsedRealtimeNanos }?.toPoint()
    }

    @SuppressLint("MissingPermission")
    private suspend fun requestSingle(lm: LocationManager, provider: String): Location? =
        suspendCancellableCoroutine { cont ->
            val cancel = CancellationSignal()
            // Se la coroutine viene cancellata (timeout), si annulla anche la richiesta al sistema:
            // il GPS si spegne subito invece di restare acceso a consumare batteria.
            cont.invokeOnCancellation { cancel.cancel() }
            try {
                LocationManagerCompat.getCurrentLocation(lm, provider, cancel, executor) { location ->
                    if (cont.isActive) cont.resume(location)
                }
            } catch (_: SecurityException) {
                if (cont.isActive) cont.resume(null)
            } catch (_: IllegalArgumentException) { // provider sparito nel frattempo
                if (cont.isActive) cont.resume(null)
            }
        }

    private fun ageMillis(l: Location) = (SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos) / 1_000_000

    private fun Location.toPoint() = GeoPoint(latitude, longitude)

    private companion object {
        const val FRESH_MS = 10 * 60 * 1000L
        const val STALE_MS = 6 * 60 * 60 * 1000L
        const val OTHER_TIMEOUT_MS = 15_000L
        const val GPS_TIMEOUT_MS = 30_000L
    }
}
