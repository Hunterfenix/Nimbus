import org.gradle.api.JavaVersion
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.kotlin.dsl.getByType

/** Accesso al version catalog `libs` dai convention plugin (che non hanno gli accessor generati). */
internal val Project.libs: VersionCatalog
    get() = extensions.getByType<VersionCatalogsExtension>().named("libs")

internal fun VersionCatalog.intVersion(alias: String): Int =
    findVersion(alias).get().requiredVersion.toInt()

internal fun VersionCatalog.lib(alias: String) = findLibrary(alias).get()

/**
 * Bytecode Java 17: è il livello che D8/R8 sanno abbassare per qualsiasi minSdk e che
 * AGP 9 richiede come minimo. Le API java.time sono native da API 26, quindi con
 * minSdk 26 non serve il "core library desugaring".
 */
internal val NIMBUS_JAVA_VERSION = JavaVersion.VERSION_17
