// Tema Material 3, componenti condivisi e (dalla milestone 2) i grafici disegnati in Canvas.
plugins {
    alias(libs.plugins.nimbus.android.library)
    alias(libs.plugins.nimbus.android.compose)
}

android {
    namespace = "io.github.hunterfenix.nimbus.core.ui"
}

dependencies {
    api(libs.androidx.compose.ui)
    api(libs.androidx.compose.material3)
}
