// Key wrapping shared by X Vault's database key and the Gemini API key in Settings: AES-256-GCM
// under a non-exportable Android Keystore key (see docs/DECISIONS.md).
plugins {
    id("parlance.android.library")
}

android {
    namespace = "app.parlance.core.security"
}
