import com.android.build.api.variant.FilterConfiguration
import java.util.Properties

plugins {
    alias(libs.plugins.nimbus.android.application)
    alias(libs.plugins.nimbus.android.compose)
    alias(libs.plugins.kotlin.serialization) // le route di Navigation 3 sono @Serializable
}

/** Versione mostrata all'utente; usata anche nel nome degli APK. */
val appVersionName = "0.7.1"

/**
 * Firma della release, fuori dal repository. In ordine di priorità:
 *  1. variabili d'ambiente NIMBUS_KEYSTORE_FILE, NIMBUS_KEYSTORE_PASSWORD, NIMBUS_KEY_ALIAS,
 *     NIMBUS_KEY_PASSWORD (CI);
 *  2. file `keystore.properties` nella radice del progetto (storeFile, storePassword,
 *     keyAlias, keyPassword), ignorato da git.
 * Senza nessuno dei due la release si firma con la chiave di debug locale, solo per provarla.
 * Dettagli in docs/BUILDING.md.
 */
val releaseSigning: Map<String, String>? = run {
    val env = mapOf(
        "storeFile" to "NIMBUS_KEYSTORE_FILE",
        "storePassword" to "NIMBUS_KEYSTORE_PASSWORD",
        "keyAlias" to "NIMBUS_KEY_ALIAS",
        "keyPassword" to "NIMBUS_KEY_PASSWORD",
    ).mapValues { (_, name) -> providers.environmentVariable(name).orNull }
    if (env.values.all { !it.isNullOrBlank() }) return@run env.mapValues { it.value!! }

    val file = rootProject.file("keystore.properties")
    if (!file.isFile) return@run null
    val props = Properties().apply { file.inputStream().use(::load) }
    listOf("storeFile", "storePassword", "keyAlias", "keyPassword")
        .associateWith { props.getProperty(it).orEmpty() }
        .takeIf { m -> m.values.all { it.isNotBlank() } }
        ?: error("keystore.properties must define storeFile, storePassword, keyAlias and keyPassword")
}

android {
    namespace = "io.github.hunterfenix.nimbus"

    defaultConfig {
        applicationId = "io.github.hunterfenix.nimbus"
        versionCode = 12
        versionName = appVersionName
    }

    signingConfigs {
        releaseSigning?.let { cfg ->
            create("release") {
                storeFile = rootProject.file(cfg.getValue("storeFile"))
                storePassword = cfg.getValue("storePassword")
                keyAlias = cfg.getValue("keyAlias")
                keyPassword = cfg.getValue("keyPassword")
            }
        }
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
            // Chiave di release se configurata, altrimenti quella di debug della macchina che
            // compila (~/.android/debug.keystore): installabile per provarla, non distribuibile.
            // Un APK firmato con un'altra chiave non si aggiorna sopra (va disinstallato prima).
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    // Un APK per architettura: MapLibre porta ~4-8 MB di librerie native per ABI.
    // arm64-v8a: quasi tutti i telefoni recenti; armeabi-v7a: telefoni a 32 bit;
    // x86_64: emulatori e Chromebook. L'APK universale contiene tutte le ABI e va su qualunque
    // dispositivo (è quello da scegliere se non si conosce l'architettura).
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

// Nomi degli APK: nimbus-<versione>-<abi|universal>[-debug].apk invece di app-<abi>-<tipo>.apk,
// così un file scaricato dice da solo di che app, versione e architettura si tratta.
androidComponents {
    onVariants { variant ->
        val debugSuffix = if (variant.buildType == "debug") "-debug" else ""
        variant.outputs.forEach { output ->
            val abi = output.filters.firstOrNull { it.filterType == FilterConfiguration.FilterType.ABI }?.identifier ?: "universal"
            output.outputFileName.set("nimbus-$appVersionName-$abi$debugSuffix.apk")
        }
    }
}

dependencies {
    implementation(projects.core.domain)
    implementation(projects.core.source)
    implementation(projects.core.data)
    implementation(projects.core.ui)
    implementation(projects.feature.forecast)
    implementation(projects.feature.locations)
    implementation(projects.widget)
    implementation(projects.feature.radar)
    implementation(projects.feature.activities)
    implementation(projects.feature.settings)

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
    testImplementation(libs.androidx.datastore.preferences)
}
