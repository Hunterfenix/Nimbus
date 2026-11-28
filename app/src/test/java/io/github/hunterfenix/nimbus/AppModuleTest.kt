package io.github.hunterfenix.nimbus

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.lifecycle.SavedStateHandle
import io.github.hunterfenix.nimbus.di.appModule
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.HttpClientEngine
import kotlinx.coroutines.CoroutineDispatcher
import org.junit.Test
import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.test.verify.verify

/**
 * Verifica statica del grafo Koin: controlla che ogni costruttore registrato trovi
 * le proprie dipendenze. Compensa il punto debole di Koin rispetto a Hilt (che lo
 * verifica a compile time) senza annotation processing.
 */
class AppModuleTest {
    @OptIn(KoinExperimentalAPI::class)
    @Test
    fun `koin graph is complete`() {
        appModule.verify(
            // Tipi forniti dall'esterno (Android, parametri a runtime, factory di Ktor,
            // parametri con valore di default): Koin non deve cercarli nel grafo.
            extraTypes = listOf(
                Context::class, SavedStateHandle::class, Long::class, Function0::class,
                HttpClient::class, HttpClientEngine::class, HttpClientConfig::class, CoroutineDispatcher::class,
                DataStore::class,
            ),
        )
    }
}
