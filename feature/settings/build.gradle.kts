// Impostazioni: lingua, aspetto, posizione, notifiche, dispositivi collegati, informazioni.
plugins {
    alias(libs.plugins.nimbus.android.library)
    alias(libs.plugins.nimbus.android.compose)
    alias(libs.plugins.roborazzi)
}

android {
    namespace = "io.github.hunterfenix.nimbus.feature.settings"
    // Robolectric ha bisogno delle risorse Android "vere" nei test JVM.
    testOptions.unitTests.isIncludeAndroidResources = true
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
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.junit.rule)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
