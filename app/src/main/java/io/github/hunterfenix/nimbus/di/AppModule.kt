package io.github.hunterfenix.nimbus.di

import io.github.hunterfenix.nimbus.skeleton.SkeletonViewModel
import java.time.Clock
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

/**
 * Grafo DI dell'app. Ogni milestone aggiungerà qui (o in moduli Koin per layer) le fonti,
 * i repository e i ViewModel. `AppModuleTest` verifica il grafo sulla JVM, così una
 * dipendenza mancante fa fallire i test invece di far crashare l'app all'avvio.
 */
val appModule = module {
    // Un Clock iniettato rende testabili TTL di cache e "aggiornato alle" (nei test: Clock.fixed).
    single<Clock> { Clock.systemDefaultZone() }
    viewModelOf(::SkeletonViewModel)
}
