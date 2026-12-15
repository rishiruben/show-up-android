// Show Up for Android. A modified, trimmed version of HC Webhook by MC.Naveen
// (https://github.com/mcnaveen/health-connect-webhook), AGPL-3.0. Modified December 2026; see NOTICE.
package com.rishiruben.showup

import android.content.Context
import android.content.SharedPreferences

/** App-private settings. Excluded from backups and device transfer (see data_extraction_rules.xml). */
class Prefs(context: Context) {
    private val p: SharedPreferences =
        context.applicationContext.getSharedPreferences("show_up", Context.MODE_PRIVATE)

    var syncUrl: String?
        get() = p.getString(KEY_URL, null)
        set(value) {
            val e = p.edit()
            if (value == null) e.remove(KEY_URL) else e.putString(KEY_URL, value)
            e.apply()
        }

    var accountName: String?
        get() = p.getString(KEY_NAME, null)
        set(value) {
            val e = p.edit()
            if (value == null) e.remove(KEY_NAME) else e.putString(KEY_NAME, value)
            e.apply()
        }

    val lastAttemptAt: Long get() = p.getLong(KEY_LAST_AT, 0L)
    val lastOk: Boolean get() = p.getBoolean(KEY_LAST_OK, false)
    val lastMessage: String? get() = p.getString(KEY_LAST_MSG, null)

    fun record(ok: Boolean, message: String) {
        p.edit()
            .putLong(KEY_LAST_AT, System.currentTimeMillis())
            .putBoolean(KEY_LAST_OK, ok)
            .putString(KEY_LAST_MSG, message)
            .apply()
    }

    fun clear() {
        p.edit().clear().apply()
    }

    private companion object {
        const val KEY_URL = "sync_url"
        const val KEY_NAME = "account_name"
        const val KEY_LAST_AT = "last_attempt_at"
        const val KEY_LAST_OK = "last_ok"
        const val KEY_LAST_MSG = "last_message"
    }
}
