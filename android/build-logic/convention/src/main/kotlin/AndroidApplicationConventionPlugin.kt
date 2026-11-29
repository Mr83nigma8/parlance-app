import com.android.build.api.dsl.ApplicationExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies

/** The Android app module: shared SDK levels, Java level, unit-test and lint settings. */
class AndroidApplicationConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            pluginManager.apply("com.android.application")
            extensions.configure<ApplicationExtension> {
                compileSdk {
                    version = release(ParlanceSdk.COMPILE) {
                        minorApiLevel = ParlanceSdk.COMPILE_MINOR
                    }
                }
                buildToolsVersion = ParlanceSdk.BUILD_TOOLS
                defaultConfig {
                    minSdk = ParlanceSdk.MIN
                    targetSdk = ParlanceSdk.TARGET
                    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
                }
                compileOptions {
                    sourceCompatibility = ParlanceSdk.JAVA
                    targetCompatibility = ParlanceSdk.JAVA
                }
                testOptions {
                    unitTests {
                        isIncludeAndroidResources = true
                    }
                }
                lint {
                    abortOnError = true
                }
            }
            dependencies {
                add("testImplementation", libs.findLibrary("junit").get())
            }
            configureTestLogging()
        }
    }
}
