package app.parlance.core.onboarding

/**
 * First-run setup steps in canonical display order (docs/REQUIREMENTS.md §5).
 * Parlance has no sign-in wall and no 18+ gate; every step can be skipped and resumed later.
 */
enum class OnboardingStep(val isOptional: Boolean) {
    /** Needed for AI reply ideas; People (X Vault) still works offline without a key. */
    GEMINI_KEY(isOptional = false),

    /** Optional floating P bubble: requires Appear on top and Accessibility screen reading. */
    ASSIST_BUBBLE(isOptional = true),

    /** Optional visit-mode keyboard: requires enabling Parlance Keyboard and picking a main keyboard. */
    PARLANCE_KEYBOARD(isOptional = true),

    /** Optional: add a first person in People (X Vault). */
    FIRST_PERSON(isOptional = true),
}

/** Readiness status of one onboarding step. */
enum class StepStatus {
    /** Live device capabilities satisfy this step completely. */
    DONE,

    /** Some but not all prerequisites for this step are enabled. */
    PARTIAL,

    /** None of this step's prerequisites are satisfied yet and it has not been skipped. */
    NEEDS_ACTION,

    /** The owner chose to skip this step for now while its prerequisites remain incomplete. */
    SKIPPED,
}

/** Individual prerequisite missing from an incomplete step, so UI shows exact plain explanations. */
enum class StepRequirement {
    ADD_GEMINI_KEY,
    ALLOW_OVERLAY,
    ENABLE_ACCESSIBILITY,
    ENABLE_PARLANCE_KEYBOARD,
    CHOOSE_MAIN_KEYBOARD,
    ADD_FIRST_PERSON,
}

/**
 * Snapshot of live on-device setup capabilities. Holds booleans and counts only: no keys, names,
 * or package identifiers.
 */
data class DeviceCapabilities(
    val hasGeminiKey: Boolean = false,
    val canDrawOverlays: Boolean = false,
    val accessibilityEnabled: Boolean = false,
    val keyboardEnabled: Boolean = false,
    val hasMainKeyboard: Boolean = false,
    val peopleCount: Int = 0,
    val isSideloaded: Boolean = false,
    val androidApiLevel: Int = DEFAULT_ANDROID_API_LEVEL,
) {
    init {
        require(peopleCount >= 0) { "peopleCount must be non-negative." }
        require(androidApiLevel >= 1) { "androidApiLevel must be positive." }
    }

    override fun toString(): String =
        "DeviceCapabilities(key=$hasGeminiKey, overlay=$canDrawOverlays, " +
            "accessibility=$accessibilityEnabled, keyboard=$keyboardEnabled, " +
            "mainKeyboard=$hasMainKeyboard, people=$peopleCount, " +
            "sideloaded=$isSideloaded, api=$androidApiLevel)"

    companion object {
        /** Android 13 (API 33) introduced "Allow restricted settings" for sideloaded accessibility. */
        const val RESTRICTED_SETTINGS_MIN_API = 33

        /** Default target API level (Android 17 on the Galaxy Z Fold8). */
        const val DEFAULT_ANDROID_API_LEVEL = 37
    }
}

/**
 * Persisted onboarding preferences. Contains only enum flags and booleans.
 */
data class OnboardingPrefs(
    val skippedSteps: Set<OnboardingStep> = emptySet(),
    val dismissed: Boolean = false,
    val completedOnce: Boolean = false,
) {
    /** Marks [step] as skipped for first-run prompts until the owner resumes it or turns it on. */
    fun skip(step: OnboardingStep): OnboardingPrefs = copy(skippedSteps = skippedSteps + step)

    /** Removes [step] from the skipped set so it becomes actionable again if still incomplete. */
    fun resume(step: OnboardingStep): OnboardingPrefs = copy(skippedSteps = skippedSteps - step)

    /** Dismisses first-run setup without erasing live readiness checks in Settings. */
    fun dismissAll(): OnboardingPrefs = copy(dismissed = true)

    /** Records that the owner completed first-run setup at least once. */
    fun markCompleted(): OnboardingPrefs = copy(completedOnce = true)

    /** Resets all skipped, dismissed, and completed flags so first-run can be walked through again. */
    fun reset(): OnboardingPrefs = OnboardingPrefs()

    override fun toString(): String =
        "OnboardingPrefs(skipped=${skippedSteps.size}, dismissed=$dismissed, completedOnce=$completedOnce)"
}

/** Evaluated state of a single setup step. */
data class OnboardingStepState(
    val step: OnboardingStep,
    val status: StepStatus,
    val isOptional: Boolean,
    val missingRequirements: List<StepRequirement>,
    val restrictedSettingsHintNeeded: Boolean,
) {
    val isSkippable: Boolean get() = true

    override fun toString(): String =
        "OnboardingStepState(step=$step, status=$status, optional=$isOptional, " +
            "missing=${missingRequirements.size}, restrictedHint=$restrictedSettingsHintNeeded)"
}

/**
 * Full evaluated first-run checklist and capability summary.
 * Always keeps [canUsePeopleOffline] true (no sign-in wall or age gate).
 */
data class OnboardingPlan(
    val steps: List<OnboardingStepState>,
    val nextRecommendedStep: OnboardingStep?,
    val shouldShowFirstRun: Boolean,
    val canUseReplyIdeas: Boolean,
    val canUsePeopleOffline: Boolean,
    val canUseAssistBubble: Boolean,
    val canUseKeyboard: Boolean,
) {
    val doneCount: Int get() = steps.count { it.status == StepStatus.DONE }
    val skippedCount: Int get() = steps.count { it.status == StepStatus.SKIPPED }
    val remainingCount: Int get() = steps.count { it.status == StepStatus.NEEDS_ACTION || it.status == StepStatus.PARTIAL }
    val isAllDone: Boolean get() = doneCount == steps.size
    val restrictedSettingsHintNeeded: Boolean get() = steps.any { it.restrictedSettingsHintNeeded }

    fun step(step: OnboardingStep): OnboardingStepState = steps.first { it.step == step }

    override fun toString(): String =
        "OnboardingPlan(done=$doneCount, skipped=$skippedCount, remaining=$remainingCount, " +
            "next=$nextRecommendedStep, showFirstRun=$shouldShowFirstRun, " +
            "replyReady=$canUseReplyIdeas, peopleOffline=$canUsePeopleOffline)"
}
