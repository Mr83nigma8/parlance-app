import org.gradle.api.JavaVersion
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.withType

/** Android SDK and Java levels shared by every module. Versions of libraries live in the catalog. */
internal object ParlanceSdk {
    /** Android 17. */
    const val COMPILE = 37

    /** Android 17 QPR2 (SDK 37.2). Minor SDK updates add APIs but no behavior changes. */
    const val COMPILE_MINOR = 2

    /** Android 10: RoleManager's assistant role, which X Assist uses. */
    const val MIN = 29

    /** Minor SDK versions can't be targets, so the target stays at 37. */
    const val TARGET = 37

    const val BUILD_TOOLS = "37.0.0"

    /** Language level the app's code compiles to. */
    val JAVA = JavaVersion.VERSION_17
}

internal val Project.libs: VersionCatalog
    get() = extensions.getByType<VersionCatalogsExtension>().named("libs")

/**
 * Lists every test result in the build log, so CI shows exactly what ran, and lets
 * Robolectric's native runtime load without the JDK's restricted-method warnings.
 */
internal fun Project.configureTestLogging() {
    tasks.withType<Test>().configureEach {
        jvmArgs("--enable-native-access=ALL-UNNAMED")
        testLogging {
            events("passed", "skipped", "failed")
        }
    }
}
