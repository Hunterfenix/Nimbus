package io.github.hunterfenix.nimbus.core.ui.locale

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import io.github.hunterfenix.nimbus.core.ui.R
import java.util.Locale

/** Lingua scelta dall'utente. [System] = segue le lingue del telefono. */
enum class AppLanguage(val tag: String?) {
    System(null),
    English("en"),
    Italian("it"),
    ;

    companion object {
        fun fromTag(tag: String?): AppLanguage =
            entries.firstOrNull { it.tag != null && tag != null && Locale.forLanguageTag(tag).language == it.tag } ?: System
    }
}

/**
 * Lingua dell'app, con il comportamento atteso da un'app multilingue:
 *
 *  - di default segue le lingue del telefono. Android sceglie la prima lingua dell'elenco di
 *    sistema per cui l'app ha una traduzione (es. "Français, Italiano" → italiano) e altrimenti
 *    usa l'inglese (`values/`);
 *  - l'utente può forzare una lingua solo per Nimbus. Da Android 13 si usa la lingua per app
 *    del sistema ([LocaleManager]): la scelta è la stessa che compare in Impostazioni → App →
 *    Nimbus → Lingua e Android la applica a tutta l'app, widget e notifiche compresi.
 *    Prima di Android 13 la scelta è salvata qui e applicata con [wrap];
 *  - date, numeri, nomi delle località cercate e testo delle allerte usano la lingua
 *    effettivamente mostrata ([resolve]), non semplicemente la prima del telefono: con il
 *    telefono in francese l'app è in inglese e anche i formati sono inglesi.
 */
object AppLocales {
    private const val PREFS = "app_locale"
    private const val KEY_LANGUAGE = "language"

    /** Lingua scelta nell'app (o [AppLanguage.System]). */
    fun selected(context: Context): AppLanguage =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val locales = context.getSystemService(LocaleManager::class.java).applicationLocales
            if (locales.isEmpty) AppLanguage.System else AppLanguage.fromTag(locales[0].toLanguageTag())
        } else {
            AppLanguage.fromTag(prefs(context).getString(KEY_LANGUAGE, null))
        }

    /**
     * Imposta la lingua. Da Android 13 il sistema ricrea da solo le Activity; prima serve
     * ricreare l'Activity corrente (lo fa il chiamante), e widget e notifiche si allineano
     * al riavvio successivo dell'app.
     */
    fun select(context: Context, language: AppLanguage) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.getSystemService(LocaleManager::class.java).applicationLocales =
                language.tag?.let { LocaleList.forLanguageTags(it) } ?: LocaleList.getEmptyLocaleList()
        } else {
            prefs(context).edit().apply {
                if (language.tag == null) remove(KEY_LANGUAGE) else putString(KEY_LANGUAGE, language.tag)
            }.apply()
        }
    }

    /** true se cambiare lingua richiede di ricreare l'Activity a mano (Android < 13). */
    val needsManualRecreate: Boolean get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU

    /**
     * Prima di Android 13: restituisce un Context con la lingua scelta nell'app, da usare in
     * `attachBaseContext` di Application e Activity. Da Android 13 (o con "lingua di sistema")
     * restituisce [base] invariato.
     */
    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return base
        val tag = AppLanguage.fromTag(prefs(base).getString(KEY_LANGUAGE, null)).tag ?: return base
        val system = base.resources.configuration.locales
        // La lingua scelta va in testa; si tiene la regione del telefono se coincide
        // (es. en-GB: orari a 24 h), e le altre lingue restano come ripiego.
        val chosen = (0 until system.size()).map { system[it] }.firstOrNull { it.language == tag } ?: Locale.forLanguageTag(tag)
        val others = (0 until system.size()).map { system[it] }.filterNot { it.language == tag }
        val config = Configuration(base.resources.configuration).apply {
            setLocales(LocaleList(*(listOf(chosen) + others).toTypedArray()))
        }
        return base.createConfigurationContext(config)
    }

    /**
     * Locale della lingua effettivamente mostrata. La lingua della traduzione si legge da una
     * risorsa ([R.string.app_language_tag]), che Android risolve con lo stesso algoritmo di
     * tutte le altre; tra le lingue del telefono si cerca poi quella corrispondente, per
     * tenerne la regione (formati di data e ora).
     */
    fun resolve(resources: Resources): Locale {
        val tag = resources.getString(R.string.app_language_tag)
        val locales = resources.configuration.locales
        return (0 until locales.size()).map { locales[it] }.firstOrNull { it.language == tag } ?: Locale.forLanguageTag(tag)
    }

    // In Application.attachBaseContext l'applicationContext non esiste ancora: si usa il Context dato.
    private fun prefs(context: Context) = (context.applicationContext ?: context).getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/** [AppLocales.resolve] per la UI Compose: si aggiorna quando cambia la configurazione. */
@Composable
fun rememberAppLocale(): Locale {
    val resources = LocalContext.current.resources
    val configuration = LocalConfiguration.current
    return remember(configuration, resources) { AppLocales.resolve(resources) }
}
