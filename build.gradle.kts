// Build radice: dichiara i plugin con `apply false`, così finiscono una sola volta nel
// classpath del build e tutti i moduli usano esattamente le stesse versioni.
// kotlin-jvm qui serve anche a fissare la versione di KGP usata dal Kotlin integrato in AGP 9.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.androidx.room) apply false
    alias(libs.plugins.roborazzi) apply false
}
