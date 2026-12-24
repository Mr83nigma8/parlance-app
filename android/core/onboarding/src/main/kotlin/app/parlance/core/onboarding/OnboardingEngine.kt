package app.parlance.core.onboarding

/**
 * Pure, deterministic state machine evaluating Parlance's first-run setup checklist (§5).
 *
 * Rules:
 * - No sign-in wall and no 18+ gate: People (X Vault) is always usable offline.
 * - Live device capabilities always promote a completed step to [StepStatus.DONE], even if it was
 *   previously skipped.
 * - Partial multi-part setups (Assist bubble or Parlance Keyboard with one of two requirements met)
 *   report [StepStatus.PARTIAL] unless skipped.
 * - Sideloaded installs on Android 13+ (API 33+) flag `restrictedSettingsHintNeeded` on
 *   [OnboardingStep.ASSIST_BUBBLE] whenever Accessibility is still off.
 */
object OnboardingEngine {

    /** Evaluates the current checklist and readiness flags from [capabilities] and [prefs]. */
    fun evaluate(
        capabilities: DeviceCapabilities,
        prefs: OnboardingPrefs = OnboardingPrefs(),
    ): OnboardingPlan {
        val steps = OnboardingStep.entries.map { step -> evaluateStep(step, capabilities, prefs) }
        val next = steps.firstOrNull {
            it.status == StepStatus.NEEDS_ACTION || it.status == StepStatus.PARTIAL
        }?.step
        val showFirstRun = !prefs.dismissed && !prefs.completedOnce && next != null

        return OnboardingPlan(
            steps = steps,
            nextRecommendedStep = next,
            shouldShowFirstRun = showFirstRun,
            canUseReplyIdeas = capabilities.hasGeminiKey,
            canUsePeopleOffline = true,
            canUseAssistBubble = capabilities.canDrawOverlays && capabilities.accessibilityEnabled,
            canUseKeyboard = capabilities.keyboardEnabled && capabilities.hasMainKeyboard,
        )
    }

    /**
     * Reconciles persisted [prefs] against live [capabilities]:
     * - Removes any step from [OnboardingPrefs.skippedSteps] that is now satisfied by live state.
     * - Sets [OnboardingPrefs.completedOnce] to true once every step is satisfied.
     */
    fun reconcile(
        capabilities: DeviceCapabilities,
        prefs: OnboardingPrefs,
    ): OnboardingPrefs {
        val doneSteps = OnboardingStep.entries.filter { isComplete(it, capabilities) }.toSet()
        val cleanedSkipped = prefs.skippedSteps - doneSteps
        val allDone = doneSteps.size == OnboardingStep.entries.size
        return prefs.copy(
            skippedSteps = cleanedSkipped,
            completedOnce = prefs.completedOnce || allDone,
        )
    }

    /** Convenience transition: skips [step] in [prefs] if it is not already satisfied. */
    fun skip(prefs: OnboardingPrefs, step: OnboardingStep): OnboardingPrefs = prefs.skip(step)

    /** Convenience transition: resumes a previously skipped [step] in [prefs]. */
    fun resume(prefs: OnboardingPrefs, step: OnboardingStep): OnboardingPrefs = prefs.resume(step)

    /** Convenience transition: dismisses first-run prompts while preserving Settings readiness checks. */
    fun dismissAll(prefs: OnboardingPrefs): OnboardingPrefs = prefs.dismissAll()

    /** Convenience transition: resets all persisted onboarding choices back to initial state. */
    fun reset(): OnboardingPrefs = OnboardingPrefs()

    private fun evaluateStep(
        step: OnboardingStep,
        capabilities: DeviceCapabilities,
        prefs: OnboardingPrefs,
    ): OnboardingStepState {
        val missing = missingRequirements(step, capabilities)
        val restrictedHint = step == OnboardingStep.ASSIST_BUBBLE &&
            capabilities.isSideloaded &&
            capabilities.androidApiLevel >= DeviceCapabilities.RESTRICTED_SETTINGS_MIN_API &&
            !capabilities.accessibilityEnabled

        val status = when {
            missing.isEmpty() -> StepStatus.DONE
            step in prefs.skippedSteps -> StepStatus.SKIPPED
            isPartiallySatisfied(step, capabilities) -> StepStatus.PARTIAL
            else -> StepStatus.NEEDS_ACTION
        }

        return OnboardingStepState(
            step = step,
            status = status,
            isOptional = step.isOptional,
            missingRequirements = missing,
            restrictedSettingsHintNeeded = restrictedHint,
        )
    }

    private fun isComplete(step: OnboardingStep, capabilities: DeviceCapabilities): Boolean =
        missingRequirements(step, capabilities).isEmpty()

    private fun isPartiallySatisfied(step: OnboardingStep, capabilities: DeviceCapabilities): Boolean =
        when (step) {
            OnboardingStep.ASSIST_BUBBLE -> capabilities.canDrawOverlays xor capabilities.accessibilityEnabled
            OnboardingStep.PARLANCE_KEYBOARD -> capabilities.keyboardEnabled xor capabilities.hasMainKeyboard
            OnboardingStep.GEMINI_KEY, OnboardingStep.FIRST_PERSON -> false
        }

    private fun missingRequirements(
        step: OnboardingStep,
        capabilities: DeviceCapabilities,
    ): List<StepRequirement> = when (step) {
        OnboardingStep.GEMINI_KEY ->
            if (capabilities.hasGeminiKey) emptyList() else listOf(StepRequirement.ADD_GEMINI_KEY)

        OnboardingStep.ASSIST_BUBBLE -> buildList {
            if (!capabilities.canDrawOverlays) add(StepRequirement.ALLOW_OVERLAY)
            if (!capabilities.accessibilityEnabled) add(StepRequirement.ENABLE_ACCESSIBILITY)
        }

        OnboardingStep.PARLANCE_KEYBOARD -> buildList {
            if (!capabilities.keyboardEnabled) add(StepRequirement.ENABLE_PARLANCE_KEYBOARD)
            if (!capabilities.hasMainKeyboard) add(StepRequirement.CHOOSE_MAIN_KEYBOARD)
        }

        OnboardingStep.FIRST_PERSON ->
            if (capabilities.peopleCount > 0) emptyList() else listOf(StepRequirement.ADD_FIRST_PERSON)
    }
}
