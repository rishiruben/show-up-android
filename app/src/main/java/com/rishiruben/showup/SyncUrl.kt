// Show Up for Android. A modified, trimmed version of HC Webhook by MC.Naveen
// (https://github.com/mcnaveen/health-connect-webhook), AGPL-3.0. Modified December 2026; see NOTICE.
package com.rishiruben.showup

import java.net.URI

/**
 * A Show Up sync link: https://<host>/api/ingest/<token>. Anything else is refused, so a crafted
 * link can't point the app at plain HTTP or at a page that isn't a Show Up ingest endpoint.
 */
object SyncUrl {
    private val PATH = Regex("^/api/ingest/[A-Za-z0-9_-]{16,128}$")

    /** The normalised link, or null if [raw] isn't an HTTPS Show Up sync link. */
    fun validate(raw: String?): String? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty() || text.length > 512) return null
        val uri = try {
            URI(text)
        } catch (e: Exception) {
            return null
        }
        if (!"https".equals(uri.scheme, ignoreCase = true)) return null
        val host = uri.host?.lowercase() ?: return null
        if (uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null) return null
        val path = uri.rawPath ?: return null
        if (!PATH.matches(path)) return null
        val port = if (uri.port == -1 || uri.port == 443) "" else ":${uri.port}"
        return "https://$host$port$path"
    }

    fun host(url: String): String = try {
        URI(url).host ?: url
    } catch (e: Exception) {
        url
    }
}
