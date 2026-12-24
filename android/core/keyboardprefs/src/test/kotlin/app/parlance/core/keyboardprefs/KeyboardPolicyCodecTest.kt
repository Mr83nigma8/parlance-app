package app.parlance.core.keyboardprefs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** TEST DATA. Synthetic package names and JSON payloads for versioned codec testing. */
class KeyboardPolicyCodecTest {

    @Test fun roundTripsEmptyRules() {
        val encoded = KeyboardPolicyCodec.encode(KeyboardPolicyRules.EMPTY)
        assertEquals(
            KeyboardPolicyDecodeResult.Success(KeyboardPolicyRules.EMPTY),
            KeyboardPolicyCodec.decode(encoded),
        )
    }

    @Test fun roundTripsAllFourModesIncludingPauseWithAndWithoutStart() {
        val rules = KeyboardPolicyRules.EMPTY
            .setRule("com.example.chat", AppKeyboardMode.Enabled)
            .setRule("com.example.dating", AppKeyboardMode.VisitOnly)
            .setRule("com.example.bank", AppKeyboardMode.Blocked)
            .setRule("com.example.paused_full", AppKeyboardMode.PausedUntil(untilEpochMillis = 90_000L, pausedAtEpochMillis = 30_000L))
            .setRule("com.example.paused_end_only", AppKeyboardMode.PausedUntil(untilEpochMillis = 80_000L))

        val encoded = KeyboardPolicyCodec.encode(rules)
        assertEquals(KeyboardPolicyDecodeResult.Success(rules), KeyboardPolicyCodec.decode(encoded))
    }

    @Test fun encodingIsDeterministicRegardlessOfInsertionOrder() {
        val first = KeyboardPolicyRules.EMPTY
            .setRule("com.example.alpha", AppKeyboardMode.Enabled)
            .setRule("com.example.beta", AppKeyboardMode.VisitOnly)
            .setRule("com.example.gamma", AppKeyboardMode.Blocked)
        val second = KeyboardPolicyRules.EMPTY
            .setRule("com.example.gamma", AppKeyboardMode.Blocked)
            .setRule("com.example.alpha", AppKeyboardMode.Enabled)
            .setRule("com.example.beta", AppKeyboardMode.VisitOnly)

        assertEquals(KeyboardPolicyCodec.encode(first), KeyboardPolicyCodec.encode(second))
    }

    @Test fun encodedPayloadContainsSchemaVersionOne() {
        val encoded = KeyboardPolicyCodec.encode(KeyboardPolicyRules.EMPTY)
        assertTrue(encoded.contains("\"schemaVersion\":1"))
        assertTrue(encoded.contains("\"rules\":[]"))
    }

    @Test fun decodesMinimalV1JsonAsEmptyRules() {
        val result = KeyboardPolicyCodec.decode("""{"schemaVersion":1}""")
        assertEquals(KeyboardPolicyDecodeResult.Success(KeyboardPolicyRules.EMPTY), result)
    }

    @Test fun normalizesPackageNamesDuringDecode() {
        val raw = """{"schemaVersion":1,"rules":[{"packageName":"  COM.Example.Chat ","mode":"VISIT_ONLY"}]}"""
        val expected = KeyboardPolicyRules.EMPTY.setRule("com.example.chat", AppKeyboardMode.VisitOnly)
        assertEquals(KeyboardPolicyDecodeResult.Success(expected), KeyboardPolicyCodec.decode(raw))
    }

    @Test fun rejectsEmptyAndBlankInput() {
        assertEquals(KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.EMPTY_INPUT), KeyboardPolicyCodec.decode(""))
        assertEquals(KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.EMPTY_INPUT), KeyboardPolicyCodec.decode(" \n\t "))
    }

    @Test fun rejectsMalformedJsonAndNonObjectRoots() {
        val badInputs = listOf(
            "{broken",
            """{"schemaVersion":1""",
            "[]",
            "42",
            "\"text\"",
            "false",
            "null",
            """{"schemaVersion":1} extra""",
        )
        for (raw in badInputs) {
            assertEquals(
                "Input [$raw] must fail with MALFORMED_JSON",
                KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.MALFORMED_JSON),
                KeyboardPolicyCodec.decode(raw),
            )
        }
    }

    @Test fun rejectsMissingSchemaVersion() {
        val raw = """{"rules":[]}"""
        assertEquals(
            KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.MISSING_SCHEMA_VERSION),
            KeyboardPolicyCodec.decode(raw),
        )
    }

    @Test fun rejectsUnsupportedSchemaVersions() {
        for (version in listOf(-1, 0, 2, 100)) {
            val raw = """{"schemaVersion":$version,"rules":[]}"""
            assertEquals(
                KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.UNSUPPORTED_SCHEMA_VERSION),
                KeyboardPolicyCodec.decode(raw),
            )
        }
    }

    @Test fun rejectsInvalidFieldTypes() {
        val badPayloads = listOf(
            """{"schemaVersion":"1","rules":[]}""",
            """{"schemaVersion":1.5,"rules":[]}""",
            """{"schemaVersion":true,"rules":[]}""",
            """{"schemaVersion":1,"rules":{}}""",
            """{"schemaVersion":1,"rules":[123]}""",
            """{"schemaVersion":1,"rules":[{"packageName":123,"mode":"BLOCKED"}]}""",
            """{"schemaVersion":1,"rules":[{"packageName":"com.example.chat","mode":123}]}""",
            """{"schemaVersion":1,"rules":[{"packageName":"com.example.chat","mode":"PAUSED_UNTIL","untilEpochMillis":"1000"}]}""",
            """{"schemaVersion":1,"rules":[{"packageName":"com.example.chat","mode":"PAUSED_UNTIL","untilEpochMillis":1000.5}]}""",
            """{"schemaVersion":1,"rules":[{"packageName":"com.example.chat","mode":"PAUSED_UNTIL","untilEpochMillis":1000,"pausedAtEpochMillis":"500"}]}""",
        )
        for (raw in badPayloads) {
            assertEquals(
                "Payload [$raw] must fail with INVALID_FIELD_TYPE",
                KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.INVALID_FIELD_TYPE),
                KeyboardPolicyCodec.decode(raw),
            )
        }
    }

    @Test fun rejectsUnknownRootAndRuleFields() {
        val unknownRoot = """{"schemaVersion":1,"rules":[],"extraField":true}"""
        val unknownRule = """{"schemaVersion":1,"rules":[{"packageName":"com.example.chat","mode":"BLOCKED","note":"secret"}]}"""
        assertEquals(
            KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.UNKNOWN_FIELD),
            KeyboardPolicyCodec.decode(unknownRoot),
        )
        assertEquals(
            KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.UNKNOWN_FIELD),
            KeyboardPolicyCodec.decode(unknownRule),
        )
    }

    @Test fun rejectsMalformedPackageNamesInJson() {
        val badPackages = listOf("", "single", ".com.example", "com..example", "com.example.bad/app")
        for (pkg in badPackages) {
            val raw = """{"schemaVersion":1,"rules":[{"packageName":"$pkg","mode":"BLOCKED"}]}"""
            assertEquals(
                "Package [$pkg] must fail with INVALID_PACKAGE_NAME",
                KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.INVALID_PACKAGE_NAME),
                KeyboardPolicyCodec.decode(raw),
            )
        }
    }

    @Test fun rejectsDuplicatePackagesIncludingCaseInsensitiveDuplicates() {
        val raw = """{"schemaVersion":1,"rules":[
            {"packageName":"com.example.chat","mode":"ENABLED"},
            {"packageName":"COM.EXAMPLE.CHAT","mode":"BLOCKED"}
        ]}"""
        assertEquals(
            KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.DUPLICATE_PACKAGE),
            KeyboardPolicyCodec.decode(raw),
        )
    }

    @Test fun rejectsUnknownModes() {
        for (mode in listOf("enabled", "ALLOW", "SILENT", "")) {
            val raw = """{"schemaVersion":1,"rules":[{"packageName":"com.example.chat","mode":"$mode"}]}"""
            assertEquals(
                "Mode [$mode] must fail with UNKNOWN_MODE",
                KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.UNKNOWN_MODE),
                KeyboardPolicyCodec.decode(raw),
            )
        }
    }

    @Test fun rejectsInvalidPauseWindowsOnPausedUntilMode() {
        val badPauses = listOf(
            """{"schemaVersion":1,"rules":[{"packageName":"com.example.chat","mode":"PAUSED_UNTIL"}]}""",
            """{"schemaVersion":1,"rules":[{"packageName":"com.example.chat","mode":"PAUSED_UNTIL","untilEpochMillis":0}]}""",
            """{"schemaVersion":1,"rules":[{"packageName":"com.example.chat","mode":"PAUSED_UNTIL","untilEpochMillis":-10}]}""",
            """{"schemaVersion":1,"rules":[{"packageName":"com.example.chat","mode":"PAUSED_UNTIL","untilEpochMillis":1000,"pausedAtEpochMillis":-1}]}""",
            """{"schemaVersion":1,"rules":[{"packageName":"com.example.chat","mode":"PAUSED_UNTIL","untilEpochMillis":1000,"pausedAtEpochMillis":1000}]}""",
            """{"schemaVersion":1,"rules":[{"packageName":"com.example.chat","mode":"PAUSED_UNTIL","untilEpochMillis":1000,"pausedAtEpochMillis":2000}]}""",
        )
        for (raw in badPauses) {
            assertEquals(
                "Payload [$raw] must fail with INVALID_PAUSE_WINDOW",
                KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.INVALID_PAUSE_WINDOW),
                KeyboardPolicyCodec.decode(raw),
            )
        }
    }

    @Test fun rejectsPauseTimestampsAttachedToNonPauseModes() {
        val badPayloads = listOf(
            """{"schemaVersion":1,"rules":[{"packageName":"com.example.chat","mode":"ENABLED","untilEpochMillis":5000}]}""",
            """{"schemaVersion":1,"rules":[{"packageName":"com.example.chat","mode":"VISIT_ONLY","pausedAtEpochMillis":1000}]}""",
            """{"schemaVersion":1,"rules":[{"packageName":"com.example.chat","mode":"BLOCKED","untilEpochMillis":5000}]}""",
        )
        for (raw in badPayloads) {
            assertEquals(
                "Payload [$raw] must fail with INVALID_PAUSE_WINDOW",
                KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.INVALID_PAUSE_WINDOW),
                KeyboardPolicyCodec.decode(raw),
            )
        }
    }

    @Test fun acceptsTwoHundredRulesAndRejectsTwoHundredFirst() {
        var maxRules = KeyboardPolicyRules.EMPTY
        for (i in 1..KeyboardPolicyRules.MAX_RULES) {
            maxRules = maxRules.setRule("com.example.app_$i", AppKeyboardMode.VisitOnly)
        }
        val encoded = KeyboardPolicyCodec.encode(maxRules)
        assertEquals(KeyboardPolicyDecodeResult.Success(maxRules), KeyboardPolicyCodec.decode(encoded))

        val entries = (1..201).joinToString(",") {
            """{"packageName":"com.example.app_$it","mode":"BLOCKED"}"""
        }
        val oversized = """{"schemaVersion":1,"rules":[$entries]}"""
        assertEquals(
            KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.TOO_MANY_RULES),
            KeyboardPolicyCodec.decode(oversized),
        )
    }

    @Test fun decodeResultToStringNeverLeaksPackageNamesOrRawInput() {
        val secretPkg = "com.example.privatebank"
        val rules = KeyboardPolicyRules.EMPTY.setRule(secretPkg, AppKeyboardMode.Blocked)
        val ok = KeyboardPolicyCodec.decode(KeyboardPolicyCodec.encode(rules))
        assertTrue(ok is KeyboardPolicyDecodeResult.Success)
        assertFalse(ok.toString().contains(secretPkg))
        assertTrue(ok.toString().contains("count=1"))

        val bad = KeyboardPolicyCodec.decode("{$secretPkg")
        assertEquals(KeyboardPolicyDecodeResult.Failure(KeyboardPolicyCodecError.MALFORMED_JSON), bad)
        assertFalse(bad.toString().contains(secretPkg))
    }

    @Test fun roundTripPreservesPolicyDecisionsExactly() {
        val rules = KeyboardPolicyRules.EMPTY
            .setRule("com.example.chat", AppKeyboardMode.VisitOnly)
            .setRule("com.example.bank", AppKeyboardMode.Enabled)
            .pauseFor("com.example.dating", nowEpochMillis = 10_000L, durationMillis = 5_000L)

        val decoded = (KeyboardPolicyCodec.decode(KeyboardPolicyCodec.encode(rules)) as KeyboardPolicyDecodeResult.Success).rules
        val field = FieldPolicyInput()

        assertEquals(
            KeyboardPolicyEngine.evaluate("com.example.chat", field, rules, 12_000L),
            KeyboardPolicyEngine.evaluate("com.example.chat", field, decoded, 12_000L),
        )
        assertEquals(
            KeyboardPolicyEngine.evaluate("com.example.bank", field, rules, 12_000L),
            KeyboardPolicyEngine.evaluate("com.example.bank", field, decoded, 12_000L),
        )
        assertEquals(
            KeyboardPolicyEngine.evaluate("com.example.dating", field, rules, 12_000L),
            KeyboardPolicyEngine.evaluate("com.example.dating", field, decoded, 12_000L),
        )
        assertEquals(
            KeyboardPolicyEngine.evaluate("com.example.dating", field, rules, 9_000L),
            KeyboardPolicyEngine.evaluate("com.example.dating", field, decoded, 9_000L),
        )
    }
}
