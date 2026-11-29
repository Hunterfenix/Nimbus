package io.github.hunterfenix.nimbus.core.model

/** Tema scelto dall'utente. [System] = chiaro o scuro come il telefono. */
enum class ThemeMode { System, Light, Dark }

/**
 * Aspetto dell'app. [dynamicColor]: su Android 12+ i colori dell'interfaccia derivano dallo
 * sfondo del telefono; i grafici usano comunque la loro palette fissa.
 */
data class Appearance(
    val theme: ThemeMode = ThemeMode.System,
    val dynamicColor: Boolean = true,
)
