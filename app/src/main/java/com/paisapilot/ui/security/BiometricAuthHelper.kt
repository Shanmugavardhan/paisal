package com.paisapilot.ui.security

import android.content.Context
import android.os.Build
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/**
 * API-branched `BiometricPrompt` helper (`R&D/12-ANDROID-PLATFORM-AND-SECURITY.md` §7):
 * - API 30+: `BIOMETRIC_STRONG or DEVICE_CREDENTIAL`
 * - API 26–29: `BIOMETRIC_WEAK or DEVICE_CREDENTIAL`
 * - Always passes the **exact same** authenticator mask to `BiometricManager.canAuthenticate(...)`
 * - Never calls `setNegativeButtonText()` when `DEVICE_CREDENTIAL` is included.
 */
object BiometricAuthHelper {

    fun allowedAuthenticators(sdkInt: Int = Build.VERSION.SDK_INT): Int =
        if (sdkInt >= Build.VERSION_CODES.R) {
            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        } else {
            BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        }

    fun isAuthStatusUsable(statusCode: Int): Boolean =
        statusCode == BiometricManager.BIOMETRIC_SUCCESS

    fun canEnableAppLock(context: Context, sdkInt: Int = Build.VERSION.SDK_INT): Boolean {
        val status = BiometricManager.from(context).canAuthenticate(allowedAuthenticators(sdkInt))
        return isAuthStatusUsable(status)
    }

    fun promptUnlock(
        activity: FragmentActivity,
        title: String = "Unlock PaisaPilot",
        subtitle: String = "Verify your identity to view local financial data",
        onSuccess: () -> Unit,
        onError: (String) -> Unit,
    ) {
        val authenticators = allowedAuthenticators()
        val status = BiometricManager.from(activity).canAuthenticate(authenticators)
        if (!isAuthStatusUsable(status)) {
            onError("No screen lock or biometric enrolled on this device.")
            return
        }
        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    onError(errString.toString())
                }
            },
        )
        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(authenticators)
            .build()
        prompt.authenticate(promptInfo)
    }
}

