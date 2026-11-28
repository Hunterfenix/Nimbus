package io.github.hunterfenix.nimbus.core.domain.refresh

import java.time.Duration
import java.time.Instant
import kotlin.math.min

/**
 * Decide SE scaricare una previsione, così da rispettare i limiti dell'API pubblica
 * di Open-Meteo (non commerciale: 600/min, 5000/h, 10000/giorno per IP) e la batteria.
 *
 * - Dato fresco (< [ttl]) → non si scarica: app, widget e worker leggono la stessa cache.
 * - Refresh forzato (pull-to-refresh) → consentito, ma non più di uno ogni [minForcedInterval].
 * - Dopo un errore → backoff esponenziale: 30 s, 1 min, 2 min, … fino a [maxBackoff].
 * - Dopo un 429 (limite superato) → pausa lunga [rateLimitCooldown], anche se forzato:
 *   insistere peggiora solo le cose, e con quote giornaliere non serve a nulla.
 */
class RefreshPolicy(
    val ttl: Duration = Duration.ofMinutes(30),
    val minForcedInterval: Duration = Duration.ofSeconds(60),
    val baseBackoff: Duration = Duration.ofSeconds(30),
    val maxBackoff: Duration = Duration.ofMinutes(15),
    val rateLimitCooldown: Duration = Duration.ofMinutes(30),
) {
    data class FailureState(
        val consecutiveFailures: Int,
        val lastFailureAt: Instant,
        val rateLimited: Boolean,
    )

    sealed interface Decision {
        data object Fetch : Decision
        data class Skip(val reason: Reason, val retryAt: Instant?) : Decision
    }

    enum class Reason { Fresh, TooSoon, BackingOff, RateLimited }

    fun decide(now: Instant, lastSuccessAt: Instant?, failure: FailureState?, force: Boolean): Decision {
        // 1. Rate limit: rispettato sempre.
        if (failure != null && failure.rateLimited) {
            val until = failure.lastFailureAt + rateLimitCooldown
            if (now < until) return Decision.Skip(Reason.RateLimited, until)
        }
        // 2. Backoff dopo errori di rete/server (il forzato lo salta: l'utente sta guardando).
        if (failure != null && !failure.rateLimited && !force) {
            val until = failure.lastFailureAt + backoff(failure.consecutiveFailures)
            if (now < until) return Decision.Skip(Reason.BackingOff, until)
        }
        if (lastSuccessAt == null) return Decision.Fetch

        val age = Duration.between(lastSuccessAt, now)
        return when {
            force && age >= minForcedInterval -> Decision.Fetch
            force -> Decision.Skip(Reason.TooSoon, lastSuccessAt + minForcedInterval)
            age >= ttl -> Decision.Fetch
            else -> Decision.Skip(Reason.Fresh, lastSuccessAt + ttl)
        }
    }

    /** 30 s · 2^(n-1), tetto [maxBackoff]. Lo shift è limitato per non andare in overflow. */
    fun backoff(consecutiveFailures: Int): Duration {
        if (consecutiveFailures <= 0) return Duration.ZERO
        val factor = 1L shl min(consecutiveFailures - 1, 20)
        val millis = baseBackoff.toMillis() * factor
        return Duration.ofMillis(min(millis, maxBackoff.toMillis()))
    }
}
