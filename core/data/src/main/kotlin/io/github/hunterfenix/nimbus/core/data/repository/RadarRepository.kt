package io.github.hunterfenix.nimbus.core.data.repository

import io.github.hunterfenix.nimbus.core.model.RadarProvider
import io.github.hunterfenix.nimbus.core.model.RadarTimeline
import io.github.hunterfenix.nimbus.core.source.radar.RadarSource
import io.github.hunterfenix.nimbus.core.source.WeatherSourceException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Elenco dei fotogrammi radar per sorgente, in memoria con TTL di 5 minuti: i radar
 * producono un'immagine ogni 5-10 minuti, chiedere più spesso non darebbe nulla di nuovo.
 * Niente database: un radar di un'ora fa non serve offline.
 *
 * Mappa e widget chiedono la stessa lista: un Mutex per sorgente evita richieste doppie.
 */
class RadarRepository(
    private val sources: Map<RadarProvider, RadarSource>,
    private val clock: Clock,
    private val ttl: Duration = Duration.ofMinutes(5),
) {
    private val cache = ConcurrentHashMap<RadarProvider, Pair<RadarTimeline, Instant>>()
    private val locks = ConcurrentHashMap<RadarProvider, Mutex>()

    /** @throws WeatherSourceException se la sorgente non risponde e non c'è nulla in cache. */
    suspend fun timeline(provider: RadarProvider, force: Boolean = false): RadarTimeline =
        locks.getOrPut(provider) { Mutex() }.withLock {
            val cached = cache[provider]
            if (!force && cached != null && Duration.between(cached.second, clock.instant()) < ttl) return cached.first
            val source = sources[provider] ?: error("no source for $provider")
            try {
                source.timeline().also { cache[provider] = it to clock.instant() }
            } catch (e: WeatherSourceException) {
                cached?.first ?: throw e // meglio frame un po' vecchi che una mappa vuota
            }
        }
}
