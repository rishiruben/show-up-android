package com.rishiruben.showup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinksTest {
    private val site = "https://show-up.example"
    private val token = "aB3_-xyz0123456789aB3_-xyz"

    @Test
    fun `a personal link signs in, whatever is after it`() {
        val want = Links.SignIn(site, "$site/u/$token")
        assertEquals(want, Links.parse("$site/u/$token"))
        assertEquals(want, Links.parse("  HTTPS://Show-Up.Example:443/u/$token/?from=chat#x "))
        assertEquals("show-up.example", want.host)
    }

    @Test
    fun `a sync link is told apart, and a port is kept`() {
        assertEquals(Links.SyncOnly("$site:8443", "$site:8443/api/ingest/$token"), Links.parse("$site:8443/api/ingest/$token"))
    }

    @Test
    fun `only plain https addresses are accepted`() {
        for (bad in listOf(null, "", "http://show-up.example/", "javascript:alert(1)", "file:///etc/hosts", "https://", "https:///u/$token", "https://me@show-up.example/", "https://show-up.example\\@evil.example/", "intent://x#Intent;end")) {
            assertNull(bad, Links.parse(bad))
        }
    }

    @Test
    fun `a look-alike host is a different site`() {
        assertEquals("https://show-up.example.evil.test", Links.parse("https://show-up.example.evil.test/sync")?.origin)
    }

    @Test
    fun `steps only go to the site someone signed in to`() {
        assertEquals(Links.SyncOnly(site, "$site/api/ingest/$token"), Links.sync(site, "/api/ingest/$token"))
        for (bad in listOf(".evil.example/api/ingest/$token", ":8443/api/ingest/$token", "@evil.example/api/ingest/$token", "/me", "")) {
            assertNull(bad, Links.sync(site, bad))
        }
    }

    @Test
    fun `from outside, only a few pages open`() {
        for (ok in listOf("", "/", "/sync", "/sync?app=missing", "/join/abcd1234?c=4827", "/api/strava/callback?state=app.x&code=y")) {
            assertTrue(ok, Links.fromOutside(site + ok) is Links.Page)
        }
        for (no in listOf("/me", "/api/app", "/api/strava/connect", "/join/", "/join/a/b", "/sync/../me", "//evil.example/sync", "/u/short")) {
            assertNull(no, Links.fromOutside(site + no))
        }
        assertTrue(Links.fromOutside("$site/u/$token") is Links.SignIn)
    }

    @Test
    fun `the link is found inside a chat message`() {
        assertEquals(Links.SignIn(site, "$site/u/$token"), Links.find("Here you go: $site/u/$token."))
        assertEquals(Links.SignIn(site, "$site/u/$token"), Links.find("<$site/u/$token> see you there"))
        assertNull(Links.find("no link here"))
        assertNull(Links.find(null))
    }
}
