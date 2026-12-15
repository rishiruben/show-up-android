// Show Up for Android. A modified, trimmed version of HC Webhook by MC.Naveen
// (https://github.com/mcnaveen/health-connect-webhook), AGPL-3.0. Modified December 2026; see NOTICE.
package com.rishiruben.showup

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.format.DateUtils
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.runtime.DisposableEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private val Brand = Color(0xFF2457C5)
private val BrandHi = Color(0xFF85A9FF)

class MainActivity : ComponentActivity() {
    /** A sync link from a showup://connect deep link, waiting for the user to confirm it. */
    private var pending by mutableStateOf<String?>(null)
    private var rejected by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handle(intent)
        if (Prefs(this).syncUrl != null) SyncWorker.schedule(this)
        setContent {
            val dark = isSystemInDarkTheme()
            MaterialTheme(
                colorScheme = if (dark) darkColorScheme(primary = BrandHi, onPrimary = Color(0xFF0B1A3D))
                else lightColorScheme(primary = Brand, onPrimary = Color.White),
            ) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    App(
                        pending = pending,
                        rejected = rejected,
                        onPendingDone = { pending = null; rejected = false },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme != "showup" || data.host != "connect") return
        val url = SyncUrl.validate(data.getQueryParameter("url"))
        if (url == null) rejected = true else pending = url
    }
}

private enum class Step { Loading, NoHealthConnect, Connect, Permissions, Ready }

@Composable
private fun App(pending: String?, rejected: Boolean, onPendingDone: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { Prefs(context) }
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    var step by remember { mutableStateOf(Step.Loading) }
    var granted by remember { mutableStateOf<Set<String>>(emptySet()) }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    var confirmName by remember { mutableStateOf<String?>(null) }
    var confirmError by remember { mutableStateOf<String?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        PermissionController.createRequestPermissionResultContract()
    ) { tick++ }

    // Re-check permissions whenever the app comes back to the front (e.g. from Health Connect settings).
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }

    LaunchedEffect(tick) {
        if (HealthConnectClient.getSdkStatus(context, Health.PROVIDER) != HealthConnectClient.SDK_AVAILABLE) {
            step = Step.NoHealthConnect
            return@LaunchedEffect
        }
        granted = try { HealthReader(context).grantedPermissions() } catch (e: Exception) { emptySet() }
        step = when {
            prefs.syncUrl == null -> Step.Connect
            !granted.containsAll(Health.REQUIRED) -> Step.Permissions
            else -> Step.Ready
        }
    }

    // Ask the server whose link this is before saving it, so people can see what they are connecting to.
    LaunchedEffect(pending) {
        confirmName = null
        confirmError = null
        val url = pending ?: return@LaunchedEffect
        val res = withContext(Dispatchers.IO) { runCatching { Http.get(url) } }.getOrNull()
        when {
            res == null -> confirmError = "Couldn't reach ${SyncUrl.host(url)}. Check the connection and try again."
            res.code == 404 -> confirmError = "That server doesn't recognise this sync link."
            res.code !in 200..299 -> confirmError = "The server answered ${res.code}."
            else -> confirmName = runCatching { JSONObject(res.body).optString("name") }.getOrNull().orEmpty()
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Show Up", fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Text(
            "Sends your daily steps and workouts from Health Connect to your Show Up competition.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (rejected) {
            Panel("That link isn't a Show Up sync link") {
                Text("Open the Sync page on the Show Up website and tap Connect phone again.")
                TextButton(onClick = onPendingDone) { Text("Dismiss") }
            }
        }

        if (pending != null) {
            Panel("Connect this phone?") {
                when {
                    confirmError != null -> Text(confirmError!!)
                    confirmName == null -> Text("Checking the link with ${SyncUrl.host(pending)}…")
                    confirmName!!.isNotBlank() -> Text("Steps and workouts will go to ${confirmName}'s account on ${SyncUrl.host(pending)}.")
                    else -> Text("Steps and workouts will go to ${SyncUrl.host(pending)}.")
                }
                Row2(
                    primary = "Connect",
                    primaryEnabled = confirmName != null,
                    onPrimary = {
                        prefs.syncUrl = pending
                        prefs.accountName = confirmName?.takeIf { it.isNotBlank() }
                        onPendingDone()
                        tick++
                        if (granted.containsAll(Health.REQUIRED)) {
                            SyncWorker.schedule(context)
                            scope.launch { busy = true; note = Sync.run(context).message; busy = false }
                        }
                    },
                    secondary = "Cancel",
                    onSecondary = onPendingDone,
                )
            }
        }

        when (step) {
            Step.Loading -> {}
            Step.NoHealthConnect -> Panel("Health Connect is needed") {
                Text("Install or update Health Connect from the Play Store, then come back.")
                Button(onClick = { openStore(context, Health.PROVIDER) }) { Text("Open Play Store") }
            }
            Step.Connect -> if (pending == null) Panel("Step 1 of 2: Connect") {
                Text("On this phone, open the Show Up website, go to Sync, and tap Connect phone. It opens this app with your personal link.")
            }
            Step.Permissions -> Panel("Step 2 of 2: Allow access") {
                Text("Show Up reads Steps, Exercise and Distance. It can't read anything else, and it can't write to Health Connect.")
                Button(onClick = {
                    val ask = Health.ALL.toMutableSet()
                    if (runCatching { HealthReader(context).backgroundReadAvailable() }.getOrDefault(false)) ask += Health.BACKGROUND
                    permissionLauncher.launch(ask)
                }) { Text("Allow access") }
            }
            Step.Ready -> {
                val bgOk = Health.BACKGROUND in granted
                Panel(prefs.accountName?.let { "Syncing for $it" } ?: "Syncing") {
                    Text(
                        if (bgOk) "Show Up sends your last ${Sync.DAYS} days about every 30 minutes, even when the app is closed."
                        else "Show Up sends your last ${Sync.DAYS} days about every 30 minutes."
                    )
                    val at = prefs.lastAttemptAt
                    Text(
                        if (at == 0L) "Nothing sent yet."
                        else "${if (prefs.lastOk) "Last sync" else "Last try"} ${DateUtils.getRelativeTimeSpanString(at)}: ${prefs.lastMessage.orEmpty()}",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    note?.let { Text(it, fontWeight = FontWeight.Medium) }
                    Button(enabled = !busy, onClick = {
                        scope.launch {
                            busy = true
                            note = Sync.run(context).message
                            busy = false
                            tick++
                        }
                    }) { Text(if (busy) "Syncing…" else "Sync now") }
                }
                if (!bgOk && runCatching { HealthReader(context).backgroundReadAvailable() }.getOrDefault(false)) {
                    Panel("Allow background sync") {
                        Text("Without this, Show Up only syncs while it is open.")
                        OutlinedButton(onClick = { permissionLauncher.launch(setOf(Health.BACKGROUND)) }) { Text("Allow in background") }
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        PrivacyNote(
            connected = prefs.syncUrl != null,
            onDisconnect = {
                SyncWorker.cancel(context)
                prefs.clear()
                note = null
                tick++
            },
        )
    }
}

@Composable
private fun Panel(title: String, content: @Composable () -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
            content()
        }
    }
}

@Composable
private fun Row2(primary: String, primaryEnabled: Boolean, onPrimary: () -> Unit, secondary: String, onSecondary: () -> Unit) {
    androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(enabled = primaryEnabled, onClick = onPrimary) { Text(primary) }
        OutlinedButton(onClick = onSecondary) { Text(secondary) }
    }
}

@Composable
private fun PrivacyNote(connected: Boolean, onDisconnect: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Privacy", fontWeight = FontWeight.SemiBold)
        Text(
            "Show Up sends daily step totals and workout sessions (type, time, length and distance) from the last ${Sync.DAYS} days to the one link you connected, over HTTPS only. " +
                "It has no ads, analytics or other servers. Disconnecting deletes the link from this phone.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 14.sp,
        )
        Text(
            "Show Up is free software (AGPL-3.0), a trimmed version of HC Webhook by MC.Naveen. Version ${BuildConfig.VERSION_NAME}.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 14.sp,
        )
        androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = { openUrl(context, "https://github.com/rishiruben/show-up-android") }) { Text("Source code") }
            if (connected) TextButton(onClick = onDisconnect) { Text("Disconnect") }
        }
    }
}

private fun openUrl(context: android.content.Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        // No browser installed; nothing useful to do.
    }
}

private fun openStore(context: android.content.Context, pkg: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        openUrl(context, "https://play.google.com/store/apps/details?id=$pkg")
    }
}
