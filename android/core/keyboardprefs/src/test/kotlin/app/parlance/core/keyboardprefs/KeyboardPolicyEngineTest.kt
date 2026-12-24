package app.parlance.core.keyboardprefs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** TEST DATA. All package identifiers and timestamps are invented for unit testing. */
class KeyboardPolicyEngineTest {

    private val ordinaryField = FieldPolicyInput()
    private val chatApp = "com.example.chat"
    private val bankApp = "com.example.bank"
    private val passwordApp = "com.example.vaultpass"
    private val authApp = "com.example.authy"
    private val walletApp = "com.example.wallet"

    @Test fun ordinaryAppWithOrdinaryFieldIsAllowedByDefault() {
        val decision = KeyboardPolicyEngine.evaluate(chatApp, ordinaryField)
        assertEquals(KeyboardDecision.AllowInsert(visitOnly = false), decision)
    }

    @Test fun passwordFieldRefusesEvenWhenAppIsExplicitlyEnabled() {
        val rules = KeyboardPolicyRules.EMPTY.setRule(chatApp, AppKeyboardMode.Enabled)
        val decision = KeyboardPolicyEngine.evaluate(chatApp, FieldPolicyInput(isPassword = true), rules)
        assertEquals(KeyboardDecision.RefuseSensitiveField(SensitiveFieldReason.PASSWORD), decision)
    }

    @Test fun webPasswordFieldRefusesEvenWhenAppIsExplicitlyEnabled() {
        val rules = KeyboardPolicyRules.EMPTY.setRule(chatApp, AppKeyboardMode.Enabled)
        val decision = KeyboardPolicyEngine.evaluate(chatApp, FieldPolicyInput(isWebPassword = true), rules)
        assertEquals(KeyboardDecision.RefuseSensitiveField(SensitiveFieldReason.WEB_PASSWORD), decision)
    }

    @Test fun otpFieldRefusesEvenWhenAppIsExplicitlyEnabled() {
        val rules = KeyboardPolicyRules.EMPTY.setRule(chatApp, AppKeyboardMode.Enabled)
        val decision = KeyboardPolicyEngine.evaluate(
            chatApp,
            FieldPolicyInput(isOtpOrVerificationCode = true),
            rules,
        )
        assertEquals(KeyboardDecision.RefuseSensitiveField(SensitiveFieldReason.OTP_OR_VERIFICATION_CODE), decision)
    }

    @Test fun creditCardFieldRefusesEvenWhenAppIsExplicitlyEnabled() {
        val rules = KeyboardPolicyRules.EMPTY.setRule(chatApp, AppKeyboardMode.Enabled)
        val decision = KeyboardPolicyEngine.evaluate(chatApp, FieldPolicyInput(isCreditCard = true), rules)
        assertEquals(KeyboardDecision.RefuseSensitiveField(SensitiveFieldReason.CREDIT_CARD), decision)
    }

    @Test fun numberOrPinFieldRefusesEvenWhenAppIsExplicitlyEnabled() {
        val rules = KeyboardPolicyRules.EMPTY.setRule(chatApp, AppKeyboardMode.Enabled)
        val decision = KeyboardPolicyEngine.evaluate(chatApp, FieldPolicyInput(isNumberOrPinOnly = true), rules)
        assertEquals(KeyboardDecision.RefuseSensitiveField(SensitiveFieldReason.NUMBER_OR_PIN_ONLY), decision)
    }

    @Test fun noPersonalizedLearningFieldRefusesEvenWhenAppIsVisitOnly() {
        val rules = KeyboardPolicyRules.EMPTY.setRule(chatApp, AppKeyboardMode.VisitOnly)
        val decision = KeyboardPolicyEngine.evaluate(
            chatApp,
            FieldPolicyInput(isNoPersonalizedLearning = true),
            rules,
        )
        assertEquals(KeyboardDecision.RefuseSensitiveField(SensitiveFieldReason.NO_PERSONALIZED_LEARNING), decision)
    }

    @Test fun sensitiveFieldPriorityIsDeterministicWhenMultipleFlagsSet() {
        val both = FieldPolicyInput(isPassword = true, isOtpOrVerificationCode = true, isNoPersonalizedLearning = true)
        assertEquals(
            KeyboardDecision.RefuseSensitiveField(SensitiveFieldReason.PASSWORD),
            KeyboardPolicyEngine.evaluate(chatApp, both),
        )
        val otpAndPin = FieldPolicyInput(isOtpOrVerificationCode = true, isNumberOrPinOnly = true)
        assertEquals(
            KeyboardDecision.RefuseSensitiveField(SensitiveFieldReason.OTP_OR_VERIFICATION_CODE),
            KeyboardPolicyEngine.evaluate(chatApp, otpAndPin),
        )
    }

    @Test fun sensitiveFieldGuardRunsEvenOnMalformedPackageName() {
        val decision = KeyboardPolicyEngine.evaluate("", FieldPolicyInput(isPassword = true))
        assertEquals(KeyboardDecision.RefuseSensitiveField(SensitiveFieldReason.PASSWORD), decision)
    }

    @Test fun visitOnlyRuleAllowsInsertWithVisitOnlyFlag() {
        val rules = KeyboardPolicyRules.EMPTY.setRule(chatApp, AppKeyboardMode.VisitOnly)
        assertEquals(
            KeyboardDecision.AllowInsert(visitOnly = true),
            KeyboardPolicyEngine.evaluate(chatApp, ordinaryField, rules),
        )
    }

    @Test fun blockedRuleRefusesOrdinaryApp() {
        val rules = KeyboardPolicyRules.EMPTY.setRule(chatApp, AppKeyboardMode.Blocked)
        assertEquals(
            KeyboardDecision.BlockedForApp,
            KeyboardPolicyEngine.evaluate(chatApp, ordinaryField, rules),
        )
    }

    @Test fun activePauseWindowRefusesInsertionUntilExpiry() {
        val start = 1_700_000_000_000L
        val duration = 3_600_000L
        val until = start + duration
        val rules = KeyboardPolicyRules.EMPTY.pauseFor(chatApp, start, duration)

        assertEquals(
            KeyboardDecision.PausedForApp(untilEpochMillis = until, clockRollbackDetected = false),
            KeyboardPolicyEngine.evaluate(chatApp, ordinaryField, rules, nowEpochMillis = start),
        )
        assertEquals(
            KeyboardDecision.PausedForApp(untilEpochMillis = until, clockRollbackDetected = false),
            KeyboardPolicyEngine.evaluate(chatApp, ordinaryField, rules, nowEpochMillis = until - 1L),
        )
    }

    @Test fun pauseExpiresAtExactEndTimestampAndAllowsOrdinaryApp() {
        val start = 1_700_000_000_000L
        val until = start + 60_000L
        val rules = KeyboardPolicyRules.EMPTY.pauseFor(chatApp, start, 60_000L)

        assertEquals(
            KeyboardDecision.AllowInsert(visitOnly = false),
            KeyboardPolicyEngine.evaluate(chatApp, ordinaryField, rules, nowEpochMillis = until),
        )
        assertEquals(
            KeyboardDecision.AllowInsert(visitOnly = false),
            KeyboardPolicyEngine.evaluate(chatApp, ordinaryField, rules, nowEpochMillis = until + 5_000L),
        )
    }

    @Test fun expiredPauseOnSensitiveAppFallsBackToDefaultSensitiveBlock() {
        val start = 1_700_000_000_000L
        val until = start + 60_000L
        val rules = KeyboardPolicyRules.EMPTY.pauseFor(bankApp, start, 60_000L)

        assertEquals(
            KeyboardDecision.BlockedDefaultSensitiveApp(SensitiveAppCategory.BANKING_AND_FINANCE),
            KeyboardPolicyEngine.evaluate(bankApp, ordinaryField, rules, nowEpochMillis = until),
        )
    }

    @Test fun clockRollbackKeepsPauseActiveConservativelyAndFlagsRollback() {
        val start = 1_700_000_000_000L
        val until = start + 3_600_000L
        val rules = KeyboardPolicyRules.EMPTY.pauseFor(chatApp, start, 3_600_000L)

        val decision = KeyboardPolicyEngine.evaluate(
            chatApp,
            ordinaryField,
            rules,
            nowEpochMillis = start - 10_000L,
        )
        assertEquals(
            KeyboardDecision.PausedForApp(untilEpochMillis = until, clockRollbackDetected = true),
            decision,
        )
    }

    @Test fun pauseWithoutStartTimestampStillEnforcesUntilBoundary() {
        val until = 500_000L
        val rules = KeyboardPolicyRules.EMPTY.setRule(chatApp, AppKeyboardMode.PausedUntil(until))
        assertEquals(
            KeyboardDecision.PausedForApp(untilEpochMillis = until, clockRollbackDetected = false),
            KeyboardPolicyEngine.evaluate(chatApp, ordinaryField, rules, nowEpochMillis = 499_999L),
        )
        assertEquals(
            KeyboardDecision.AllowInsert(visitOnly = false),
            KeyboardPolicyEngine.evaluate(chatApp, ordinaryField, rules, nowEpochMillis = 500_000L),
        )
    }

    @Test fun sensitiveAppClassifierBlocksBankingAppsByDefault() {
        val bankingApps = listOf(
            "com.example.bank",
            "com.example.mobilebanking",
            "org.example.creditunion",
            "com.example.pay",
            "com.example.mybank",
            "com.example.fintech",
        )
        for (pkg in bankingApps) {
            assertEquals(
                "Expected BANKING_AND_FINANCE for $pkg",
                KeyboardDecision.BlockedDefaultSensitiveApp(SensitiveAppCategory.BANKING_AND_FINANCE),
                KeyboardPolicyEngine.evaluate(pkg, ordinaryField),
            )
        }
    }

    @Test fun sensitiveAppClassifierBlocksPasswordManagersByDefault() {
        val passwordApps = listOf(
            "com.example.vaultpass",
            "com.example.password",
            "org.example.keepassdx",
            "com.example.passkey",
            "com.example.bitwarden",
        )
        for (pkg in passwordApps) {
            assertEquals(
                "Expected PASSWORD_MANAGER for $pkg",
                KeyboardDecision.BlockedDefaultSensitiveApp(SensitiveAppCategory.PASSWORD_MANAGER),
                KeyboardPolicyEngine.evaluate(pkg, ordinaryField),
            )
        }
    }

    @Test fun sensitiveAppClassifierBlocksAuthenticatorsByDefault() {
        val authApps = listOf(
            "com.example.authenticator",
            "com.example.authy",
            "org.example.totp",
            "com.example.mfa",
            "com.example.yubikey",
        )
        for (pkg in authApps) {
            assertEquals(
                "Expected AUTHENTICATOR_2FA for $pkg",
                KeyboardDecision.BlockedDefaultSensitiveApp(SensitiveAppCategory.AUTHENTICATOR_2FA),
                KeyboardPolicyEngine.evaluate(pkg, ordinaryField),
            )
        }
    }

    @Test fun sensitiveAppClassifierBlocksCryptoAndWalletAppsByDefault() {
        val walletApps = listOf(
            "com.example.wallet",
            "com.example.cryptowallet",
            "org.example.bitcoin",
            "com.example.metamask",
            "com.example.gpay",
        )
        for (pkg in walletApps) {
            assertEquals(
                "Expected CRYPTO_AND_WALLET for $pkg",
                KeyboardDecision.BlockedDefaultSensitiveApp(SensitiveAppCategory.CRYPTO_AND_WALLET),
                KeyboardPolicyEngine.evaluate(pkg, ordinaryField),
            )
        }
    }

    @Test fun ordinaryMessagingDatingAndLookalikeAppsAreNeverAutoBlocked() {
        val ordinaryApps = listOf(
            "com.example.chat",
            "com.example.dating",
            "com.example.messages",
            "com.example.social",
            "com.example.lanternly",
            "com.example.author",
            "com.example.display",
            "com.example.bankruptcy_news",
            "com.whatsapp",
            "org.telegram.messenger",
            "com.instagram.android",
            "com.tinder",
            "co.hinge.app",
            "com.bumble.app",
            "com.discord",
            "org.thoughtcrime.securesms",
        )
        for (pkg in ordinaryApps) {
            assertNull("Ordinary app $pkg must not be classified sensitive", SensitiveAppClassifier.classify(pkg))
            assertEquals(
                KeyboardDecision.AllowInsert(visitOnly = false),
                KeyboardPolicyEngine.evaluate(pkg, ordinaryField),
            )
        }
    }

    @Test fun explicitOwnerOverrideAllowsSensitiveAppOnOrdinaryFieldButStillRefusesPasswords() {
        val rules = KeyboardPolicyRules.EMPTY
            .setRule(bankApp, AppKeyboardMode.Enabled)
            .setRule(passwordApp, AppKeyboardMode.VisitOnly)

        assertEquals(
            KeyboardDecision.AllowInsert(visitOnly = false),
            KeyboardPolicyEngine.evaluate(bankApp, ordinaryField, rules),
        )
        assertEquals(
            KeyboardDecision.AllowInsert(visitOnly = true),
            KeyboardPolicyEngine.evaluate(passwordApp, ordinaryField, rules),
        )
        assertEquals(
            KeyboardDecision.RefuseSensitiveField(SensitiveFieldReason.PASSWORD),
            KeyboardPolicyEngine.evaluate(bankApp, FieldPolicyInput(isPassword = true), rules),
        )
        assertEquals(
            KeyboardDecision.RefuseSensitiveField(SensitiveFieldReason.OTP_OR_VERIFICATION_CODE),
            KeyboardPolicyEngine.evaluate(passwordApp, FieldPolicyInput(isOtpOrVerificationCode = true), rules),
        )
    }

    @Test fun removingCustomRuleRestoresDefaultPolicy() {
        val withOverride = KeyboardPolicyRules.EMPTY
            .setRule(bankApp, AppKeyboardMode.Enabled)
            .setRule(chatApp, AppKeyboardMode.Blocked)
        val removed = withOverride.removeRule(bankApp).removeRule(chatApp)

        assertTrue(removed.isEmpty)
        assertEquals(
            KeyboardDecision.BlockedDefaultSensitiveApp(SensitiveAppCategory.BANKING_AND_FINANCE),
            KeyboardPolicyEngine.evaluate(bankApp, ordinaryField, removed),
        )
        assertEquals(
            KeyboardDecision.AllowInsert(visitOnly = false),
            KeyboardPolicyEngine.evaluate(chatApp, ordinaryField, removed),
        )
    }

    @Test fun packageNamesNormalizeCaseAndOuterWhitespace() {
        val rules = KeyboardPolicyRules.EMPTY.setRule("  COM.Example.Chat  ", AppKeyboardMode.VisitOnly)
        assertEquals(AppKeyboardMode.VisitOnly, rules.ruleFor("com.example.chat")?.mode)
        assertEquals(
            KeyboardDecision.AllowInsert(visitOnly = true),
            KeyboardPolicyEngine.evaluate("Com.EXAMPLE.Chat", ordinaryField, rules),
        )
    }

    @Test fun malformedPackageNamesAreRefusedInEvaluateAndRejectedInRules() {
        val invalid = listOf(
            "",
            "   ",
            "singleword",
            ".com.example",
            "com.example.",
            "com..example",
            "com.1digit.app",
            "com.example.chat/main",
            "com.example.chat name",
            "com.example-dash.chat",
            "com." + "a".repeat(252),
        )
        for (bad in invalid) {
            assertEquals("Expected InvalidPackage for [$bad]", KeyboardDecision.InvalidPackage, KeyboardPolicyEngine.evaluate(bad, ordinaryField))
            val error = assertThrows(IllegalArgumentException::class.java) {
                KeyboardPolicyRules.EMPTY.setRule(bad, AppKeyboardMode.Blocked)
            }
            if (bad.isNotBlank()) {
                assertFalse("Error must not echo invalid package", error.message.orEmpty().contains(bad.trim()))
            }
        }
    }

    @Test fun ruleCapAllowsTwoHundredPackagesAndUpdatingExistingButRejectsTwoHundredFirst() {
        var rules = KeyboardPolicyRules.EMPTY
        for (i in 1..KeyboardPolicyRules.MAX_RULES) {
            rules = rules.setRule("com.example.app_$i", AppKeyboardMode.VisitOnly)
        }
        assertEquals(KeyboardPolicyRules.MAX_RULES, rules.size)

        // Updating an existing package at the cap is allowed.
        val updated = rules.setRule("com.example.app_1", AppKeyboardMode.Blocked)
        assertEquals(KeyboardPolicyRules.MAX_RULES, updated.size)
        assertEquals(AppKeyboardMode.Blocked, updated.ruleFor("com.example.app_1")?.mode)

        // Adding a 201st distinct package is refused.
        assertThrows(IllegalStateException::class.java) {
            updated.setRule("com.example.app_201", AppKeyboardMode.Blocked)
        }

        // Removing one makes room again.
        val replaced = updated.removeRule("com.example.app_1").setRule("com.example.app_201", AppKeyboardMode.Enabled)
        assertEquals(KeyboardPolicyRules.MAX_RULES, replaced.size)
    }

    @Test fun pruneExpiredPausesRemovesOnlyElapsedPausesAndKeepsActiveRollbackAndOtherRules() {
        val now = 10_000L
        val rules = KeyboardPolicyRules.EMPTY
            .setRule("com.example.expired_a", AppKeyboardMode.PausedUntil(untilEpochMillis = 9_999L, pausedAtEpochMillis = 1_000L))
            .setRule("com.example.expired_exact", AppKeyboardMode.PausedUntil(untilEpochMillis = 10_000L, pausedAtEpochMillis = 1_000L))
            .setRule("com.example.active", AppKeyboardMode.PausedUntil(untilEpochMillis = 15_000L, pausedAtEpochMillis = 5_000L))
            .setRule("com.example.rollback", AppKeyboardMode.PausedUntil(untilEpochMillis = 30_000L, pausedAtEpochMillis = 20_000L))
            .setRule("com.example.blocked", AppKeyboardMode.Blocked)
            .setRule("com.example.visit", AppKeyboardMode.VisitOnly)

        val pruned = rules.pruneExpiredPauses(now)
        assertEquals(4, pruned.size)
        assertNull(pruned.ruleFor("com.example.expired_a"))
        assertNull(pruned.ruleFor("com.example.expired_exact"))
        assertTrue(pruned.ruleFor("com.example.active")?.mode is AppKeyboardMode.PausedUntil)
        assertTrue(pruned.ruleFor("com.example.rollback")?.mode is AppKeyboardMode.PausedUntil)
        assertEquals(AppKeyboardMode.Blocked, pruned.ruleFor("com.example.blocked")?.mode)
        assertEquals(AppKeyboardMode.VisitOnly, pruned.ruleFor("com.example.visit")?.mode)

        // Calling again when nothing expired returns the same instance.
        assertSame(pruned, pruned.pruneExpiredPauses(now))
    }

    @Test fun pauseForValidatesTimestampsAndOverflow() {
        assertThrows(IllegalArgumentException::class.java) {
            KeyboardPolicyRules.EMPTY.pauseFor(chatApp, nowEpochMillis = -1L, durationMillis = 1_000L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            KeyboardPolicyRules.EMPTY.pauseFor(chatApp, nowEpochMillis = 1_000L, durationMillis = 0L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            KeyboardPolicyRules.EMPTY.pauseFor(chatApp, nowEpochMillis = Long.MAX_VALUE - 10L, durationMillis = 100L)
        }
    }

    @Test fun pausedUntilRejectsInvalidBounds() {
        assertThrows(IllegalArgumentException::class.java) {
            AppKeyboardMode.PausedUntil(untilEpochMillis = 0L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            AppKeyboardMode.PausedUntil(untilEpochMillis = -5L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            AppKeyboardMode.PausedUntil(untilEpochMillis = 1_000L, pausedAtEpochMillis = -1L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            AppKeyboardMode.PausedUntil(untilEpochMillis = 1_000L, pausedAtEpochMillis = 1_000L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            AppKeyboardMode.PausedUntil(untilEpochMillis = 1_000L, pausedAtEpochMillis = 2_000L)
        }
    }

    @Test fun negativeNowEpochMillisIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            KeyboardPolicyEngine.evaluate(chatApp, ordinaryField, nowEpochMillis = -1L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            KeyboardPolicyRules.EMPTY.pruneExpiredPauses(-1L)
        }
    }

    @Test fun rulesOfRejectsDuplicatePackagesAndOversizedCollections() {
        val dupes = listOf(
            AppKeyboardRule(chatApp, AppKeyboardMode.Enabled),
            AppKeyboardRule(chatApp, AppKeyboardMode.Blocked),
        )
        assertThrows(IllegalArgumentException::class.java) { KeyboardPolicyRules.of(dupes) }

        val tooMany = (1..201).map { AppKeyboardRule("com.example.item_$it", AppKeyboardMode.VisitOnly) }
        assertThrows(IllegalArgumentException::class.java) { KeyboardPolicyRules.of(tooMany) }
    }

    @Test fun removeRuleOnAbsentPackageIsANoOp() {
        val rules = KeyboardPolicyRules.EMPTY.setRule(chatApp, AppKeyboardMode.VisitOnly)
        assertSame(rules, rules.removeRule("com.example.other"))
    }

    @Test fun evaluationIsDeterministic() {
        val rules = KeyboardPolicyRules.EMPTY
            .setRule(chatApp, AppKeyboardMode.VisitOnly)
            .pauseFor(bankApp, 1_000L, 5_000L)
        val first = KeyboardPolicyEngine.evaluate(bankApp, ordinaryField, rules, nowEpochMillis = 2_000L)
        val second = KeyboardPolicyEngine.evaluate(bankApp, ordinaryField, rules, nowEpochMillis = 2_000L)
        assertEquals(first, second)
    }

    @Test fun allPublicToStringsOmitPackageNamesAndFieldLabels() {
        val rules = KeyboardPolicyRules.EMPTY
            .setRule(chatApp, AppKeyboardMode.VisitOnly)
            .setRule(bankApp, AppKeyboardMode.Blocked)
            .pauseFor(passwordApp, 1_000L, 60_000L)
            .setRule(authApp, AppKeyboardMode.Enabled)
            .setRule(walletApp, AppKeyboardMode.Blocked)

        val field = FieldPolicyInput(isPassword = true)
        val outputs = buildList {
            add(rules.toString())
            rules.allRules().forEach { add(it.toString()) }
            add(field.toString())
            add(KeyboardPolicyEngine.evaluate(chatApp, ordinaryField, rules).toString())
            add(KeyboardPolicyEngine.evaluate(bankApp, ordinaryField, rules).toString())
            add(KeyboardPolicyEngine.evaluate(passwordApp, ordinaryField, rules, 2_000L).toString())
            add(KeyboardPolicyEngine.evaluate(chatApp, field, rules).toString())
            add(KeyboardPolicyEngine.evaluate("com.example.creditunion", ordinaryField).toString())
            add(KeyboardPolicyEngine.evaluate("invalid", ordinaryField).toString())
        }.joinToString("\n")

        for (secretPkg in listOf(chatApp, bankApp, passwordApp, authApp, walletApp, "creditunion", "example")) {
            assertFalse("toString leaked [$secretPkg]", outputs.contains(secretPkg))
        }
        assertTrue(rules.toString().contains("count=5"))
    }

    @Test fun appKeyboardRuleRejectsUnnormalizedPackageInDirectConstruction() {
        assertThrows(IllegalArgumentException::class.java) {
            AppKeyboardRule("Com.Example.Chat", AppKeyboardMode.Enabled)
        }
    }

    @Test fun ruleForReturnsNullForInvalidPackageName() {
        val rules = KeyboardPolicyRules.EMPTY.setRule(chatApp, AppKeyboardMode.Enabled)
        assertNull(rules.ruleFor("not valid"))
    }
}
