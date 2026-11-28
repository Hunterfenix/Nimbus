plugins {
    alias(libs.plugins.nimbus.android.application)
    alias(libs.plugins.nimbus.android.compose)
    alias(libs.plugins.kotlin.serialization) // le route di Navigation 3 sono @Serializable
}

android {
    namespace = "io.github.hunterfenix.nimbus"

    defaultConfig {
        applicationId = "io.github.hunterfenix.nimbus"
        versionCode = 2
        versionName = "0.2.0"
    }

    buildTypes {
        debug {
            // Installabile accanto alla release: due icone, dati separati.
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            // R8: rimuove codice inutilizzato (shrink), rinomina (obfuscate) e ottimizza;
            // shrinkResources poi elimina le risorse non più referenziate.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // La firma della release arriva nella milestone 9 (keystore fuori dal repository).
        }
    }

    // Un APK per architettura: oggi non ci sono librerie native, ma MapLibre (milestone 4)
    // porta ~4-8 MB di .so per ABI. Il Pixel 8 Pro usa arm64-v8a.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = true
        }
    }

    // F-Droid: niente blob "dependency metadata" cifrato con chiave Google dentro l'APK.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    // Genera res/xml/locale_config dalle cartelle values-*: abilita la scelta della lingua
    // per singola app (Impostazioni di sistema > App > Nimbus > Lingua, Android 13+).
    androidResources {
        generateLocaleConfig = true
        // Tiene solo le traduzioni che supportiamo: le librerie AndroidX ne portano ~80.
        localeFilters += setOf("en", "it")
    }

    buildFeatures {
        buildConfig = true
    }

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/*.kotlin_module", "DebugProbesKt.bin")
    }
}

dependencies {
    implementation(projects.core.domain)
    implementation(projects.core.source)
    implementation(projects.core.data)
    implementation(projects.core.ui)
    implementation(projects.feature.forecast)
    implementation(projects.feature.locations)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.kotlinx.serialization.json)

    implementation(platform(libs.koin.bom))
    implementation(libs.koin.android)
    implementation(libs.koin.androidx.compose)

    testImplementation(platform(libs.koin.bom))
    testImplementation(libs.koin.test.junit4)
}
