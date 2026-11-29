package io.github.hunterfenix.nimbus.core.data.export

/**
 * Esportazione del meteo verso un'altra app del telefono (oggi: Gadgetbridge).
 * Interfaccia qui, implementazione Android nel modulo :widget: le schermate non dipendono
 * da come avviene l'invio (stessa inversione di dipendenza di BackgroundScheduler).
 */
interface WeatherExporter {
    /** L'app di destinazione è installata? */
    fun isAvailable(): Boolean

    /** Invia subito, anche se l'invio automatico è spento. Ritorna le località inviate (0 = niente da inviare). */
    suspend fun sendNow(): Int

    object None : WeatherExporter {
        override fun isAvailable() = false
        override suspend fun sendNow() = 0
    }
}
