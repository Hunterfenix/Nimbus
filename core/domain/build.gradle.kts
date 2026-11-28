// Logica di dominio pura: unione modelli, affidabilità ensemble, privacy delle coordinate, profili.
plugins {
    alias(libs.plugins.nimbus.jvm.library)
}

dependencies {
    api(projects.core.model)
}
