package com.osutouch.usbcontroller

import android.content.Context
import android.content.SharedPreferences

/** Persists the two key bindings. Defaults: primary D, secondary F. */
class SettingsStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var primaryVk: Int
        get() = prefs.getInt(KEY_PRIMARY, KeyCatalog.VK_D)
        set(value) = prefs.edit().putInt(KEY_PRIMARY, value).apply()

    var secondaryVk: Int
        get() = prefs.getInt(KEY_SECONDARY, KeyCatalog.VK_F)
        set(value) = prefs.edit().putInt(KEY_SECONDARY, value).apply()

    fun resetToDefaults() {
        primaryVk = KeyCatalog.VK_D
        secondaryVk = KeyCatalog.VK_F
    }

    fun swapPrimarySecondary() {
        val p = primaryVk
        primaryVk = secondaryVk
        secondaryVk = p
    }

    companion object {
        private const val PREFS_NAME = "bindings"
        private const val KEY_PRIMARY = "primary_vk"
        private const val KEY_SECONDARY = "secondary_vk"
    }
}
