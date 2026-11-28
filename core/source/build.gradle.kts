// Fonti dati (Open-Meteo, RainViewer, MeteoAlarm, stazione personale...): Kotlin puro + Ktor.
// Essendo JVM-only, ogni fonte si testa con il MockEngine di Ktor e JSON registrati, senza emulatore.
plugins {
    alias(libs.plugins.nimbus.jvm.library)
}

dependencies {
    api(projects.core.model)
    api(libs.kotlinx.coroutines.core)
}
