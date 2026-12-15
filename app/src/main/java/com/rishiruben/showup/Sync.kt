// Show Up for Android. A modified, trimmed version of HC Webhook by MC.Naveen
// (https://github.com/mcnaveen/health-connect-webhook), AGPL-3.0. Modified December 2026; see NOTICE.
package com.rishiruben.showup

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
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

    data class Outcome(val ok: Boolean, val message: String, val retry: Boolean = false)

    private val lock = Mutex()

    suspend fun run(context: Context): Outcome = lock.withLock {
        val app = context.applicationContext
        val prefs = Prefs(app)
        val url = prefs.syncUrl ?: return@withLock Outcome(false, "Not connected yet.")
        val outcome = try {
            send(app, url)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            Outcome(false, "Health Connect blocked the read. Open Show Up and tap Allow access.")
        } catch (e: IOException) {
            Outcome(false, "Couldn't reach the server. Show Up will try again.", retry = true)
        } catch (e: Exception) {
            Outcome(false, "Sync failed (${e.javaClass.simpleName}). Show Up will try again.", retry = true)
        }
        prefs.record(outcome.ok, outcome.message)
        outcome
    }

    private suspend fun send(app: Context, url: String): Outcome {
        if (HealthConnectClient.getSdkStatus(app, Health.PROVIDER) != HealthConnectClient.SDK_AVAILABLE) {
            return Outcome(false, "Health Connect isn't available on this phone.")
        }
        val reader = HealthReader(app)
        val granted = reader.grantedPermissions()
        if (!granted.containsAll(Health.REQUIRED)) {
            return Outcome(false, "Show Up needs access to Steps and Exercise. Open it and tap Allow access.")
        }
        val zone = ZoneId.systemDefault()
        val now = Instant.now()
        val steps = reader.dailySteps(zone, DAYS)
        val workouts = reader.workouts(now.minus(Duration.ofDays(DAYS.toLong())), now, zone, Health.DISTANCE in granted)
        val body = Payload.build(steps, workouts, zone, BuildConfig.VERSION_NAME).toString()
        val res = withContext(Dispatchers.IO) { Http.post(url, body) }
        return when {
            res.code in 200..299 -> Outcome(true, summary(steps, workouts.size, zone))
            res.code == 404 -> Outcome(false, "The server doesn't know this sync link. Connect again from the Sync page.")
            res.code == 429 || res.code >= 500 -> Outcome(false, "The server is busy (${res.code}). Show Up will try again.", retry = true)
            else -> Outcome(false, "The server turned the sync down (${res.code}).")
        }
    }

    private fun summary(steps: List<DaySteps>, workouts: Int, zone: ZoneId): String {
        val today = steps.firstOrNull { it.date == LocalDate.now(zone) }?.count ?: 0L
        val w = if (workouts == 1) "1 workout" else "$workouts workouts"
        return "Sent ${String.format("%,d", today)} steps today and $w from the last $DAYS days."
    }
}
