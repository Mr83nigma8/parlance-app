package app.parlance.core.keyboardprefs

/**
 * Conservative package-name heuristics identifying high-risk app categories (banking/finance,
 * password managers, 2FA authenticators, crypto/wallets) that default to blocked unless the owner
 * explicitly overrides them. Designed to never auto-block ordinary messaging or dating apps.
 */
object SensitiveAppClassifier {

    private val passwordExactSegments = setOf(
        "password",
        "passwords",
        "passwordmanager",
        "passmanager",
        "passman",
        "passkey",
        "passkeys",
        "passvault",
        "vaultpass",
        "pwmanager",
        "keepass",
        "keepassdx",
        "keepassxc",
        "keepass2android",
        "bitwarden",
        "onepassword",
        "dashlane",
        "lastpass",
        "nordpass",
        "protonpass",
        "enpass",
        "roboform",
        "keychain",
    )

    private val passwordRoots = listOf(
        "password",
        "keepass",
        "bitwarden",
        "onepassword",
        "dashlane",
        "lastpass",
        "nordpass",
        "protonpass",
        "vaultpass",
        "passvault",
        "passman",
    )

    private val authExactSegments = setOf(
        "authenticator",
        "authenticator2",
        "authy",
        "totp",
        "otp",
        "mfa",
        "2fa",
        "twofactor",
        "duo",
        "duomobile",
        "okta",
        "yubico",
        "yubikey",
        "aegis",
        "freeotp",
        "andotp",
        "enteauth",
        "googleauth",
        "microsoftauth",
    )

    private val authRoots = listOf(
        "authenticator",
        "yubikey",
        "freeotp",
        "andotp",
        "twofactor",
    )

    private val cryptoExactSegments = setOf(
        "wallet",
        "wallets",
        "crypto",
        "bitcoin",
        "btc",
        "ethereum",
        "metamask",
        "coinbase",
        "binance",
        "kraken",
        "ledger",
        "trezor",
        "trustwallet",
        "exodus",
        "phantom",
        "blockchain",
        "defi",
        "gpay",
        "samsungpay",
        "googlepay",
    )

    private val cryptoRoots = listOf(
        "wallet",
        "crypto",
        "bitcoin",
        "ethereum",
        "metamask",
        "coinbase",
        "binance",
        "blockchain",
    )

    private val bankingExactSegments = setOf(
        "bank",
        "banks",
        "banking",
        "mobilebanking",
        "fintech",
        "finance",
        "creditunion",
        "brokerage",
        "trading",
        "invest",
        "investing",
        "payments",
        "mobilepay",
        "pay",
        "chase",
        "wellsfargo",
        "bofa",
        "citibank",
        "capitalone",
        "schwab",
        "fidelity",
        "vanguard",
        "paypal",
        "venmo",
        "cashapp",
        "zelle",
        "revolut",
        "monzo",
        "amex",
        "discover",
        "allybank",
        "usbank",
        "hsbc",
        "barclays",
        "sofi",
        "robinhood",
        "etrade",
        "creditkarma",
        "turbotax",
    )

    private val bankingRoots = listOf(
        "banking",
        "creditunion",
        "brokerage",
        "fintech",
        "wellsfargo",
        "citibank",
        "capitalone",
        "paypal",
        "venmo",
        "cashapp",
        "turbotax",
        "creditkarma",
    )

    /**
     * Classifies [packageName] into a [SensitiveAppCategory], or returns null for ordinary apps
     * (and invalid package identifiers).
     */
    fun classify(packageName: String): SensitiveAppCategory? {
        val normalized = PackageNames.normalizeOrNull(packageName) ?: return null
        val tokens = normalized
            .split('.')
            .flatMap { segment -> segment.split('_') }
            .filter { it.isNotEmpty() }

        // Check in most-specific order: password managers -> authenticators -> crypto/wallet -> banking.
        if (matches(tokens, passwordExactSegments, passwordRoots)) {
            return SensitiveAppCategory.PASSWORD_MANAGER
        }
        if (matches(tokens, authExactSegments, authRoots)) {
            return SensitiveAppCategory.AUTHENTICATOR_2FA
        }
        if (matches(tokens, cryptoExactSegments, cryptoRoots)) {
            return SensitiveAppCategory.CRYPTO_AND_WALLET
        }
        if (matchesBanking(tokens)) {
            return SensitiveAppCategory.BANKING_AND_FINANCE
        }
        return null
    }

    private fun matches(
        tokens: List<String>,
        exact: Set<String>,
        roots: List<String>,
    ): Boolean = tokens.any { token ->
        token in exact || roots.any { root -> token.contains(root) }
    }

    private fun matchesBanking(tokens: List<String>): Boolean = tokens.any { token ->
        token in bankingExactSegments ||
            bankingRoots.any { root -> token.contains(root) } ||
            (token.endsWith("bank") && token.length >= 6)
    }
}
