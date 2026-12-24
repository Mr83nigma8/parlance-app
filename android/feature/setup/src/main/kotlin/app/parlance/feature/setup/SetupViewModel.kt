package app.parlance.feature.setup

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.parlance.core.onboarding.*
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The coordinator supplies presence flags only. Never expose a key, person, or keyboard ID. */
interface SetupStatus {
    suspend fun hasGeminiKey(): Boolean
    suspend fun hasMainKeyboard(): Boolean
    suspend fun hasPerson(): Boolean
}

internal class Readiness(
    val capabilities: DeviceCapabilities = DeviceCapabilities(),
    val notifications: Boolean? = null,
    val unavailable: Set<OnboardingStep> = emptySet(),
)

internal suspend fun readReadiness(context: Context, status: SetupStatus): Readiness = withContext(Dispatchers.IO) {
    val unknown = mutableSetOf<OnboardingStep>()
    suspend fun read(step: OnboardingStep, check: suspend () -> Boolean) =
        available(check) ?: false.also { unknown.add(step) }

    val capabilities = DeviceCapabilities(
        hasGeminiKey = read(OnboardingStep.GEMINI_KEY) { status.hasGeminiKey() },
        canDrawOverlays = read(OnboardingStep.ASSIST_BUBBLE) { Settings.canDrawOverlays(context) },
        accessibilityEnabled = read(OnboardingStep.ASSIST_BUBBLE) {
            checkNotNull(context.getSystemService(AccessibilityManager::class.java))
                .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                .any { it.resolveInfo.serviceInfo.packageName == context.packageName }
        },
        keyboardEnabled = read(OnboardingStep.PARLANCE_KEYBOARD) {
            checkNotNull(context.getSystemService(InputMethodManager::class.java))
                .enabledInputMethodList.any { it.packageName == context.packageName }
        },
        hasMainKeyboard = read(OnboardingStep.PARLANCE_KEYBOARD) { status.hasMainKeyboard() },
        peopleCount = if (read(OnboardingStep.FIRST_PERSON) { status.hasPerson() }) 1 else 0,
        // Parlance is distributed directly as an APK.
        isSideloaded = true,
        androidApiLevel = Build.VERSION.SDK_INT,
    )
    Readiness(
        capabilities,
        available { checkNotNull(context.getSystemService(NotificationManager::class.java)).areNotificationsEnabled() },
        unknown,
    )
}

private suspend fun <T> available(block: suspend () -> T): T? = try {
    block()
} catch (cancel: CancellationException) {
    throw cancel
} catch (_: Exception) {
    null
} catch (_: LinkageError) {
    null
}

@HiltViewModel
internal class SetupViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val store: SetupStore,
) : ViewModel() {
    var readiness by mutableStateOf<Readiness?>(null)
        private set
    var prefs by mutableStateOf(OnboardingPrefs())
        private set
    var temporary by mutableStateOf(false)
        private set
    private val gate = Mutex()

    fun refresh(status: SetupStatus) {
        viewModelScope.launch {
            gate.withLock {
                val live = readReadiness(context, status)
                save { OnboardingEngine.reconcile(live.capabilities, it) }
                readiness = live
            }
        }
    }

    fun toggle(step: OnboardingStep) {
        viewModelScope.launch {
            gate.withLock {
                save {
                    if (step in it.skippedSteps) OnboardingEngine.resume(it, step)
                    else OnboardingEngine.skip(it, step)
                }
            }
        }
    }

    private suspend fun save(change: (OnboardingPrefs) -> OnboardingPrefs) {
        // If decryption failed, keep this screen usable without touching the existing file.
        val updated = if (temporary) null else available { store.update(change) }
        temporary = updated == null
        prefs = updated ?: change(prefs)
    }
}
