// Show Up for Android. A modified, trimmed version of HC Webhook by MC.Naveen
// (https://github.com/mcnaveen/health-connect-webhook), AGPL-3.0. Modified December 2026; see NOTICE.
package com.rishiruben.showup

import java.io.IOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** Minimal HTTPS client: no redirects, no caching, small responses only. Cookies go only where the caller says. */
object Http {
    /** [cookies] are the raw Set-Cookie headers. */
    class Response(val code: Int, val body: String, val cookies: List<String>)

    fun get(url: String, cookie: String? = null): Response = request(url, "GET", null, cookie)

    fun post(url: String, json: String): Response = request(url, "POST", json, null)

    private fun request(url: String, method: String, json: String?, cookie: String?): Response {
        val conn = URL(url).openConnection() as? HttpsURLConnection ?: throw IOException("HTTPS only")
        try {
            conn.requestMethod = method
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.instanceFollowRedirects = false
            conn.useCaches = false
            conn.setRequestProperty("User-Agent", "ShowUp-Android/${BuildConfig.VERSION_NAME}")
            conn.setRequestProperty("Accept", "application/json")
            if (cookie != null) conn.setRequestProperty("Cookie", cookie)
            if (json != null) {
                val bytes = json.toByteArray(Charsets.UTF_8)
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.setFixedLengthStreamingMode(bytes.size)
                conn.outputStream.use { it.write(bytes) }
            }
            val code = conn.responseCode
            val stream = if (code >= 400) conn.errorStream else conn.inputStream
            val text = stream?.use { s ->
                val buf = ByteArray(16 * 1024)
                var n = 0
                while (n < buf.size) {
                    val r = s.read(buf, n, buf.size - n)
                    if (r < 0) break
                    n += r
                }
                String(buf, 0, n, Charsets.UTF_8)
            } ?: ""
            val cookies = conn.headerFields.filterKeys { "set-cookie".equals(it, ignoreCase = true) }.values.flatten()
            return Response(code, text, cookies)
        } finally {
            conn.disconnect()
        }
    }
}
