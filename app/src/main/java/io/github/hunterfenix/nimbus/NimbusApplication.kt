package io.github.hunterfenix.nimbus

import android.app.Application
import io.github.hunterfenix.nimbus.di.appModule
import io.github.hunterfenix.nimbus.widget.ForecastRefreshWork
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin

class NimbusApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Koin costruisce il grafo delle dipendenze a runtime, in modo lazy: le `single`
        // vengono create al primo uso, quindi l'avvio non paga oggetti che non servono.
        startKoin {
            androidContext(this@NimbusApplication)
            modules(appModule)
        }
        // Aggiornamento orario per i widget (idempotente: nessun duplicato se già pianificato).
        ForecastRefreshWork.schedule(this)
    }
}
