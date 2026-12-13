//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.widget

import android.content.Context

/**
 * Plain SharedPreferences mirror of the app language the widget needs before unlock.
 *
 * The authoritative value lives in the encrypted database, which a locked widget cannot read,
 * so the last value emitted by the open database is mirrored here for the locked surface.
 */
object WidgetDisplayPrefs {
    private const val PREFS_NAME = "payanam_widget_display"
    private const val KEY_APP_LANGUAGE = "app_language"

    /** Mirrors the app language alone, so the locked surface follows the app, not the system locale. */
    fun writeAppLanguage(context: Context, appLanguage: String) {
        prefs(context).edit().putString(KEY_APP_LANGUAGE, appLanguage).apply()
    }

    /** The last mirrored app-language setting, or null when the database never emitted one. */
    fun appLanguage(context: Context): String? = prefs(context).getString(KEY_APP_LANGUAGE, null)

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
