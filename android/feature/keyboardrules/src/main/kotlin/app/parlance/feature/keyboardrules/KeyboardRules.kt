package app.parlance.feature.keyboardrules

import app.parlance.core.keyboardprefs.FieldPolicyInput
import app.parlance.core.keyboardprefs.KeyboardDecision
import app.parlance.core.keyboardprefs.KeyboardPolicyRules

/**
 * Public Hilt-bound source of the owner's saved per-app Parlance Keyboard rules.
 * Wired into `:feature:keyboard` by the coordinator after integration.
 */
interface KeyboardRules {
    /**
     * Evaluates whether Parlance Keyboard may insert a reply in [packageName] for [field] at
     * [nowEpochMillis], always enforcing non-overridable sensitive-field guards and conservative
     * sensitive-app defaults.
     */
    suspend fun evaluate(
        packageName: String,
        field: FieldPolicyInput,
        nowEpochMillis: Long = System.currentTimeMillis(),
    ): KeyboardDecision

    /** Returns the owner's saved per-app rules, or [KeyboardPolicyRules.EMPTY] if none or unreadable. */
    suspend fun currentRules(): KeyboardPolicyRules
}
