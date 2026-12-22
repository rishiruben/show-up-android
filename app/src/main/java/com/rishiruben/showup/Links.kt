// Show Up for Android. A modified, trimmed version of HC Webhook by MC.Naveen
// (https://github.com/mcnaveen/health-connect-webhook), AGPL-3.0. Modified December 2026; see NOTICE.
package com.rishiruben.showup

import java.net.URI

/**
 * The addresses Show Up accepts. All of them are HTTPS, so a crafted link can't point the app at an
 * unencrypted page.
 */
object Links {
    sealed interface Target {
        /** https://host, with a port only when it isn't the usual one. */
        val origin: String
        val url: String
        val host: String get() = origin.removePrefix("https://")
    }

    /** A personal link, https://host/u/<token>. Whoever opens it is signed in as that person. */
    data class SignIn(override val origin: String, override val url: String) : Target

    /** What version 1 connected with, https://host/api/ingest/<token>. It can send steps but not sign in. */
    data class SyncOnly(override val origin: String, override val url: String) : Target

    /** Any other page. */
    data class Page(override val origin: String, override val url: String, val path: String) : Target

    private val SIGN_IN = Regex("/u/[A-Za-z0-9_-]{8,128}/?")
    private val SYNC = Regex("/api/ingest/[A-Za-z0-9_-]{16,128}")

    /** Where a link from outside may lead. The rest of the site is reached from inside it. */
    private val OUTSIDE = Regex("/?|/sync|/join/[A-Za-z0-9_-]{4,64}|/api/strava/callback")

    fun parse(raw: String?): Target? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty() || text.length > 2048) return null
        val uri = try {
            URI(text)
        } catch (e: Exception) {
            return null
        }
        if (!"https".equals(uri.scheme, ignoreCase = true) || uri.rawUserInfo != null) return null
        val host = uri.host?.lowercase() ?: return null
        val origin = "https://$host" + if (uri.port == -1 || uri.port == 443) "" else ":${uri.port}"
        val path = uri.rawPath.orEmpty()
        return when {
            SIGN_IN.matches(path) -> SignIn(origin, origin + path.trimEnd('/'))
            SYNC.matches(path) -> SyncOnly(origin, origin + path)
            else -> Page(origin, origin + path + (uri.rawQuery?.let { "?$it" } ?: "") + (uri.rawFragment?.let { "#$it" } ?: ""), path)
        }
    }

    /** Where steps go on [origin], from the path the site gave. Null when the two together lead to another server. */
    fun sync(origin: String, path: String): SyncOnly? = (parse(origin + path) as? SyncOnly)?.takeIf { it.origin == origin }

    /** A link handed over by a browser, a chat or any other app. */
    fun fromOutside(raw: String?): Target? = parse(raw)?.takeIf { it !is Page || OUTSIDE.matches(it.path) }

    /** The first link in copied text, which is often a whole chat message. */
    fun find(text: String?): Target? =
        Regex("https://\\S+").find(text.orEmpty())?.let { fromOutside(it.value.trimEnd('.', ',', ';', '!', ')', ']', '>', '"', '\'')) }
}
