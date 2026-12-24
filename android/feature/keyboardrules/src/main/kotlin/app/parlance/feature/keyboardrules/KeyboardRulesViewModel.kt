package app.parlance.feature.keyboardrules

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.parlance.core.keyboardprefs.AppKeyboardMode
import app.parlance.core.keyboardprefs.FieldPolicyInput
import app.parlance.core.keyboardprefs.KeyboardDecision
import app.parlance.core.keyboardprefs.KeyboardPolicyEngine
import app.parlance.core.keyboardprefs.KeyboardPolicyRules
import app.parlance.feature.keyboardrules.di.KeyboardRulesClock
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.launch

/** Preset pause durations offered for an app. */
internal enum class PauseDurationOption(val durationMillis: Long) {
    ONE_HOUR(60L * 60L * 1000L),
    EIGHT_HOURS(8L * 60L * 60L * 1000L),
    TWENTY_FOUR_HOURS(24L * 60L * 60L * 1000L),
}

/** Non-sensitive transient notices shown on the Keyboard rules screen. */
internal enum class KeyboardRulesNotice {
    RULE_SAVED,
    RULE_CAP_REACHED,
    RESET_DONE,
    SAVE_FAILED,
    RESET_FAILED,
}

/**
 * Holds launcher apps, search text, selected app, and per-app [KeyboardPolicyRules] in memory
 * across configuration changes and folding. Personal/package info never enters SavedStateHandle,
 * logs, or [toString].
 */
@HiltViewModel
internal class KeyboardRulesViewModel @Inject constructor(
    private val repository: KeyboardRulesRepository,
    private val appLister: InstalledAppLister,
    private val clock: KeyboardRulesClock,
) : ViewModel() {

    var loaded: Boolean by mutableStateOf(false)
        private set

    var busy: Boolean by mutableStateOf(false)
        private set

    var storageUnreadable: Boolean by mutableStateOf(false)
        private set

    var apps: List<InstalledAppInfo> by mutableStateOf(emptyList())
        private set

    var rules: KeyboardPolicyRules by mutableStateOf(KeyboardPolicyRules.EMPTY)
        private set

    var searchQuery: String by mutableStateOf("")
        private set

    var selectedPackageName: String? by mutableStateOf(null)
        private set

    var confirmReset: Boolean by mutableStateOf(false)
        private set

    var notice: KeyboardRulesNotice? by mutableStateOf(null)
        private set

    val filteredApps: List<InstalledAppInfo>
        get() {
            val q = searchQuery.trim().lowercase()
            if (q.isEmpty()) return apps
            return apps.filter {
                it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q)
            }
        }

    val selectedApp: InstalledAppInfo?
        get() = selectedPackageName?.let { pkg -> apps.firstOrNull { it.packageName == pkg } }
            ?: filteredApps.firstOrNull()

    init {
        loadInitial()
    }

    private fun loadInitial() {
        viewModelScope.launch {
            busy = true
            val loadedRules = try {
                repository.load()
            } catch (_: LinkageError) {
                null
            } catch (_: Exception) {
                null
            }
            if (loadedRules == null) {
                storageUnreadable = true
                rules = KeyboardPolicyRules.EMPTY
            } else {
                storageUnreadable = false
                rules = loadedRules
            }

            apps = try {
                appLister.listLauncherApps()
            } catch (_: LinkageError) {
                emptyList()
            } catch (_: Exception) {
                emptyList()
            }
            selectedPackageName = apps.firstOrNull()?.packageName
            loaded = true
            busy = false
        }
    }

    fun dismissNotice() {
        notice = null
    }

    fun onSearchQueryChange(query: String) {
        searchQuery = query
    }

    fun selectApp(packageName: String) {
        if (apps.any { it.packageName == packageName }) {
            selectedPackageName = packageName
        }
    }

    fun decisionFor(packageName: String): KeyboardDecision =
        KeyboardPolicyEngine.evaluate(
            packageName = packageName,
            field = FieldPolicyInput(),
            rules = rules,
            nowEpochMillis = clock.nowEpochMillis(),
        )

    fun customModeFor(packageName: String): AppKeyboardMode? =
        rules.ruleFor(packageName)?.mode

    fun setAppMode(packageName: String, mode: AppKeyboardMode) {
        if (storageUnreadable || busy) return
        val next = try {
            rules.setRule(packageName, mode)
        } catch (_: IllegalStateException) {
            notice = KeyboardRulesNotice.RULE_CAP_REACHED
            return
        } catch (_: IllegalArgumentException) {
            notice = KeyboardRulesNotice.SAVE_FAILED
            return
        }
        persist(next)
    }

    fun pauseApp(packageName: String, option: PauseDurationOption) {
        if (storageUnreadable || busy) return
        val next = try {
            rules.pauseFor(packageName, clock.nowEpochMillis(), option.durationMillis)
        } catch (_: IllegalStateException) {
            notice = KeyboardRulesNotice.RULE_CAP_REACHED
            return
        } catch (_: IllegalArgumentException) {
            notice = KeyboardRulesNotice.SAVE_FAILED
            return
        }
        persist(next)
    }

    fun resetAppToDefault(packageName: String) {
        if (storageUnreadable || busy) return
        val next = try {
            rules.removeRule(packageName)
        } catch (_: IllegalArgumentException) {
            return
        }
        persist(next)
    }

    fun requestResetAll() {
        confirmReset = true
    }

    fun dismissResetAll() {
        confirmReset = false
    }

    fun confirmResetAll() {
        if (busy) return
        confirmReset = false
        viewModelScope.launch {
            busy = true
            val ok = try {
                repository.deleteAll()
            } catch (_: LinkageError) {
                false
            } catch (_: Exception) {
                false
            }
            if (ok) {
                storageUnreadable = false
                rules = KeyboardPolicyRules.EMPTY
                notice = KeyboardRulesNotice.RESET_DONE
            } else {
                notice = KeyboardRulesNotice.RESET_FAILED
            }
            busy = false
        }
    }

    private fun persist(nextRules: KeyboardPolicyRules) {
        viewModelScope.launch {
            busy = true
            val ok = try {
                repository.save(nextRules)
            } catch (_: LinkageError) {
                false
            } catch (_: Exception) {
                false
            }
            if (ok) {
                rules = nextRules
                notice = KeyboardRulesNotice.RULE_SAVED
            } else {
                notice = KeyboardRulesNotice.SAVE_FAILED
            }
            busy = false
        }
    }

    override fun toString(): String =
        "KeyboardRulesViewModel(apps=${apps.size}, customRules=${rules.size}, unreadable=$storageUnreadable)"
}
