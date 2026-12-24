package app.parlance.core.keyboardprefs

/**
 * Pure, deterministic policy engine deciding whether Parlance Keyboard may insert a reply into
 * the currently focused app and text field (docs/REQUIREMENTS.md §7).
 *
 * Precedence order:
 * 1. Hard sensitive-field guards ([FieldPolicyInput]) — NEVER overridable.
 * 2. Package validation — malformed or blank packages are refused conservatively.
 * 3. Explicit per-app rule ([KeyboardPolicyRules]):
 *    - [AppKeyboardMode.Blocked] → [KeyboardDecision.BlockedForApp]
 *    - [AppKeyboardMode.PausedUntil]:
 *      - `now < pausedAt` (clock rollback) → [KeyboardDecision.PausedForApp] (`clockRollbackDetected = true`)
 *      - `now < until` → [KeyboardDecision.PausedForApp]
 *      - `now >= until` (expired) → falls through to app default policy
 *    - [AppKeyboardMode.VisitOnly] → [KeyboardDecision.AllowInsert] (`visitOnly = true`)
 *    - [AppKeyboardMode.Enabled] → [KeyboardDecision.AllowInsert] (`visitOnly = false`)
 * 4. Conservative sensitive-app default ([SensitiveAppClassifier]) → [KeyboardDecision.BlockedDefaultSensitiveApp]
 * 5. Ordinary app default → [KeyboardDecision.AllowInsert] (`visitOnly = false`)
 */
object KeyboardPolicyEngine {

    /**
     * Evaluates whether insertion is allowed in [packageName] for [field] at [nowEpochMillis]
     * under [rules].
     */
    fun evaluate(
        packageName: String,
        field: FieldPolicyInput,
        rules: KeyboardPolicyRules = KeyboardPolicyRules.EMPTY,
        nowEpochMillis: Long = 0L,
    ): KeyboardDecision {
        require(nowEpochMillis >= 0L) { "nowEpochMillis must be non-negative." }

        // 1. Hard sensitive-field guards cannot be overridden by any app rule.
        field.firstSensitiveReason()?.let { reason ->
            return KeyboardDecision.RefuseSensitiveField(reason)
        }

        // 2. Validate package name conservatively.
        val normalized = PackageNames.normalizeOrNull(packageName)
            ?: return KeyboardDecision.InvalidPackage

        // 3. Explicit per-app rule (if present and active).
        val rule = rules.ruleFor(normalized)
        if (rule != null) {
            when (val mode = rule.mode) {
                AppKeyboardMode.Blocked -> return KeyboardDecision.BlockedForApp
                AppKeyboardMode.Enabled -> return KeyboardDecision.AllowInsert(visitOnly = false)
                AppKeyboardMode.VisitOnly -> return KeyboardDecision.AllowInsert(visitOnly = true)
                is AppKeyboardMode.PausedUntil -> {
                    val startedAt = mode.pausedAtEpochMillis
                    if (startedAt != null && nowEpochMillis < startedAt) {
                        return KeyboardDecision.PausedForApp(
                            untilEpochMillis = mode.untilEpochMillis,
                            clockRollbackDetected = true,
                        )
                    }
                    if (nowEpochMillis < mode.untilEpochMillis) {
                        return KeyboardDecision.PausedForApp(
                            untilEpochMillis = mode.untilEpochMillis,
                            clockRollbackDetected = false,
                        )
                    }
                    // Pause expired: fall through to default policy for this app.
                }
            }
        }

        // 4. Conservative sensitive-app default when no active owner override applies.
        SensitiveAppClassifier.classify(normalized)?.let { category ->
            return KeyboardDecision.BlockedDefaultSensitiveApp(category)
        }

        // 5. Ordinary app default.
        return KeyboardDecision.AllowInsert(visitOnly = false)
    }
}
