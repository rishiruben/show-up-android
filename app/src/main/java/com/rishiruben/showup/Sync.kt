// Show Up for Android. A modified, trimmed version of HC Webhook by MC.Naveen
// (https://github.com/mcnaveen/health-connect-webhook), AGPL-3.0. Modified December 2026; see NOTICE.
package com.rishiruben.showup

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.coroutines.cancellation.CancellationException

object Sync {
    /** Days re-sent on every sync, so a late watch upload or an edit still arrives. */
    const val DAYS = 7

    data class Outcome(
        val ok: Boolean,
        val message: String,
        val retry: Boolean = false,
        /** It worked, but Health Connect had no steps or workouts. */
        val empty: Boolean = false,
        /** The server doesn't know the link, which happens after someone makes a new one on the website. */
        val unknownLink: Boolean = false,
    )

    private val lock = Mutex()

    suspend fun run(context: Context): Outcome = lock.withLock {
        val app = context.applicationContext
        val prefs = Prefs(app)
        var url = prefs.syncUrl ?: return@withLock Outcome(false, "Not signed in.")
        var outcome = attempt(app, url)
        if (outcome.unknownLink) {
            val fresh = freshLink(prefs)
            if (fresh != null && fresh != url) {
                prefs.syncUrl = fresh
                url = fresh
                outcome = attempt(app, url)
            }
        }
        // Someone may have signed out while this ran.
        if (prefs.syncUrl == url) prefs.record(outcome)
        outcome
    }

    private suspend fun freshLink(prefs: Prefs): String? {
        val site = prefs.site?.takeIf { prefs.signedIn } ?: return null
        val link = (Account.current(site) as? Account.Answer.Yes)?.syncUrl
        // Someone may have signed out while the site answered.
        return link.takeIf { prefs.signedIn }
    }

    private suspend fun attempt(app: Context, url: String): Outcome = try {
        send(app, url)
    } catch (e: CancellationException) {
        throw e
    } catch (e: SecurityException) {
        Outcome(false, "Health Connect didn't let Show Up read your steps and workouts.")
    } catch (e: IOException) {
        Outcome(false, "Show Up couldn't be reached. This phone tries again on its own.", retry = true)
    } catch (e: Exception) {
        Outcome(false, "Something went wrong (${e.javaClass.simpleName}). This phone tries again on its own.", retry = true)
    }

    private suspend fun send(app: Context, url: String): Outcome {
        if (!Phone.hasHealthConnect(app)) return Outcome(false, "Health Connect isn't on this phone.")
        val reader = HealthReader(app)
        val granted = reader.grantedPermissions()
        if (!granted.containsAll(Health.REQUIRED)) return Outcome(false, "Show Up isn't allowed to read your steps and workouts.")
        val zone = ZoneId.systemDefault()
        val now = Instant.now()
        val steps = reader.dailySteps(zone, DAYS)
        val workouts = reader.workouts(now.minus(Duration.ofDays(DAYS.toLong())), now, zone, Health.DISTANCE in granted)
        val body = Payload.build(steps, workouts, zone, BuildConfig.VERSION_NAME).toString()
        val res = withContext(Dispatchers.IO) { Http.post(url, body) }
        return when {
            res.code in 200..299 -> Outcome(true, summary(steps, workouts.size, zone), empty = steps.all { it.count == 0L } && workouts.isEmpty())
            res.code == 404 -> Outcome(false, "The sync link has changed. Open Show Up in your browser and tap Open Show Up on the Sync page.", unknownLink = true)
            res.code == 429 || res.code >= 500 -> Outcome(false, "Show Up is busy (${res.code}). This phone tries again on its own.", retry = true)
            else -> Outcome(false, "Show Up turned the sync down (${res.code}).")
        }
    }

    private fun summary(steps: List<DaySteps>, workouts: Int, zone: ZoneId): String {
        val today = steps.firstOrNull { it.date == LocalDate.now(zone) }?.count ?: 0L
        val w = if (workouts == 1) "1 workout" else "$workouts workouts"
        return "Sent ${String.format("%,d", today)} steps today and $w from the last $DAYS days."
    }
}
