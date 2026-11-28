// Mappa radar a schermo intero (MapLibre Native + tile OpenStreetMap).
plugins {
    alias(libs.plugins.nimbus.android.library)
    alias(libs.plugins.nimbus.android.compose)
}

android {
    namespace = "io.github.hunterfenix.nimbus.feature.radar"
}

dependencies {
    implementation(projects.core.data)
    implementation(projects.core.ui)
    implementation(libs.maplibre.android)
    implementation(libs.androidx.core.ktx)
    implementation(libs.okhttp)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.koin.bom))
    implementation(libs.koin.androidx.compose)

    testImplementation(libs.kotlinx.coroutines.test)
}
