package app.parlance.core.onboarding

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** TEST DATA. All capability combinations and preference states are synthetic test cases. */
class OnboardingEngineTest {

    private val fresh = DeviceCapabilities()
    private val allReady = DeviceCapabilities(
        hasGeminiKey = true,
        canDrawOverlays = true,
        accessibilityEnabled = true,
        keyboardEnabled = true,
        hasMainKeyboard = true,
        peopleCount = 1,
    )

    @Test fun freshInstallShowsAllFourStepsInCanonicalOrder() {
        val plan = OnboardingEngine.evaluate(fresh)
        assertEquals(
            listOf(
                OnboardingStep.GEMINI_KEY,
                OnboardingStep.ASSIST_BUBBLE,
                OnboardingStep.PARLANCE_KEYBOARD,
                OnboardingStep.FIRST_PERSON,
            ),
            plan.steps.map { it.step },
        )
        assertTrue(plan.steps.all { it.status == StepStatus.NEEDS_ACTION })
        assertEquals(OnboardingStep.GEMINI_KEY, plan.nextRecommendedStep)
        assertTrue(plan.shouldShowFirstRun)
        assertEquals(0, plan.doneCount)
        assertEquals(0, plan.skippedCount)
        assertEquals(4, plan.remainingCount)
        assertFalse(plan.isAllDone)
    }

    @Test fun freshInstallKeepsPeopleAvailableOfflineWithoutSignInOrKey() {
        val plan = OnboardingEngine.evaluate(fresh)
        assertFalse(plan.canUseReplyIdeas)
        assertTrue(plan.canUsePeopleOffline)
        assertFalse(plan.canUseAssistBubble)
        assertFalse(plan.canUseKeyboard)
    }

    @Test fun stepOptionalityMatchesSpecAndAllStepsAreSkippable() {
        val plan = OnboardingEngine.evaluate(fresh)
        assertFalse(plan.step(OnboardingStep.GEMINI_KEY).isOptional)
        assertTrue(plan.step(OnboardingStep.ASSIST_BUBBLE).isOptional)
        assertTrue(plan.step(OnboardingStep.PARLANCE_KEYBOARD).isOptional)
        assertTrue(plan.step(OnboardingStep.FIRST_PERSON).isOptional)
        assertTrue(plan.steps.all { it.isSkippable })
    }

    @Test fun freshInstallReportsExactMissingRequirementsPerStep() {
        val plan = OnboardingEngine.evaluate(fresh)
        assertEquals(listOf(StepRequirement.ADD_GEMINI_KEY), plan.step(OnboardingStep.GEMINI_KEY).missingRequirements)
        assertEquals(
            listOf(StepRequirement.ALLOW_OVERLAY, StepRequirement.ENABLE_ACCESSIBILITY),
            plan.step(OnboardingStep.ASSIST_BUBBLE).missingRequirements,
        )
        assertEquals(
            listOf(StepRequirement.ENABLE_PARLANCE_KEYBOARD, StepRequirement.CHOOSE_MAIN_KEYBOARD),
            plan.step(OnboardingStep.PARLANCE_KEYBOARD).missingRequirements,
        )
        assertEquals(listOf(StepRequirement.ADD_FIRST_PERSON), plan.step(OnboardingStep.FIRST_PERSON).missingRequirements)
    }

    @Test fun addingGeminiKeyUnlocksReplyIdeasAndAdvancesRecommendation() {
        val plan = OnboardingEngine.evaluate(DeviceCapabilities(hasGeminiKey = true))
        assertEquals(StepStatus.DONE, plan.step(OnboardingStep.GEMINI_KEY).status)
        assertTrue(plan.step(OnboardingStep.GEMINI_KEY).missingRequirements.isEmpty())
        assertTrue(plan.canUseReplyIdeas)
        assertEquals(OnboardingStep.ASSIST_BUBBLE, plan.nextRecommendedStep)
        assertEquals(1, plan.doneCount)
        assertEquals(3, plan.remainingCount)
    }

    @Test fun assistBubbleWithOnlyOverlayIsPartial() {
        val plan = OnboardingEngine.evaluate(DeviceCapabilities(canDrawOverlays = true))
        val assist = plan.step(OnboardingStep.ASSIST_BUBBLE)
        assertEquals(StepStatus.PARTIAL, assist.status)
        assertEquals(listOf(StepRequirement.ENABLE_ACCESSIBILITY), assist.missingRequirements)
        assertFalse(plan.canUseAssistBubble)
    }

    @Test fun assistBubbleWithOnlyAccessibilityIsPartial() {
        val plan = OnboardingEngine.evaluate(DeviceCapabilities(accessibilityEnabled = true))
        val assist = plan.step(OnboardingStep.ASSIST_BUBBLE)
        assertEquals(StepStatus.PARTIAL, assist.status)
        assertEquals(listOf(StepRequirement.ALLOW_OVERLAY), assist.missingRequirements)
        assertFalse(plan.canUseAssistBubble)
    }

    @Test fun assistBubbleWithBothPermissionsIsDone() {
        val plan = OnboardingEngine.evaluate(
            DeviceCapabilities(canDrawOverlays = true, accessibilityEnabled = true),
        )
        val assist = plan.step(OnboardingStep.ASSIST_BUBBLE)
        assertEquals(StepStatus.DONE, assist.status)
        assertTrue(assist.missingRequirements.isEmpty())
        assertTrue(plan.canUseAssistBubble)
    }

    @Test fun sideloadedAndroid13PlusSetsRestrictedSettingsHintWhenAccessibilityOff() {
        for (api in listOf(33, 34, 37)) {
            val plan = OnboardingEngine.evaluate(
                DeviceCapabilities(isSideloaded = true, androidApiLevel = api, canDrawOverlays = true),
            )
            assertTrue("API $api should request restricted settings hint", plan.step(OnboardingStep.ASSIST_BUBBLE).restrictedSettingsHintNeeded)
            assertTrue(plan.restrictedSettingsHintNeeded)
            assertFalse(plan.step(OnboardingStep.GEMINI_KEY).restrictedSettingsHintNeeded)
            assertFalse(plan.step(OnboardingStep.PARLANCE_KEYBOARD).restrictedSettingsHintNeeded)
            assertFalse(plan.step(OnboardingStep.FIRST_PERSON).restrictedSettingsHintNeeded)
        }
    }

    @Test fun sideloadedHintClearsOnceAccessibilityIsEnabled() {
        val plan = OnboardingEngine.evaluate(
            DeviceCapabilities(
                isSideloaded = true,
                androidApiLevel = 37,
                canDrawOverlays = false,
                accessibilityEnabled = true,
            ),
        )
        assertEquals(StepStatus.PARTIAL, plan.step(OnboardingStep.ASSIST_BUBBLE).status)
        assertFalse(plan.step(OnboardingStep.ASSIST_BUBBLE).restrictedSettingsHintNeeded)
        assertFalse(plan.restrictedSettingsHintNeeded)
    }

    @Test fun nonSideloadedInstallDoesNotNeedRestrictedSettingsHint() {
        val plan = OnboardingEngine.evaluate(
            DeviceCapabilities(isSideloaded = false, androidApiLevel = 37),
        )
        assertFalse(plan.step(OnboardingStep.ASSIST_BUBBLE).restrictedSettingsHintNeeded)
        assertFalse(plan.restrictedSettingsHintNeeded)
    }

    @Test fun sideloadedAndroid12DoesNotNeedRestrictedSettingsHint() {
        val plan = OnboardingEngine.evaluate(
            DeviceCapabilities(isSideloaded = true, androidApiLevel = 32),
        )
        assertFalse(plan.step(OnboardingStep.ASSIST_BUBBLE).restrictedSettingsHintNeeded)
        assertFalse(plan.restrictedSettingsHintNeeded)
    }

    @Test fun sideloadedHintRemainsAvailableForSettingsEvenWhenAssistIsSkipped() {
        val prefs = OnboardingPrefs().skip(OnboardingStep.ASSIST_BUBBLE)
        val plan = OnboardingEngine.evaluate(
            DeviceCapabilities(isSideloaded = true, androidApiLevel = 37),
            prefs,
        )
        val assist = plan.step(OnboardingStep.ASSIST_BUBBLE)
        assertEquals(StepStatus.SKIPPED, assist.status)
        assertTrue(assist.restrictedSettingsHintNeeded)
    }

    @Test fun keyboardEnabledWithoutMainKeyboardIsPartial() {
        val plan = OnboardingEngine.evaluate(DeviceCapabilities(keyboardEnabled = true))
        val keyboard = plan.step(OnboardingStep.PARLANCE_KEYBOARD)
        assertEquals(StepStatus.PARTIAL, keyboard.status)
        assertEquals(listOf(StepRequirement.CHOOSE_MAIN_KEYBOARD), keyboard.missingRequirements)
        assertFalse(plan.canUseKeyboard)
    }

    @Test fun mainKeyboardWithoutParlanceKeyboardEnabledIsPartial() {
        val plan = OnboardingEngine.evaluate(DeviceCapabilities(hasMainKeyboard = true))
        val keyboard = plan.step(OnboardingStep.PARLANCE_KEYBOARD)
        assertEquals(StepStatus.PARTIAL, keyboard.status)
        assertEquals(listOf(StepRequirement.ENABLE_PARLANCE_KEYBOARD), keyboard.missingRequirements)
        assertFalse(plan.canUseKeyboard)
    }

    @Test fun keyboardWithBothRequirementsIsDone() {
        val plan = OnboardingEngine.evaluate(
            DeviceCapabilities(keyboardEnabled = true, hasMainKeyboard = true),
        )
        val keyboard = plan.step(OnboardingStep.PARLANCE_KEYBOARD)
        assertEquals(StepStatus.DONE, keyboard.status)
        assertTrue(keyboard.missingRequirements.isEmpty())
        assertTrue(plan.canUseKeyboard)
    }

    @Test fun firstPersonCompletesWithOneOrMorePeople() {
        assertEquals(StepStatus.NEEDS_ACTION, OnboardingEngine.evaluate(DeviceCapabilities(peopleCount = 0)).step(OnboardingStep.FIRST_PERSON).status)
        assertEquals(StepStatus.DONE, OnboardingEngine.evaluate(DeviceCapabilities(peopleCount = 1)).step(OnboardingStep.FIRST_PERSON).status)
        assertEquals(StepStatus.DONE, OnboardingEngine.evaluate(DeviceCapabilities(peopleCount = 15)).step(OnboardingStep.FIRST_PERSON).status)
    }

    @Test fun skippingGeminiKeyAdvancesToAssistBubbleWhileKeepingPeopleOffline() {
        val prefs = OnboardingEngine.skip(OnboardingPrefs(), OnboardingStep.GEMINI_KEY)
        val plan = OnboardingEngine.evaluate(fresh, prefs)
        assertEquals(StepStatus.SKIPPED, plan.step(OnboardingStep.GEMINI_KEY).status)
        assertEquals(listOf(StepRequirement.ADD_GEMINI_KEY), plan.step(OnboardingStep.GEMINI_KEY).missingRequirements)
        assertEquals(OnboardingStep.ASSIST_BUBBLE, plan.nextRecommendedStep)
        assertTrue(plan.shouldShowFirstRun)
        assertFalse(plan.canUseReplyIdeas)
        assertTrue(plan.canUsePeopleOffline)
    }

    @Test fun skippingPartialStepMarksItSkippedAndAdvances() {
        val caps = DeviceCapabilities(hasGeminiKey = true, canDrawOverlays = true)
        val prefs = OnboardingPrefs().skip(OnboardingStep.ASSIST_BUBBLE)
        val plan = OnboardingEngine.evaluate(caps, prefs)
        assertEquals(StepStatus.SKIPPED, plan.step(OnboardingStep.ASSIST_BUBBLE).status)
        assertEquals(OnboardingStep.PARLANCE_KEYBOARD, plan.nextRecommendedStep)
    }

    @Test fun skippingAllStepsFinishesFirstRunWithoutClaimingDone() {
        val prefs = OnboardingStep.entries.fold(OnboardingPrefs()) { acc, step -> acc.skip(step) }
        val plan = OnboardingEngine.evaluate(fresh, prefs)
        assertNull(plan.nextRecommendedStep)
        assertFalse(plan.shouldShowFirstRun)
        assertEquals(0, plan.doneCount)
        assertEquals(4, plan.skippedCount)
        assertEquals(0, plan.remainingCount)
        assertFalse(plan.isAllDone)
        assertTrue(plan.canUsePeopleOffline)
    }

    @Test fun allCapabilitiesEnabledEndsFirstRunAutomatically() {
        val plan = OnboardingEngine.evaluate(allReady)
        assertNull(plan.nextRecommendedStep)
        assertFalse(plan.shouldShowFirstRun)
        assertEquals(4, plan.doneCount)
        assertEquals(0, plan.skippedCount)
        assertEquals(0, plan.remainingCount)
        assertTrue(plan.isAllDone)
        assertTrue(plan.canUseReplyIdeas)
        assertTrue(plan.canUsePeopleOffline)
        assertTrue(plan.canUseAssistBubble)
        assertTrue(plan.canUseKeyboard)
    }

    @Test fun skippedStepsPromoteToDoneWhenLiveCapabilitiesTurnOn() {
        val allSkipped = OnboardingStep.entries.fold(OnboardingPrefs()) { acc, step -> acc.skip(step) }
        val plan = OnboardingEngine.evaluate(allReady, allSkipped)
        assertTrue(plan.steps.all { it.status == StepStatus.DONE })
        assertEquals(4, plan.doneCount)
        assertEquals(0, plan.skippedCount)
        assertTrue(plan.isAllDone)
    }

    @Test fun partialProgressOnSkippedMultiPartStepStaysSkippedUntilComplete() {
        val prefs = OnboardingPrefs()
            .skip(OnboardingStep.ASSIST_BUBBLE)
            .skip(OnboardingStep.PARLANCE_KEYBOARD)
        val caps = DeviceCapabilities(
            hasGeminiKey = true,
            canDrawOverlays = true,
            keyboardEnabled = true,
        )
        val plan = OnboardingEngine.evaluate(caps, prefs)
        assertEquals(StepStatus.SKIPPED, plan.step(OnboardingStep.ASSIST_BUBBLE).status)
        assertEquals(StepStatus.SKIPPED, plan.step(OnboardingStep.PARLANCE_KEYBOARD).status)
        assertEquals(OnboardingStep.FIRST_PERSON, plan.nextRecommendedStep)
    }

    @Test fun resumeMakesSkippedStepActionableAgain() {
        val skipped = OnboardingPrefs().skip(OnboardingStep.GEMINI_KEY).skip(OnboardingStep.ASSIST_BUBBLE)
        val resumed = OnboardingEngine.resume(skipped, OnboardingStep.ASSIST_BUBBLE)
        val plan = OnboardingEngine.evaluate(DeviceCapabilities(canDrawOverlays = true), resumed)
        assertEquals(StepStatus.SKIPPED, plan.step(OnboardingStep.GEMINI_KEY).status)
        assertEquals(StepStatus.PARTIAL, plan.step(OnboardingStep.ASSIST_BUBBLE).status)
        assertEquals(OnboardingStep.ASSIST_BUBBLE, plan.nextRecommendedStep)
    }

    @Test fun dismissAllHidesFirstRunWhilePreservingLiveReadiness() {
        val prefs = OnboardingEngine.dismissAll(OnboardingPrefs())
        val plan = OnboardingEngine.evaluate(DeviceCapabilities(hasGeminiKey = true), prefs)
        assertFalse(plan.shouldShowFirstRun)
        assertEquals(OnboardingStep.ASSIST_BUBBLE, plan.nextRecommendedStep)
        assertEquals(StepStatus.DONE, plan.step(OnboardingStep.GEMINI_KEY).status)
        assertEquals(StepStatus.NEEDS_ACTION, plan.step(OnboardingStep.ASSIST_BUBBLE).status)
        assertTrue(plan.canUseReplyIdeas)
        assertTrue(plan.canUsePeopleOffline)
    }

    @Test fun completedOncePreventsFirstRunReappearingIfPermissionLaterRevoked() {
        val prefs = OnboardingPrefs().markCompleted()
        val revoked = allReady.copy(accessibilityEnabled = false)
        val plan = OnboardingEngine.evaluate(revoked, prefs)
        assertFalse(plan.shouldShowFirstRun)
        assertEquals(StepStatus.PARTIAL, plan.step(OnboardingStep.ASSIST_BUBBLE).status)
        assertEquals(OnboardingStep.ASSIST_BUBBLE, plan.nextRecommendedStep)
        assertFalse(plan.canUseAssistBubble)
    }

    @Test fun resetRestoresFirstRunForIncompleteStepsOnly() {
        val dismissed = OnboardingPrefs(
            skippedSteps = setOf(OnboardingStep.ASSIST_BUBBLE, OnboardingStep.FIRST_PERSON),
            dismissed = true,
            completedOnce = true,
        )
        val reset = OnboardingEngine.reset()
        assertEquals(OnboardingPrefs(), reset)
        assertEquals(OnboardingPrefs(), dismissed.reset())

        val plan = OnboardingEngine.evaluate(DeviceCapabilities(hasGeminiKey = true), reset)
        assertTrue(plan.shouldShowFirstRun)
        assertEquals(StepStatus.DONE, plan.step(OnboardingStep.GEMINI_KEY).status)
        assertEquals(StepStatus.NEEDS_ACTION, plan.step(OnboardingStep.ASSIST_BUBBLE).status)
        assertEquals(OnboardingStep.ASSIST_BUBBLE, plan.nextRecommendedStep)
    }

    @Test fun reconcileClearsCompletedStepsFromSkippedSetAndMarksCompletedOnceWhenAllDone() {
        val prefs = OnboardingPrefs(
            skippedSteps = setOf(OnboardingStep.ASSIST_BUBBLE, OnboardingStep.FIRST_PERSON),
        )
        val partialReconciled = OnboardingEngine.reconcile(
            DeviceCapabilities(canDrawOverlays = true, accessibilityEnabled = true),
            prefs,
        )
        assertEquals(setOf(OnboardingStep.FIRST_PERSON), partialReconciled.skippedSteps)
        assertFalse(partialReconciled.completedOnce)

        val fullReconciled = OnboardingEngine.reconcile(allReady, partialReconciled)
        assertTrue(fullReconciled.skippedSteps.isEmpty())
        assertTrue(fullReconciled.completedOnce)
    }

    @Test fun reconcileDoesNotMarkCompletedOnceWhenStepsAreOnlySkipped() {
        val allSkipped = OnboardingStep.entries.fold(OnboardingPrefs()) { acc, step -> acc.skip(step) }
        val reconciled = OnboardingEngine.reconcile(fresh, allSkipped)
        assertEquals(allSkipped.skippedSteps, reconciled.skippedSteps)
        assertFalse(reconciled.completedOnce)
    }

    @Test fun reconcileKeepsCompletedOnceTrueAfterLaterPermissionRevocation() {
        val completed = OnboardingEngine.reconcile(allReady, OnboardingPrefs())
        val afterRevoke = OnboardingEngine.reconcile(allReady.copy(canDrawOverlays = false), completed)
        assertTrue(afterRevoke.completedOnce)
    }

    @Test fun partialStepIsRecommendedBeforeLaterNeedsActionSteps() {
        val caps = DeviceCapabilities(hasGeminiKey = true, canDrawOverlays = true)
        val plan = OnboardingEngine.evaluate(caps)
        assertEquals(StepStatus.PARTIAL, plan.step(OnboardingStep.ASSIST_BUBBLE).status)
        assertEquals(OnboardingStep.ASSIST_BUBBLE, plan.nextRecommendedStep)
    }

    @Test fun negativePeopleCountIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            DeviceCapabilities(peopleCount = -1)
        }
    }

    @Test fun nonPositiveAndroidApiLevelIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            DeviceCapabilities(androidApiLevel = 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            DeviceCapabilities(androidApiLevel = -5)
        }
    }

    @Test fun evaluationIsDeterministic() {
        val caps = DeviceCapabilities(
            hasGeminiKey = true,
            canDrawOverlays = true,
            accessibilityEnabled = false,
            keyboardEnabled = true,
            hasMainKeyboard = false,
            peopleCount = 2,
            isSideloaded = true,
            androidApiLevel = 37,
        )
        val prefs = OnboardingPrefs(skippedSteps = setOf(OnboardingStep.PARLANCE_KEYBOARD))
        val first = OnboardingEngine.evaluate(caps, prefs)
        val second = OnboardingEngine.evaluate(caps, prefs)
        assertEquals(first, second)
    }

    @Test fun modelsHoldNoFreeFormTextAndToStringPrintsStatusesAndCountsOnly() {
        val caps = DeviceCapabilities(hasGeminiKey = true, peopleCount = 3, isSideloaded = true)
        val prefs = OnboardingPrefs(skippedSteps = setOf(OnboardingStep.ASSIST_BUBBLE), dismissed = false)
        val plan = OnboardingEngine.evaluate(caps, prefs)

        // Verify no String fields exist on the public capability, preference, or plan classes.
        val classes = listOf(
            DeviceCapabilities::class.java,
            OnboardingPrefs::class.java,
            OnboardingStepState::class.java,
            OnboardingPlan::class.java,
        )
        for (cls in classes) {
            val stringFields = cls.declaredFields.filter { it.type == String::class.java }
            assertTrue("${cls.simpleName} must hold no String fields", stringFields.isEmpty())
        }

        assertTrue(caps.toString().contains("people=3"))
        assertTrue(prefs.toString().contains("skipped=1"))
        assertTrue(plan.toString().contains("done=2"))
        assertTrue(plan.step(OnboardingStep.ASSIST_BUBBLE).toString().contains("status=SKIPPED"))
    }
}
