package io.github.hunterfenix.nimbus

import androidx.lifecycle.SavedStateHandle
import io.github.hunterfenix.nimbus.di.appModule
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
        appModule.verify(extraTypes = listOf(SavedStateHandle::class))
    }
}
