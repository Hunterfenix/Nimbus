package io.github.hunterfenix.nimbus.skeleton

import androidx.lifecycle.ViewModel
import io.github.hunterfenix.nimbus.core.domain.location.CoordinateObfuscator
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import java.time.Clock
import java.time.Instant
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * ViewModel della schermata provvisoria di milestone 1: serve solo a dimostrare che
 * l'intera catena (Koin → ViewModel → StateFlow → Compose, modulo di dominio JVM) funziona.
 * Verrà sostituito dalla schermata previsioni nella milestone 2.
 */
class SkeletonViewModel(clock: Clock) : ViewModel() {

    data class UiState(
        val exact: GeoPoint,
        val sent: GeoPoint,
        val offsetKm: Double,
        val cellKm: Double,
        val startedAt: Instant,
    )

    private val _state = MutableStateFlow(compute(clock))
    val state: StateFlow<UiState> = _state.asStateFlow()

    private fun compute(clock: Clock): UiState {
        val exact = CoordinateObfuscator.precise(GeoPoint(41.9990, 12.7230))
        val sent = CoordinateObfuscator.approximate(exact)
        return UiState(exact, sent, distanceKm(exact, sent), CoordinateObfuscator.DEFAULT_CELL_KM, clock.instant())
    }

    private fun distanceKm(a: GeoPoint, b: GeoPoint): Double {
        val dLat = (b.latitude - a.latitude) * PI / 180
        val dLon = (b.longitude - a.longitude) * PI / 180
        val h = sin(dLat / 2).let { it * it } +
            cos(a.latitude * PI / 180) * cos(b.latitude * PI / 180) * sin(dLon / 2).let { it * it }
        return 2 * 6371.0088 * asin(sqrt(h))
    }
}
