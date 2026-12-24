package com.example.ui.lockscreen

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import com.example.R

data class BiometricHardwareStatus(
    val isHardwareSupported: Boolean,
    val isEnrolled: Boolean,
    val canAuthenticate: Boolean,
    val statusCode: Int,
    val description: String
)

/**
 * Clean Kotlin/Android platform BiometricManager + BiometricPrompt bridge hook.
 * Supplements the custom in-display fingerprint UI trigger when real Android OS biometric
 * hardware & credentials exist—never claiming to replace Android's OS hardware lock screen.
 */
object LockBiometricBridge {

    fun queryStatus(context: Context): BiometricHardwareStatus {
        val pm = context.packageManager
        val hasFpFeature = pm.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return try {
                val bm = context.getSystemService(BiometricManager::class.java)
                if (bm == null) {
                    BiometricHardwareStatus(
                        isHardwareSupported = hasFpFeature,
                        isEnrolled = false,
                        canAuthenticate = false,
                        statusCode = -1,
                        description = context.getString(R.string.fp_biometric_status_unavailable)
                    )
                } else {
                    val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        bm.canAuthenticate(
                            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                                BiometricManager.Authenticators.BIOMETRIC_WEAK
                        )
                    } else {
                        @Suppress("DEPRECATION")
                        bm.canAuthenticate()
                    }
                    when (code) {
                        BiometricManager.BIOMETRIC_SUCCESS -> BiometricHardwareStatus(
                            isHardwareSupported = true,
                            isEnrolled = true,
                            canAuthenticate = true,
                            statusCode = code,
                            description = context.getString(R.string.fp_biometric_status_ready)
                        )
                        BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> BiometricHardwareStatus(
                            isHardwareSupported = true,
                            isEnrolled = false,
                            canAuthenticate = false,
                            statusCode = code,
                            description = context.getString(R.string.fp_biometric_status_not_enrolled)
                        )
                        BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE,
                        BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> BiometricHardwareStatus(
                            isHardwareSupported = false,
                            isEnrolled = false,
                            canAuthenticate = false,
                            statusCode = code,
                            description = context.getString(R.string.fp_biometric_status_no_hardware)
                        )
                        else -> BiometricHardwareStatus(
                            isHardwareSupported = hasFpFeature,
                            isEnrolled = false,
                            canAuthenticate = false,
                            statusCode = code,
                            description = context.getString(R.string.fp_biometric_status_unavailable)
                        )
                    }
                }
            } catch (_: Throwable) {
                BiometricHardwareStatus(
                    isHardwareSupported = hasFpFeature,
                    isEnrolled = false,
                    canAuthenticate = false,
                    statusCode = -1,
                    description = context.getString(R.string.fp_biometric_status_unavailable)
                )
            }
        }
        return BiometricHardwareStatus(
            isHardwareSupported = hasFpFeature,
            isEnrolled = false,
            canAuthenticate = false,
            statusCode = -1,
            description = context.getString(
                if (hasFpFeature) R.string.fp_biometric_status_legacy_fallback
                else R.string.fp_biometric_status_no_hardware
            )
        )
    }

    /**
     * Triggers Android OS BiometricPrompt when supported and enrolled (API 28+).
     * Returns an active CancellationSignal if OS prompt started, or null if it fell back to the UI ring.
     */
    fun authenticate(
        context: Context,
        title: CharSequence,
        subtitle: CharSequence,
        negativeLabel: CharSequence,
        onSuccess: () -> Unit,
        onFallbackToUi: () -> Unit,
        onError: (CharSequence) -> Unit = {}
    ): CancellationSignal? {
        val status = queryStatus(context)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P || !status.canAuthenticate) {
            onFallbackToUi()
            return null
        }
        return try {
            val signal = CancellationSignal()
            val prompt = BiometricPrompt.Builder(context)
                .setTitle(title)
                .setSubtitle(subtitle)
                .setNegativeButton(
                    negativeLabel,
                    context.mainExecutor
                ) { _, _ ->
                    onFallbackToUi()
                }
                .build()

            prompt.authenticate(
                signal,
                context.mainExecutor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                        onSuccess()
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                        if (errorCode == BiometricPrompt.BIOMETRIC_ERROR_CANCELED ||
                            errorCode == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED
                        ) {
                            onFallbackToUi()
                        } else {
                            onError(errString ?: "")
                        }
                    }
                }
            )
            signal
        } catch (_: Throwable) {
            onFallbackToUi()
            null
        }
    }
}
