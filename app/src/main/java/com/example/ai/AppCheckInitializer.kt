package com.example.ai

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.edit
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory

/**
 * Configures Firebase App Check synchronously on Activity startup before Firebase AI requests execute.
 */
object AppCheckInitializer {

    private const val TAG = "AppCheckInitializer"

    @Volatile
    private var initialized = false

    @Volatile
    private var missingConfigLogged = false

    fun configureAppCheck(context: Context, intent: Intent? = null) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            try {
                if (FirebaseApp.getApps(context).isEmpty()) {
                    val options = FirebaseOptions.fromResource(context)
                    if (options == null) {
                        if (!missingConfigLogged) {
                            missingConfigLogged = true
                            Log.i(TAG, "Firebase config not provisioned yet; deferring App Check setup.")
                        }
                        return
                    }
                    val app = FirebaseApp.initializeApp(context, options)
                    if (app == null) {
                        Log.w(TAG, "FirebaseApp unavailable; App Check skipped")
                        return
                    }
                }
                val firebaseAppCheck = FirebaseAppCheck.getInstance()
                if (BuildConfig.DEBUG) {
                    val tokenFromIntent = intent?.getStringExtra("FIREBASE_APPCHECK_DEBUG_TOKEN")
                    val tokenFromBuildConfig = runCatching {
                        BuildConfig::class.java.getField("FIREBASE_APPCHECK_DEBUG_TOKEN").get(null) as? String
                    }.getOrNull()
                    val token = when {
                        !tokenFromIntent.isNullOrBlank() -> tokenFromIntent
                        !tokenFromBuildConfig.isNullOrBlank() && tokenFromBuildConfig != "null" -> tokenFromBuildConfig
                        else -> null
                    }
                    if (token != null) {
                        val appName = FirebaseApp.getInstance().persistenceKey
                        context.getSharedPreferences(
                            "com.google.firebase.appcheck.debug.store.$appName",
                            Context.MODE_PRIVATE
                        ).edit(commit = true) {
                            putString("com.google.firebase.appcheck.debug.DEBUG_SECRET", token)
                        }
                    }
                    firebaseAppCheck.installAppCheckProviderFactory(
                        DebugAppCheckProviderFactory.getInstance()
                    )
                } else {
                    val resId = context.resources.getIdentifier(
                        "recaptcha_site_key",
                        "string",
                        context.packageName
                    )
                    val siteKey = if (resId != 0) context.getString(resId) else ""
                    if (siteKey.isBlank()) {
                        Log.e(TAG, "Missing recaptcha_site_key in Firebase config")
                        return
                    }
                    firebaseAppCheck.installAppCheckProviderFactory(
                        RecaptchaAppCheckProviderFactory.getInstance(siteKey)
                    )
                }
                initialized = true
            } catch (e: Exception) {
                Log.e(TAG, "Failed to configure Firebase App Check", e)
            }
        }
    }
}
