import com.android.build.api.dsl.LibraryExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies

/** Moduli Android "libreria" (core:ui, core:data, feature:*). */
class AndroidLibraryConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("com.android.library")

        extensions.configure<LibraryExtension> {
            // DSL di AGP 9 per le API "minori" (Android 16+ ha un rilascio SDK a metà anno):
            // Compose 1.13 richiede di compilare contro almeno 37.1.
            compileSdk {
                version = release(libs.intVersion("compileSdk")) {
                    minorApiLevel = libs.intVersion("compileSdkMinor")
                }
            }
            defaultConfig {
                minSdk = libs.intVersion("minSdk")
                testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
                // Regole R8 che la libreria "esporta" verso l'app che la usa.
                consumerProguardFiles("consumer-rules.pro")
            }
            compileOptions {
                sourceCompatibility = NIMBUS_JAVA_VERSION
                targetCompatibility = NIMBUS_JAVA_VERSION
            }
            testOptions.unitTests.isReturnDefaultValues = true
        }

        dependencies {
            add("testImplementation", libs.lib("junit"))
            add("testImplementation", libs.lib("kotlin-test"))
        }
    }
}
