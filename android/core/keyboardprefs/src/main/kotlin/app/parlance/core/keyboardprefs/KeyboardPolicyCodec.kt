package app.parlance.core.keyboardprefs

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/** Error categories returned when decoding persisted per-app keyboard rules fails. */
enum class KeyboardPolicyCodecError {
    EMPTY_INPUT,
    MALFORMED_JSON,
    MISSING_SCHEMA_VERSION,
    UNSUPPORTED_SCHEMA_VERSION,
    INVALID_FIELD_TYPE,
    UNKNOWN_FIELD,
    INVALID_PACKAGE_NAME,
    DUPLICATE_PACKAGE,
    UNKNOWN_MODE,
    INVALID_PAUSE_WINDOW,
    TOO_MANY_RULES,
}

/** Result of decoding versioned [KeyboardPolicyRules] JSON without leaking package names or raw JSON. */
sealed interface KeyboardPolicyDecodeResult {
    data class Success(val rules: KeyboardPolicyRules) : KeyboardPolicyDecodeResult {
        override fun toString(): String = "KeyboardPolicyDecodeResult.Success($rules)"
    }

    data class Failure(val error: KeyboardPolicyCodecError) : KeyboardPolicyDecodeResult {
        override fun toString(): String = "KeyboardPolicyDecodeResult.Failure($error)"
    }
}

/**
 * Deterministic, versioned JSON codec (`schemaVersion = 1`) for [KeyboardPolicyRules].
 * Rejects unknown versions, unknown fields, malformed package names, duplicate packages, invalid
 * pause windows, and rule sets exceeding [KeyboardPolicyRules.MAX_RULES].
 */
object KeyboardPolicyCodec {

    const val SCHEMA_VERSION = 1

    private const val MODE_ENABLED = "ENABLED"
    private const val MODE_VISIT_ONLY = "VISIT_ONLY"
    private const val MODE_PAUSED_UNTIL = "PAUSED_UNTIL"
    private const val MODE_BLOCKED = "BLOCKED"

    private val rootAllowedFields = setOf("schemaVersion", "rules")
    private val ruleAllowedFields = setOf("packageName", "mode", "untilEpochMillis", "pausedAtEpochMillis")

    private val json = Json {
        encodeDefaults = true
    }

    @Serializable
    private data class WireRuleV1(
        val packageName: String,
        val mode: String,
        val untilEpochMillis: Long? = null,
        val pausedAtEpochMillis: Long? = null,
    )

    @Serializable
    private data class WirePolicyV1(
        val schemaVersion: Int,
        val rules: List<WireRuleV1>,
    )

    /** Serializes [rules] to compact, deterministic schema-v1 JSON sorted by package name. */
    fun encode(rules: KeyboardPolicyRules): String {
        val wireRules = rules.allRules().map { rule ->
            when (val mode = rule.mode) {
                AppKeyboardMode.Enabled -> WireRuleV1(rule.packageName, MODE_ENABLED)
                AppKeyboardMode.VisitOnly -> WireRuleV1(rule.packageName, MODE_VISIT_ONLY)
                AppKeyboardMode.Blocked -> WireRuleV1(rule.packageName, MODE_BLOCKED)
                is AppKeyboardMode.PausedUntil -> WireRuleV1(
                    packageName = rule.packageName,
                    mode = MODE_PAUSED_UNTIL,
                    untilEpochMillis = mode.untilEpochMillis,
                    pausedAtEpochMillis = mode.pausedAtEpochMillis,
                )
            }
        }
        return json.encodeToString(WirePolicyV1.serializer(), WirePolicyV1(SCHEMA_VERSION, wireRules))
    }

    /** Strictly decodes schema-v1 JSON into [KeyboardPolicyRules]. */
    fun decode(raw: String): KeyboardPolicyDecodeResult {
        if (raw.isBlank()) return KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.EMPTY_INPUT)

        val root: JsonElement = try {
            json.parseToJsonElement(raw)
        } catch (_: SerializationException) {
            return KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.MALFORMED_JSON)
        } catch (_: IllegalArgumentException) {
            return KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.MALFORMED_JSON)
        }

        val obj = root as? JsonObject
            ?: return KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.MALFORMED_JSON)

        val versionElement = obj["schemaVersion"]
            ?: return KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.MISSING_SCHEMA_VERSION)
        val versionPrimitive = versionElement as? JsonPrimitive
            ?: return KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.INVALID_FIELD_TYPE)
        if (versionPrimitive.isString) {
            return KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.INVALID_FIELD_TYPE)
        }
        val version = versionPrimitive.intOrNull
            ?: return KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.INVALID_FIELD_TYPE)
        if (version != SCHEMA_VERSION) {
            return KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.UNSUPPORTED_SCHEMA_VERSION)
        }

        if (obj.keys.any { it !in rootAllowedFields }) {
            return KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.UNKNOWN_FIELD)
        }

        val rulesElement = obj["rules"] ?: return KeyboardPolicyDecodeResult.Success(KeyboardPolicyRules.EMPTY)
        val rulesArray = rulesElement as? JsonArray
            ?: return KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.INVALID_FIELD_TYPE)
        if (rulesArray.size > KeyboardPolicyRules.MAX_RULES) {
            return KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.TOO_MANY_RULES)
        }

        val parsed = ArrayList<AppKeyboardRule>(rulesArray.size)
        val seenPackages = HashSet<String>(rulesArray.size)

        for (item in rulesArray) {
            val ruleObj = item as? JsonObject
                ?: return KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.INVALID_FIELD_TYPE)
            if (ruleObj.keys.any { it !in ruleAllowedFields }) {
                return KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.UNKNOWN_FIELD)
            }

            val rawPkg = stringField(ruleObj, "packageName")
                ?: return KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.INVALID_FIELD_TYPE)
            val normalizedPkg = PackageNames.normalizeOrNull(rawPkg)
                ?: return KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.INVALID_PACKAGE_NAME)
            if (!seenPackages.add(normalizedPkg)) {
                return KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.DUPLICATE_PACKAGE)
            }

            val rawMode = stringField(ruleObj, "mode")
                ?: return KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.INVALID_FIELD_TYPE)

            val until = optionalLongField(ruleObj, "untilEpochMillis")
                ?: return KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.INVALID_FIELD_TYPE)
            val pausedAt = optionalLongField(ruleObj, "pausedAtEpochMillis")
                ?: return KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.INVALID_FIELD_TYPE)

            val mode = when (rawMode) {
                MODE_ENABLED -> {
                    if (until.value != null || pausedAt.value != null) {
                        return KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.INVALID_PAUSE_WINDOW)
                    }
                    AppKeyboardMode.Enabled
                }

                MODE_VISIT_ONLY -> {
                    if (until.value != null || pausedAt.value != null) {
                        return KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.INVALID_PAUSE_WINDOW)
                    }
                    AppKeyboardMode.VisitOnly
                }

                MODE_BLOCKED -> {
                    if (until.value != null || pausedAt.value != null) {
                        return KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.INVALID_PAUSE_WINDOW)
                    }
                    AppKeyboardMode.Blocked
                }

                MODE_PAUSED_UNTIL -> {
                    val untilMs = until.value
                        ?: return KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.INVALID_PAUSE_WINDOW)
                    val pausedAtMs = pausedAt.value
                    if (untilMs <= 0L || (pausedAtMs != null && (pausedAtMs < 0L || untilMs <= pausedAtMs))) {
                        return KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.INVALID_PAUSE_WINDOW)
                    }
                    AppKeyboardMode.PausedUntil(untilEpochMillis = untilMs, pausedAtEpochMillis = pausedAtMs)
                }

                else -> return KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.UNKNOWN_MODE)
            }

            parsed += AppKeyboardRule(normalizedPkg, mode)
        }

        return KeyboardPolicyDecodeResult.Success(KeyboardPolicyRules.of(parsed))
    }

    private fun stringField(obj: JsonObject, key: String): String? {
        val prim = obj[key] as? JsonPrimitive ?: return null
        return if (prim.isString) prim.content else null
    }

    private class OptionalLong(val value: Long?)

    /** Returns null on invalid type; returns OptionalLong(null) when key is absent or JSON null. */
    private fun optionalLongField(obj: JsonObject, key: String): OptionalLong? {
        val element = obj[key] ?: return OptionalLong(null)
        if (element is JsonNull) return OptionalLong(null)
        val prim = element as? JsonPrimitive ?: return null
        if (prim.isString) return null
        val parsed = prim.longOrNull ?: return null
        return OptionalLong(parsed)
    }
}
