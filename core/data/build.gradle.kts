// Persistenza (Room) e repository: unica fonte di verità per la UI, i widget e i worker.
plugins {
    alias(libs.plugins.nimbus.android.library)
    alias(libs.plugins.ksp)
    alias(libs.plugins.androidx.room)
}

android {
    namespace = "io.github.hunterfenix.nimbus.core.data"
}

room {
    // Lo schema di ogni versione del DB viene salvato in JSON e versionato in git:
    // serve a scrivere (e testare) le migrazioni quando lo schema cambia.
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    api(projects.core.source)
    api(projects.core.domain)
    api(libs.androidx.room.runtime) // api: NimbusDatabase (pubblico) estende RoomDatabase
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.serialization.json) // lettura dei confini regionali (asset)
    implementation(libs.androidx.core.ktx) // LocationManagerCompat

    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.ktor.client.mock)
    testImplementation(libs.androidx.datastore.preferences)
}
