package com.example

import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory

internal object AppCheckProviderInstaller {
    private const val TAG = "AppCheckInit"
    private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

    fun install(context: Context, intent: Intent?) {
        val firebaseApp = FirebaseApp.getApps(context).firstOrNull() ?: run {
            Log.w(TAG, "Default FirebaseApp is not initialized; skipping release App Check setup.")
            return
        }
        val resId = context.resources.getIdentifier(RECAPTCHA_SITE_KEY_RES, "string", context.packageName)
        if (resId != 0) {
            val siteKey = context.getString(resId)
            if (siteKey.isNotBlank()) {
                FirebaseAppCheck.getInstance(firebaseApp).installAppCheckProviderFactory(
                    RecaptchaAppCheckProviderFactory.getInstance(siteKey)
                )
                Log.d(TAG, "RecaptchaAppCheckProviderFactory installed.")
            } else {
                Log.e(TAG, "recaptcha_site_key resource string is blank.")
            }
        } else {
            Log.e(TAG, "recaptcha_site_key string resource not found in package.")
        }
    }
}
