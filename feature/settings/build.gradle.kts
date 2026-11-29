// Impostazioni: lingua, aspetto, posizione, notifiche, dispositivi collegati, informazioni.
plugins {
    alias(libs.plugins.nimbus.android.library)
    alias(libs.plugins.nimbus.android.compose)
}

android {
    namespace = "io.github.hunterfenix.nimbus.feature.settings"
}

dependencies {
    implementation(projects.core.data)
    implementation(projects.core.ui)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.koin.bom))
    implementation(libs.koin.androidx.compose)

    testImplementation(libs.kotlinx.coroutines.test)
}
