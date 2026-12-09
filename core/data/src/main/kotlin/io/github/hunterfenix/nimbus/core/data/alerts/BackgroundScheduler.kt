package io.github.hunterfenix.nimbus.core.data.alerts

/**
 * Pianificazione dei lavori in background, implementata dove vive WorkManager (modulo widget).
 * Le schermate la usano senza dipendere da quel modulo.
 */
interface BackgroundScheduler {
    fun setAlertChecks(enabled: Boolean)

    /** Snow tracker: controllo ogni 15 minuti (il minimo di WorkManager). */
    fun setSnowChecks(enabled: Boolean)
}
