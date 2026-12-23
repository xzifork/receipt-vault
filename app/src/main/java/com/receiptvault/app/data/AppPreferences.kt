package com.receiptvault.app.data

import android.content.Context

/** Small app settings in app-private SharedPreferences (excluded from cloud backup like all app data). */
class AppPreferences(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    /** Whether the one-time "the first scan needs the internet once" hint has been confirmed. */
    var scanHintShown: Boolean
        get() = prefs.getBoolean(KEY_SCAN_HINT_SHOWN, false)
        set(value) {
            prefs.edit().putBoolean(KEY_SCAN_HINT_SHOWN, value).apply()
        }

    /**
     * An export or import failed because a text recognition did not finish: the next process reads no pages
     * ([PageRecognition]). Written at once, because the app is about to be closed.
     */
    var recognitionStuck: Boolean
        get() = prefs.getBoolean(KEY_RECOGNITION_STUCK, false)
        set(value) {
            prefs.edit().putBoolean(KEY_RECOGNITION_STUCK, value).commit()
        }

    private companion object {
        const val FILE_NAME = "receipt_vault_prefs"
        const val KEY_SCAN_HINT_SHOWN = "scan_hint_shown"
        const val KEY_RECOGNITION_STUCK = "recognition_stuck"
    }
}
