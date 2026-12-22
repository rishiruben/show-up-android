// Show Up for Android. A modified, trimmed version of HC Webhook by MC.Naveen
// (https://github.com/mcnaveen/health-connect-webhook), AGPL-3.0. Modified December 2026; see NOTICE.
package com.rishiruben.showup

import android.content.Context
import android.content.pm.PackageManager
import android.os.PowerManager
import androidx.health.connect.client.HealthConnectClient
import org.json.JSONObject
import kotlin.coroutines.cancellation.CancellationException

/** What this phone can do right now, for the website's Sync page. The names match PhoneState in its app-bridge.ts. */
object Phone {
    fun hasHealthConnect(context: Context): Boolean =
        HealthConnectClient.getSdkStatus(context, Health.PROVIDER) == HealthConnectClient.SDK_AVAILABLE

    /** What Show Up may read. Empty when Health Connect is missing. */
    suspend fun granted(context: Context): Set<String> = try {
        if (hasHealthConnect(context)) HealthReader(context).grantedPermissions() else emptySet()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        emptySet()
    }

    /** Some phones only let apps read Health Connect while they are open. */
    fun canReadInBackground(context: Context): Boolean =
        hasHealthConnect(context) && runCatching { HealthReader(context).backgroundReadAvailable() }.getOrDefault(false)

    suspend fun state(context: Context, syncing: Boolean): JSONObject {
        val prefs = Prefs(context)
        val granted = granted(context)
        val health = when (HealthConnectClient.getSdkStatus(context, Health.PROVIDER)) {
            HealthConnectClient.SDK_AVAILABLE -> if (granted.containsAll(Health.REQUIRED)) "ready" else "ask"
            HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> if (hasProvider(context)) "update" else "install"
            else -> "none"
        }
        return JSONObject()
            .put("health", health)
            .put("background", if (canReadInBackground(context)) Health.BACKGROUND in granted else JSONObject.NULL)
            .put("battery", context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName))
            .put("at", prefs.lastAttemptAt)
            .put("ok", prefs.lastOk)
            .put("text", prefs.lastMessage.orEmpty())
            .put("empty", prefs.lastEmpty)
            .put("busy", syncing)
    }

    private fun hasProvider(context: Context): Boolean = try {
        context.packageManager.getPackageInfo(Health.PROVIDER, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }
}
