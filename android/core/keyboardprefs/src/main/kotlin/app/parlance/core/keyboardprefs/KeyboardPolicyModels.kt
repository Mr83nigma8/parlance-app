package app.parlance.core.keyboardprefs

import java.util.Locale

/**
 * Normalizes and validates Android package names without retaining raw invalid input in errors.
 */
object PackageNames {
    const val MAX_LENGTH = 255

    private val segmentRegex = Regex("^[a-z][a-z0-9_]*$")

    /**
     * Trims and lowercases [raw], returning the normalized package name if valid (at least two
     * dot-separated ASCII identifier segments, at most [MAX_LENGTH] characters), or null otherwise.
     */
    fun normalizeOrNull(raw: String): String? {
        val candidate = raw.trim().lowercase(Locale.ROOT)
        if (candidate.isEmpty() || candidate.length > MAX_LENGTH) return null
        val segments = candidate.split('.')
        if (segments.size < 2) return null
        if (segments.any { !segmentRegex.matches(it) }) return null
        return candidate
    }

    /** Returns the normalized package name or throws [IllegalArgumentException] without echoing input. */
    fun requireNormalized(raw: String): String =
        normalizeOrNull(raw) ?: throw IllegalArgumentException("Invalid Android package identifier.")
}

/** Per-app mode chosen by the owner for Parlance Keyboard. */
sealed interface AppKeyboardMode {
    /** Allow Parlance Keyboard normally in this app (still subject to hard sensitive-field guards). */
    data object Enabled : AppKeyboardMode {
        override fun toString(): String = "ENABLED"
    }

    /** Insert one reply and immediately return to the owner's main keyboard. */
    data object VisitOnly : AppKeyboardMode {
        override fun toString(): String = "VISIT_ONLY"
    }

    /**
     * Temporarily pause Parlance Keyboard in this app until [untilEpochMillis].
     * When [pausedAtEpochMillis] is provided, clock rollbacks (`now < pausedAtEpochMillis`) are
     * detected and handled conservatively by keeping the pause active.
     */
    data class PausedUntil(
        val untilEpochMillis: Long,
        val pausedAtEpochMillis: Long? = null,
    ) : AppKeyboardMode {
        init {
            require(untilEpochMillis > 0L) { "untilEpochMillis must be positive." }
            if (pausedAtEpochMillis != null) {
                require(pausedAtEpochMillis >= 0L) { "pausedAtEpochMillis must be non-negative." }
                require(untilEpochMillis > pausedAtEpochMillis) {
                    "untilEpochMillis must be greater than pausedAtEpochMillis."
                }
            }
        }

        override fun toString(): String =
            "PAUSED_UNTIL(until=$untilEpochMillis, hasStart=${pausedAtEpochMillis != null})"
    }

    /** Never allow Parlance Keyboard in this app. */
    data object Blocked : AppKeyboardMode {
        override fun toString(): String = "BLOCKED"
    }
}

/** One stored per-app keyboard rule. [toString] omits the package name. */
data class AppKeyboardRule(
    val packageName: String,
    val mode: AppKeyboardMode,
) {
    init {
        val normalized = PackageNames.requireNormalized(packageName)
        require(normalized == packageName) { "packageName must already be normalized." }
    }

    override fun toString(): String = "AppKeyboardRule(mode=$mode)"
}

/**
 * Immutable collection of custom per-app keyboard rules, capped at [MAX_RULES] distinct packages.
 * [toString] prints rule counts only and never reveals package names.
 */
class KeyboardPolicyRules private constructor(
    private val byPackage: Map<String, AppKeyboardRule>,
) {
    val size: Int get() = byPackage.size
    val isEmpty: Boolean get() = byPackage.isEmpty()

    /** Returns all stored rules sorted deterministically by normalized package name. */
    fun allRules(): List<AppKeyboardRule> = byPackage.values.sortedBy { it.packageName }

    /** Looks up a stored rule by package name (normalized), or null if invalid or absent. */
    fun ruleFor(packageName: String): AppKeyboardRule? {
        val normalized = PackageNames.normalizeOrNull(packageName) ?: return null
        return byPackage[normalized]
    }

    /**
     * Adds or replaces the rule for [packageName]. Rejects invalid package names and refuses to
     * exceed [MAX_RULES] distinct custom rules.
     */
    fun setRule(packageName: String, mode: AppKeyboardMode): KeyboardPolicyRules {
        val normalized = PackageNames.requireNormalized(packageName)
        if (normalized !in byPackage && byPackage.size >= MAX_RULES) {
            throw IllegalStateException("Cannot store more than $MAX_RULES custom app rules.")
        }
        val updated = LinkedHashMap(byPackage)
        updated[normalized] = AppKeyboardRule(normalized, mode)
        return KeyboardPolicyRules(updated)
    }

    /**
     * Convenience helper that pauses [packageName] starting at [nowEpochMillis] for [durationMillis].
     */
    fun pauseFor(
        packageName: String,
        nowEpochMillis: Long,
        durationMillis: Long,
    ): KeyboardPolicyRules {
        require(nowEpochMillis >= 0L) { "nowEpochMillis must be non-negative." }
        require(durationMillis > 0L) { "durationMillis must be positive." }
        val until = try {
            Math.addExact(nowEpochMillis, durationMillis)
        } catch (_: ArithmeticException) {
            throw IllegalArgumentException("Pause end time overflows Long.")
        }
        return setRule(
            packageName = packageName,
            mode = AppKeyboardMode.PausedUntil(
                untilEpochMillis = until,
                pausedAtEpochMillis = nowEpochMillis,
            ),
        )
    }

    /** Removes any custom rule for [packageName] (no-op if absent). Rejects invalid package names. */
    fun removeRule(packageName: String): KeyboardPolicyRules {
        val normalized = PackageNames.requireNormalized(packageName)
        if (normalized !in byPackage) return this
        val updated = LinkedHashMap(byPackage)
        updated.remove(normalized)
        return KeyboardPolicyRules(updated)
    }

    /**
     * Removes [AppKeyboardMode.PausedUntil] rules whose pause window has elapsed at [nowEpochMillis].
     * Active pauses and pauses affected by clock rollback (`now < pausedAt`) are retained safely.
     */
    fun pruneExpiredPauses(nowEpochMillis: Long): KeyboardPolicyRules {
        require(nowEpochMillis >= 0L) { "nowEpochMillis must be non-negative." }
        val remaining = LinkedHashMap<String, AppKeyboardRule>(byPackage.size)
        var changed = false
        for ((pkg, rule) in byPackage) {
            val mode = rule.mode
            val expired = mode is AppKeyboardMode.PausedUntil && nowEpochMillis >= mode.untilEpochMillis
            if (expired) {
                changed = true
            } else {
                remaining[pkg] = rule
            }
        }
        return if (changed) KeyboardPolicyRules(remaining) else this
    }

    override fun equals(other: Any?): Boolean =
        this === other || (other is KeyboardPolicyRules && byPackage == other.byPackage)

    override fun hashCode(): Int = byPackage.hashCode()

    override fun toString(): String = "KeyboardPolicyRules(count=${byPackage.size})"

    companion object {
        const val MAX_RULES = 200

        val EMPTY = KeyboardPolicyRules(emptyMap())

        /** Builds validated rules from [rules], rejecting duplicates and sets larger than [MAX_RULES]. */
        fun of(rules: Collection<AppKeyboardRule>): KeyboardPolicyRules {
            if (rules.size > MAX_RULES) {
                throw IllegalArgumentException("Cannot store more than $MAX_RULES custom app rules.")
            }
            val map = LinkedHashMap<String, AppKeyboardRule>(rules.size)
            for (rule in rules) {
                require(map.put(rule.packageName, rule) == null) {
                    "Duplicate app rule in input."
                }
            }
            return KeyboardPolicyRules(map)
        }
    }
}

/**
 * Hard field-level privacy and security signals from the focused input box.
 * Any true flag refuses Parlance Keyboard regardless of app rules.
 */
data class FieldPolicyInput(
    val isPassword: Boolean = false,
    val isOtpOrVerificationCode: Boolean = false,
    val isNumberOrPinOnly: Boolean = false,
    val isCreditCard: Boolean = false,
    val isNoPersonalizedLearning: Boolean = false,
    val isWebPassword: Boolean = false,
) {
    /** Returns the highest-priority sensitive-field refusal reason, or null for an ordinary field. */
    fun firstSensitiveReason(): SensitiveFieldReason? = when {
        isPassword -> SensitiveFieldReason.PASSWORD
        isWebPassword -> SensitiveFieldReason.WEB_PASSWORD
        isOtpOrVerificationCode -> SensitiveFieldReason.OTP_OR_VERIFICATION_CODE
        isCreditCard -> SensitiveFieldReason.CREDIT_CARD
        isNumberOrPinOnly -> SensitiveFieldReason.NUMBER_OR_PIN_ONLY
        isNoPersonalizedLearning -> SensitiveFieldReason.NO_PERSONALIZED_LEARNING
        else -> null
    }

    override fun toString(): String =
        "FieldPolicyInput(sensitive=${firstSensitiveReason() != null})"
}

/** Non-overridable sensitive-field refusal reasons. */
enum class SensitiveFieldReason {
    PASSWORD,
    WEB_PASSWORD,
    OTP_OR_VERIFICATION_CODE,
    CREDIT_CARD,
    NUMBER_OR_PIN_ONLY,
    NO_PERSONALIZED_LEARNING,
}

/** Conservative sensitive-app default categories matched by package-name heuristics. */
enum class SensitiveAppCategory {
    BANKING_AND_FINANCE,
    PASSWORD_MANAGER,
    AUTHENTICATOR_2FA,
    CRYPTO_AND_WALLET,
}

/** Policy decision for whether Parlance Keyboard may insert a reply into the focused box. */
sealed interface KeyboardDecision {
    /** Insertion is allowed. When [visitOnly] is true, return to the main keyboard after inserting. */
    data class AllowInsert(val visitOnly: Boolean = false) : KeyboardDecision {
        override fun toString(): String = "ALLOW_INSERT(visitOnly=$visitOnly)"
    }

    /** Refused by a non-overridable field-level guard. */
    data class RefuseSensitiveField(val reason: SensitiveFieldReason) : KeyboardDecision {
        override fun toString(): String = "REFUSE_SENSITIVE_FIELD(reason=$reason)"
    }

    /** Refused because the owner explicitly blocked Parlance Keyboard in this app. */
    data object BlockedForApp : KeyboardDecision {
        override fun toString(): String = "BLOCKED_FOR_APP"
    }

    /** Refused by conservative sensitive-app default because no explicit owner override exists. */
    data class BlockedDefaultSensitiveApp(val category: SensitiveAppCategory) : KeyboardDecision {
        override fun toString(): String = "BLOCKED_DEFAULT_SENSITIVE_APP(category=$category)"
    }

    /** Refused because the app is temporarily paused until [untilEpochMillis]. */
    data class PausedForApp(
        val untilEpochMillis: Long,
        val clockRollbackDetected: Boolean = false,
    ) : KeyboardDecision {
        override fun toString(): String =
            "PAUSED_FOR_APP(until=$untilEpochMillis, clockRollback=$clockRollbackDetected)"
    }

    /** Refused conservatively because the supplied package identifier was blank or malformed. */
    data object InvalidPackage : KeyboardDecision {
        override fun toString(): String = "INVALID_PACKAGE"
    }
}
