// Fonti dati (Open-Meteo, RainViewer, MeteoAlarm, stazione personale...): Kotlin puro + Ktor.
// Essendo JVM-only, ogni fonte si testa con il MockEngine di Ktor e JSON registrati, senza emulatore.
plugins {
    alias(libs.plugins.nimbus.jvm.library)
    alias(libs.plugins.kotlin.serialization)
}

dependencies {
    api(projects.core.model)
    implementation(projects.core.domain) // AutoItaliaMerger
    api(libs.kotlinx.coroutines.core)
    api(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.ktor.client.mock)
    testImplementation(libs.kotlinx.coroutines.test)
}
