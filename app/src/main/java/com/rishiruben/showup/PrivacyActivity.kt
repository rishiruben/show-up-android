// Show Up for Android. A modified, trimmed version of HC Webhook by MC.Naveen
// (https://github.com/mcnaveen/health-connect-webhook), AGPL-3.0. Modified December 2026; see NOTICE.
package com.rishiruben.showup

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge

/** What Show Up reads and where it goes. Health Connect links here, and so does the Sync page. */
class PrivacyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val prefs = Prefs(this)
        val place = prefs.syncUrl?.let { Links.parse(it) }?.let { "your account on ${it.host}" } ?: "the Show Up site you sign in to"
        val screen = Screen(
            title = "What Show Up reads",
            text = "Show Up reads your daily steps, your workouts, and the distance of each workout from Health Connect. " +
                "It can't read anything else, and it can't change anything.\n\n" +
                "It sends the last ${Sync.DAYS} days to $place, and nowhere else. It has no ads and no tracking. " +
                "Signing out stops it.\n\n" +
                "Show Up is free software (AGPL-3.0), based on HC Webhook by MC.Naveen. This is version ${BuildConfig.VERSION_NAME}.",
            primary = Screen.Action("Done") { finish() },
            secondary = Screen.Action("Source code") {
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/rishiruben/show-up-android"))) }
            },
        )
        val page = getColor(R.color.page)
        setContent { ScreenView(screen, page) }
    }
}
