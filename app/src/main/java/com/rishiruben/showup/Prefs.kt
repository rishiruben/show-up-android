// Show Up for Android. A modified, trimmed version of HC Webhook by MC.Naveen
// (https://github.com/mcnaveen/health-connect-webhook), AGPL-3.0. Modified December 2026; see NOTICE.
package com.rishiruben.showup

import android.content.Context
import android.content.SharedPreferences

/** App-private settings. Excluded from backups and device transfer (see data_extraction_rules.xml). */
class Prefs(context: Context) {
    private val p: SharedPreferences =
        context.applicationContext.getSharedPreferences("show_up", Context.MODE_PRIVATE)

    /** The Show Up site this app shows, as https://host. Null until someone opens a link to one. */
    var site: String?
        get() = p.getString(KEY_SITE, null)
        set(value) = p.edit().putString(KEY_SITE, value).apply()

    /** Where steps go. Version 1 had only this, so it can be set while [site] is not. */
    var syncUrl: String?
        get() = p.getString(KEY_URL, null)
        set(value) = p.edit().putString(KEY_URL, value).apply()

    /** True once the site has confirmed who is signed in here. */
    val signedIn: Boolean get() = p.getBoolean(KEY_SIGNED_IN, false)

    val lastAttemptAt: Long get() = p.getLong(KEY_LAST_AT, 0L)
    val lastOk: Boolean get() = p.getBoolean(KEY_LAST_OK, false)
    val lastMessage: String? get() = p.getString(KEY_LAST_MSG, null)

    /** The last sync worked, but Health Connect had nothing in it. */
    val lastEmpty: Boolean get() = p.getBoolean(KEY_LAST_EMPTY, false)

    fun signIn(origin: String, url: String) {
        val e = p.edit()
        if (url != syncUrl) e.forgetLastSync()
        e.putString(KEY_SITE, origin).putString(KEY_URL, url).putBoolean(KEY_SIGNED_IN, true).apply()
    }

    /** Stops this phone sending anything. The site stays, so its sign-in page shows. */
    fun signOut() {
        p.edit().forgetLastSync().remove(KEY_URL).remove(KEY_SIGNED_IN).apply()
    }

    fun record(outcome: Sync.Outcome) {
        p.edit()
            .putLong(KEY_LAST_AT, System.currentTimeMillis())
            .putBoolean(KEY_LAST_OK, outcome.ok)
            .putString(KEY_LAST_MSG, outcome.message)
            .putBoolean(KEY_LAST_EMPTY, outcome.empty)
            .apply()
    }

    /** How often someone said no to a Health Connect permission. */
    fun refusals(permission: String): Int = p.getInt(KEY_REFUSED + permission, 0)

    fun setRefusals(permission: String, count: Int) = p.edit().putInt(KEY_REFUSED + permission, count).apply()

    /** The page's background, so the app opens in the same colour. The site can look different at night. */
    fun background(night: Boolean): Int? = (if (night) KEY_BG_NIGHT else KEY_BG_DAY).let { if (p.contains(it)) p.getInt(it, 0) else null }

    fun saveBackground(night: Boolean, color: Int) = p.edit().putInt(if (night) KEY_BG_NIGHT else KEY_BG_DAY, color).apply()

    private fun SharedPreferences.Editor.forgetLastSync(): SharedPreferences.Editor =
        remove(KEY_LAST_AT).remove(KEY_LAST_OK).remove(KEY_LAST_MSG).remove(KEY_LAST_EMPTY)

    private companion object {
        const val KEY_SITE = "site"
        const val KEY_URL = "sync_url"
        const val KEY_SIGNED_IN = "signed_in"
        const val KEY_LAST_AT = "last_attempt_at"
        const val KEY_LAST_OK = "last_ok"
        const val KEY_LAST_MSG = "last_message"
        const val KEY_LAST_EMPTY = "last_empty"
        const val KEY_REFUSED = "refused_"
        const val KEY_BG_DAY = "background_day"
        const val KEY_BG_NIGHT = "background_night"
    }
}
