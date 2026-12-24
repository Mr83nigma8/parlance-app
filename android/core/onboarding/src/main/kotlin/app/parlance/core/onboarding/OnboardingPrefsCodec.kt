package app.parlance.core.onboarding

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

/** Error categories returned when decoding persisted onboarding preferences fails. */
enum class OnboardingCodecError {
    EMPTY_INPUT,
    MALFORMED_JSON,
    MISSING_SCHEMA_VERSION,
    UNSUPPORTED_SCHEMA_VERSION,
    INVALID_FIELD_TYPE,
    UNKNOWN_FIELD,
    UNKNOWN_STEP,
    DUPLICATE_STEP,
}

/** Result of decoding versioned [OnboardingPrefs] JSON without leaking raw input in errors. */
sealed interface OnboardingDecodeResult {
    data class Success(val prefs: OnboardingPrefs) : OnboardingDecodeResult {
        override fun toString(): String = "OnboardingDecodeResult.Success($prefs)"
    }

    data class Failure(val error: OnboardingCodecError) : OnboardingDecodeResult {
        override fun toString(): String = "OnboardingDecodeResult.Failure($error)"
    }
}

/**
 * Deterministic, versioned JSON codec (`schemaVersion = 1`) for [OnboardingPrefs].
 * Rejects unknown schema versions, unknown fields, duplicate entries, and unknown steps cleanly.
 */
object OnboardingPrefsCodec {

    const val SCHEMA_VERSION = 1

    private val allowedFields = setOf("schemaVersion", "skippedSteps", "dismissed", "completedOnce")
    private val stepsByName = OnboardingStep.entries.associateBy { it.name }

    private val json = Json {
        encodeDefaults = true
    }

    @Serializable
    private data class WirePrefsV1(
        val schemaVersion: Int,
        val skippedSteps: List<String>,
        val dismissed: Boolean,
        val completedOnce: Boolean,
    )

    /** Serializes [prefs] to compact, deterministic schema-v1 JSON with canonically ordered steps. */
    fun encode(prefs: OnboardingPrefs): String {
        val ordered = OnboardingStep.entries
            .filter { it in prefs.skippedSteps }
            .map { it.name }
        val wire = WirePrefsV1(
            schemaVersion = SCHEMA_VERSION,
            skippedSteps = ordered,
            dismissed = prefs.dismissed,
            completedOnce = prefs.completedOnce,
        )
        return json.encodeToString(WirePrefsV1.serializer(), wire)
    }

    /** Strictly decodes schema-v1 JSON into [OnboardingPrefs], returning a typed failure on errors. */
    fun decode(raw: String): OnboardingDecodeResult {
        if (raw.isBlank()) return OnboardingDecodeResult.Failure(OnboardingCodecError.EMPTY_INPUT)

        val root: JsonElement = try {
            json.parseToJsonElement(raw)
        } catch (_: SerializationException) {
            return OnboardingDecodeResult.Failure(OnboardingCodecError.MALFORMED_JSON)
        } catch (_: IllegalArgumentException) {
            return OnboardingDecodeResult.Failure(OnboardingCodecError.MALFORMED_JSON)
        }

        val obj = root as? JsonObject
            ?: return OnboardingDecodeResult.Failure(OnboardingCodecError.MALFORMED_JSON)

        val versionElement = obj["schemaVersion"]
            ?: return OnboardingDecodeResult.Failure(OnboardingCodecError.MISSING_SCHEMA_VERSION)
        val versionPrimitive = versionElement as? JsonPrimitive
            ?: return OnboardingDecodeResult.Failure(OnboardingCodecError.INVALID_FIELD_TYPE)
        if (versionPrimitive.isString) {
            return OnboardingDecodeResult.Failure(OnboardingCodecError.INVALID_FIELD_TYPE)
        }
        val version = versionPrimitive.intOrNull
            ?: return OnboardingDecodeResult.Failure(OnboardingCodecError.INVALID_FIELD_TYPE)
        if (version != SCHEMA_VERSION) {
            return OnboardingDecodeResult.Failure(OnboardingCodecError.UNSUPPORTED_SCHEMA_VERSION)
        }

        if (obj.keys.any { it !in allowedFields }) {
            return OnboardingDecodeResult.Failure(OnboardingCodecError.UNKNOWN_FIELD)
        }

        val dismissed = parseBooleanField(obj, "dismissed", defaultValue = false)
            ?: return OnboardingDecodeResult.Failure(OnboardingCodecError.INVALID_FIELD_TYPE)
        val completedOnce = parseBooleanField(obj, "completedOnce", defaultValue = false)
            ?: return OnboardingDecodeResult.Failure(OnboardingCodecError.INVALID_FIELD_TYPE)

        val skippedElement = obj["skippedSteps"]
        val skippedSteps = if (skippedElement == null) {
            emptySet()
        } else {
            val array = skippedElement as? JsonArray
                ?: return OnboardingDecodeResult.Failure(OnboardingCodecError.INVALID_FIELD_TYPE)
            val parsed = LinkedHashSet<OnboardingStep>(array.size)
            for (item in array) {
                val prim = item as? JsonPrimitive
                    ?: return OnboardingDecodeResult.Failure(OnboardingCodecError.INVALID_FIELD_TYPE)
                if (!prim.isString) {
                    return OnboardingDecodeResult.Failure(OnboardingCodecError.INVALID_FIELD_TYPE)
                }
                val step = stepsByName[prim.content]
                    ?: return OnboardingDecodeResult.Failure(OnboardingCodecError.UNKNOWN_STEP)
                if (!parsed.add(step)) {
                    return OnboardingDecodeResult.Failure(OnboardingCodecError.DUPLICATE_STEP)
                }
            }
            parsed
        }

        return OnboardingDecodeResult.Success(
            OnboardingPrefs(
                skippedSteps = skippedSteps,
                dismissed = dismissed,
                completedOnce = completedOnce,
            ),
        )
    }

    private fun parseBooleanField(
        obj: JsonObject,
        name: String,
        defaultValue: Boolean,
    ): Boolean? {
        val element = obj[name] ?: return defaultValue
        val prim = element as? JsonPrimitive ?: return null
        if (prim.isString) return null
        return prim.booleanOrNull
    }
}
