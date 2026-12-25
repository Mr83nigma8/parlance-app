package app.parlance.lock

import android.app.Activity
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import app.parlance.R

/** Asks Android whether it's him. Parlance only hears yes. */
fun interface PhoneUnlock {
    fun ask(activity: Activity, onUnlocked: () -> Unit)
}

/** Android's own fingerprint sheet, with the phone's PIN, pattern or password as the other way in. */
class AndroidPhoneUnlock : PhoneUnlock {
    override fun ask(activity: Activity, onUnlocked: () -> Unit) {
        val prompt = BiometricPrompt.Builder(activity).setTitle(activity.getString(R.string.lock_prompt))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            prompt.setAllowedAuthenticators(Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL)
        } else {
            @Suppress("DEPRECATION")
            prompt.setDeviceCredentialAllowed(true)
        }
        prompt.build().authenticate(
            CancellationSignal(),
            activity.mainExecutor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onUnlocked()
            },
        )
    }
}
