// Tema Material 3, icone meteo, formattazione e grafici disegnati in Canvas.
plugins {
    alias(libs.plugins.nimbus.android.library)
    alias(libs.plugins.nimbus.android.compose)
}

android {
    namespace = "io.github.hunterfenix.nimbus.core.ui"
}

dependencies {
    api(projects.core.model)
    implementation(projects.core.domain)
    api(libs.androidx.compose.ui)
    api(libs.androidx.compose.material3)
    api(libs.androidx.compose.material.icons.core)
    // Icone Material (Apache-2.0) per le schede informative; R8 toglie quelle non usate dalla release.
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.activity.compose) // richiesta dei permessi a runtime
}
