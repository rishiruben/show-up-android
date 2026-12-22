// Show Up for Android. A modified, trimmed version of HC Webhook by MC.Naveen
// (https://github.com/mcnaveen/health-connect-webhook), AGPL-3.0. Modified December 2026; see NOTICE.
package com.rishiruben.showup

import android.webkit.CookieManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException

/** Who is signed in. The website decides, and its answer also says where this phone's steps go. */
object Account {
    sealed interface Answer {
        class Yes(val name: String, val syncUrl: String, val cookies: List<String>) : Answer

        /** A Show Up site that doesn't know this link or this session. */
        data object No : Answer

        /** Something answered, but it isn't a Show Up site this app can use. */
        data object NotShowUp : Answer

        data object Unreachable : Answer
    }

    /** Opens a personal sign-in link without keeping anything, so the person can see whose it is first. */
    suspend fun open(link: Links.SignIn): Answer = asking {
        val res = Http.get(link.url)
        when {
            res.code >= 500 -> Answer.Unreachable
            res.cookies.isEmpty() -> who(link.origin, null, emptyList())
            else -> who(link.origin, res.cookies.joinToString("; ") { it.substringBefore(';').trim() }, res.cookies)
        }
    }

    /** Asks the site who the web view is signed in as. */
    suspend fun current(origin: String): Answer {
        val cookie = withContext(Dispatchers.Main) { runCatching { CookieManager.getInstance().getCookie(origin) }.getOrNull() }
        return asking { who(origin, cookie, emptyList()) }
    }

    private fun who(origin: String, cookie: String?, cookies: List<String>): Answer {
        val res = Http.get("$origin/api/app", cookie)
        if (res.code >= 500) return Answer.Unreachable
        val json = runCatching { JSONObject(res.body) }.getOrNull()
        if (json == null || !json.has("ok")) return Answer.NotShowUp
        if (!json.optBoolean("ok")) return Answer.No
        val sync = Links.sync(origin, json.optString("syncPath")) ?: return Answer.NotShowUp
        return Answer.Yes(plain(json.optString("name")), sync.url, cookies)
    }

    /** The name is shown next to the site's address, so it can't be long, start a new line or turn the text around it. */
    fun plain(name: String): String =
        name.filterNot { it.isISOControl() || it in "\u061C\u200E\u200F\u2028\u2029" || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' }.trim().take(40)

    private suspend fun asking(block: () -> Answer): Answer = withContext(Dispatchers.IO) {
        try {
            block()
        } catch (e: IOException) {
            Answer.Unreachable
        }
    }
}
