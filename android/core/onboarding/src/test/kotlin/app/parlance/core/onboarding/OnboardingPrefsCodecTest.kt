package app.parlance.core.onboarding

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** TEST DATA. Synthetic onboarding preference payloads for versioned JSON codec verification. */
class OnboardingPrefsCodecTest {

    @Test fun roundTripsDefaultPrefs() {
        val encoded = OnboardingPrefsCodec.encode(OnboardingPrefs())
        assertEquals(OnboardingDecodeResult.Success(OnboardingPrefs()), OnboardingPrefsCodec.decode(encoded))
    }

    @Test fun roundTripsSingleSkippedStepAndFlags() {
        val prefs = OnboardingPrefs(
            skippedSteps = setOf(OnboardingStep.ASSIST_BUBBLE),
            dismissed = true,
            completedOnce = false,
        )
        val encoded = OnboardingPrefsCodec.encode(prefs)
        assertEquals(OnboardingDecodeResult.Success(prefs), OnboardingPrefsCodec.decode(encoded))
    }

    @Test fun roundTripsAllSkippedStepsAndCompletedFlag() {
        val prefs = OnboardingPrefs(
            skippedSteps = OnboardingStep.entries.toSet(),
            dismissed = true,
            completedOnce = true,
        )
        val encoded = OnboardingPrefsCodec.encode(prefs)
        assertEquals(OnboardingDecodeResult.Success(prefs), OnboardingPrefsCodec.decode(encoded))
    }

    @Test fun encodingIsDeterministicRegardlessOfSkippedSetInsertionOrder() {
        val forward = OnboardingPrefs(
            skippedSteps = linkedSetOf(
                OnboardingStep.GEMINI_KEY,
                OnboardingStep.ASSIST_BUBBLE,
                OnboardingStep.PARLANCE_KEYBOARD,
                OnboardingStep.FIRST_PERSON,
            ),
        )
        val reverse = OnboardingPrefs(
            skippedSteps = linkedSetOf(
                OnboardingStep.FIRST_PERSON,
                OnboardingStep.PARLANCE_KEYBOARD,
                OnboardingStep.ASSIST_BUBBLE,
                OnboardingStep.GEMINI_KEY,
            ),
        )
        assertEquals(OnboardingPrefsCodec.encode(forward), OnboardingPrefsCodec.encode(reverse))
    }

    @Test fun encodedPayloadIncludesSchemaVersionOneAndAllFields() {
        val encoded = OnboardingPrefsCodec.encode(OnboardingPrefs())
        assertTrue(encoded.contains("\"schemaVersion\":1"))
        assertTrue(encoded.contains("\"skippedSteps\":[]"))
        assertTrue(encoded.contains("\"dismissed\":false"))
        assertTrue(encoded.contains("\"completedOnce\":false"))
    }

    @Test fun decodesMinimalV1PayloadWithDefaults() {
        val result = OnboardingPrefsCodec.decode("""{"schemaVersion":1}""")
        assertEquals(OnboardingDecodeResult.Success(OnboardingPrefs()), result)
    }

    @Test fun decodesReorderedSkippedStepsFromExternalV1Json() {
        val raw = """{"schemaVersion":1,"skippedSteps":["FIRST_PERSON","GEMINI_KEY"],"dismissed":false,"completedOnce":true}"""
        val expected = OnboardingPrefs(
            skippedSteps = setOf(OnboardingStep.GEMINI_KEY, OnboardingStep.FIRST_PERSON),
            dismissed = false,
            completedOnce = true,
        )
        assertEquals(OnboardingDecodeResult.Success(expected), OnboardingPrefsCodec.decode(raw))
    }

    @Test fun rejectsEmptyAndBlankInput() {
        assertEquals(OnboardingDecodeResult.Failure(OnboardingCodecError.EMPTY_INPUT), OnboardingPrefsCodec.decode(""))
        assertEquals(OnboardingDecodeResult.Failure(OnboardingCodecError.EMPTY_INPUT), OnboardingPrefsCodec.decode("   \n\t "))
    }

    @Test fun rejectsMalformedJsonAndNonObjectRoots() {
        val badInputs = listOf(
            "{not json",
            """{"schemaVersion":1""",
            "[]",
            "123",
            "\"hello\"",
            "true",
            "null",
            """{"schemaVersion":1} trailing""",
        )
        for (raw in badInputs) {
            assertEquals(
                "Input [$raw] must fail with MALFORMED_JSON",
                OnboardingDecodeResult.Failure(OnboardingCodecError.MALFORMED_JSON),
                OnboardingPrefsCodec.decode(raw),
            )
        }
    }

    @Test fun rejectsMissingSchemaVersion() {
        val raw = """{"skippedSteps":[],"dismissed":false,"completedOnce":false}"""
        assertEquals(
            OnboardingDecodeResult.Failure(OnboardingCodecError.MISSING_SCHEMA_VERSION),
            OnboardingPrefsCodec.decode(raw),
        )
    }

    @Test fun rejectsUnsupportedSchemaVersions() {
        for (version in listOf(-1, 0, 2, 99)) {
            val raw = """{"schemaVersion":$version,"skippedSteps":[],"dismissed":false,"completedOnce":false}"""
            assertEquals(
                "Version $version must be rejected",
                OnboardingDecodeResult.Failure(OnboardingCodecError.UNSUPPORTED_SCHEMA_VERSION),
                OnboardingPrefsCodec.decode(raw),
            )
        }
    }

    @Test fun rejectsNonIntegerSchemaVersionTypes() {
        val badVersions = listOf("\"1\"", "1.5", "true", "null", "[]", "{}")
        for (value in badVersions) {
            val raw = """{"schemaVersion":$value}"""
            assertEquals(
                "schemaVersion=$value must fail with INVALID_FIELD_TYPE",
                OnboardingDecodeResult.Failure(OnboardingCodecError.INVALID_FIELD_TYPE),
                OnboardingPrefsCodec.decode(raw),
            )
        }
    }

    @Test fun rejectsInvalidBooleanFieldTypes() {
        val badPayloads = listOf(
            """{"schemaVersion":1,"dismissed":"true"}""",
            """{"schemaVersion":1,"dismissed":1}""",
            """{"schemaVersion":1,"dismissed":null}""",
            """{"schemaVersion":1,"completedOnce":"false"}""",
            """{"schemaVersion":1,"completedOnce":[]}""",
        )
        for (raw in badPayloads) {
            assertEquals(
                "Payload [$raw] must fail with INVALID_FIELD_TYPE",
                OnboardingDecodeResult.Failure(OnboardingCodecError.INVALID_FIELD_TYPE),
                OnboardingPrefsCodec.decode(raw),
            )
        }
    }

    @Test fun rejectsInvalidSkippedStepsFieldTypes() {
        val badPayloads = listOf(
            """{"schemaVersion":1,"skippedSteps":"GEMINI_KEY"}""",
            """{"schemaVersion":1,"skippedSteps":{}}""",
            """{"schemaVersion":1,"skippedSteps":null}""",
            """{"schemaVersion":1,"skippedSteps":[1]}""",
            """{"schemaVersion":1,"skippedSteps":[true]}""",
            """{"schemaVersion":1,"skippedSteps":[null]}""",
        )
        for (raw in badPayloads) {
            assertEquals(
                "Payload [$raw] must fail with INVALID_FIELD_TYPE",
                OnboardingDecodeResult.Failure(OnboardingCodecError.INVALID_FIELD_TYPE),
                OnboardingPrefsCodec.decode(raw),
            )
        }
    }

    @Test fun rejectsUnknownFields() {
        val raw = """{"schemaVersion":1,"skippedSteps":[],"dismissed":false,"completedOnce":false,"apiKey":"TEST-SECRET-KEY"}"""
        val result = OnboardingPrefsCodec.decode(raw)
        assertEquals(OnboardingDecodeResult.Failure(OnboardingCodecError.UNKNOWN_FIELD), result)
        assertFalse(result.toString().contains("TEST-SECRET-KEY"))
    }

    @Test fun rejectsUnknownStepNamesIncludingWrongCase() {
        for (badStep in listOf("SIGN_IN", "AGE_GATE", "gemini_key", "")) {
            val raw = """{"schemaVersion":1,"skippedSteps":["$badStep"]}"""
            val result = OnboardingPrefsCodec.decode(raw)
            assertEquals(
                "Step [$badStep] must fail with UNKNOWN_STEP",
                OnboardingDecodeResult.Failure(OnboardingCodecError.UNKNOWN_STEP),
                result,
            )
            assertFalse(result.toString().contains("SIGN_IN"))
        }
    }

    @Test fun rejectsDuplicateSteps() {
        val raw = """{"schemaVersion":1,"skippedSteps":["ASSIST_BUBBLE","ASSIST_BUBBLE"]}"""
        assertEquals(
            OnboardingDecodeResult.Failure(OnboardingCodecError.DUPLICATE_STEP),
            OnboardingPrefsCodec.decode(raw),
        )
    }

    @Test fun failureToStringNeverLeaksRawMalformedContent() {
        val secret = "TEST-DATA-SENSITIVE-TOKEN-999"
        val result = OnboardingPrefsCodec.decode("{$secret")
        assertEquals(OnboardingDecodeResult.Failure(OnboardingCodecError.MALFORMED_JSON), result)
        assertFalse(result.toString().contains(secret))
    }

    @Test fun successToStringPrintsSummaryCountsOnly() {
        val result = OnboardingPrefsCodec.decode(
            OnboardingPrefsCodec.encode(
                OnboardingPrefs(skippedSteps = setOf(OnboardingStep.FIRST_PERSON), dismissed = true),
            ),
        )
        assertTrue(result is OnboardingDecodeResult.Success)
        assertTrue(result.toString().contains("skipped=1"))
        assertTrue(result.toString().contains("dismissed=true"))
    }

    @Test fun roundTripPreservesEvaluationPlanExactly() {
        val prefs = OnboardingPrefs(
            skippedSteps = setOf(OnboardingStep.PARLANCE_KEYBOARD),
            dismissed = false,
            completedOnce = false,
        )
        val decoded = (OnboardingPrefsCodec.decode(OnboardingPrefsCodec.encode(prefs)) as OnboardingDecodeResult.Success).prefs
        val caps = DeviceCapabilities(hasGeminiKey = true, canDrawOverlays = true, isSideloaded = true)
        assertEquals(OnboardingEngine.evaluate(caps, prefs), OnboardingEngine.evaluate(caps, decoded))
    }
}
