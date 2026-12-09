package io.github.hunterfenix.nimbus

import android.app.Application
import android.content.Context
import io.github.hunterfenix.nimbus.core.ui.locale.AppLocales
import io.github.hunterfenix.nimbus.di.appModule
import io.github.hunterfenix.nimbus.widget.ForecastRefreshWork
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin
import io.github.hunterfenix.nimbus.core.data.alerts.BackgroundScheduler
import io.github.hunterfenix.nimbus.core.data.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class NimbusApplication : Application() {
    // Lingua scelta nell'app su Android < 13: vale anche per widget e notifiche, che usano
    // il Context dell'applicazione. Da Android 13 la applica il sistema.
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLocales.wrap(base))
    }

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
        // Controllo allerte: ripianificato all'avvio se l'utente l'ha attivato (KEEP: nessun duplicato).
        val koin = GlobalContext.get()
        koin.get<CoroutineScope>().launch {
            val settings = koin.get<SettingsRepository>()
            if (settings.alertNotifications.first()) koin.get<BackgroundScheduler>().setAlertChecks(true)
            if (settings.snowTracker.first()) koin.get<BackgroundScheduler>().setSnowChecks(true)
        }
    }
}
