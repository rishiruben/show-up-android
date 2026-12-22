// Show Up for Android. A modified, trimmed version of HC Webhook by MC.Naveen
// (https://github.com/mcnaveen/health-connect-webhook), AGPL-3.0. Modified December 2026; see NOTICE.
package com.rishiruben.showup

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.health.connect.HealthConnectManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.ViewTreeObserver
import android.webkit.CookieManager
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * The whole app: the Show Up website, and under it the sync. The app draws a screen of its own only to
 * sign someone in, and when the site can't be reached.
 */
class MainActivity : ComponentActivity(), Site.Host {
    private val prefs by lazy { Prefs(this) }
    private lateinit var root: FrameLayout
    private var site: Site? = null
    private var screens: ComposeView? = null
    private var screen by mutableStateOf<Screen?>(null)
    private var pageColor by mutableIntStateOf(Color.WHITE)

    /** Android keeps showing the app's icon until this is true. */
    private var ready = false
    private var checking: Job? = null
    private var syncing = false

    /** What the page last said. The app may still have to ask the site who that is. */
    private var pageSignedIn = false
    private var stoppedAt = 0L

    /** What the open Health Connect question asks for. */
    private var asked = emptySet<String>()

    private val askHealthConnect = registerForActivityResult(PermissionController.createRequestPermissionResultContract()) {
        lifecycleScope.launch {
            val granted = Phone.granted(this@MainActivity)
            asked.forEach { prefs.setRefusals(it, if (it in granted) 0 else prefs.refusals(it) + 1) }
            if (granted.containsAll(Health.REQUIRED)) syncNow() else sendState()
        }
    }

    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            val shown = screen
            if (shown != null) shown.back?.invoke() else site?.back()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val clear = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(clear, clear)
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        root = FrameLayout(this)
        setContentView(root)
        // The page and the screens stay clear of the phone's bars and the keyboard; the bars take the page's colour.
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val edges = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            v.setPadding(edges.left, edges.top, edges.right, edges.bottom)
            WindowInsetsCompat.CONSUMED
        }
        paint(prefs.background(isNight()) ?: getColor(R.color.page))
        keepIconUntilReady()
        onBackPressedDispatcher.addCallback(this, back)
        if (prefs.syncUrl != null) SyncWorker.schedule(this)
        when {
            !Site.isSupported(this) -> show(webViewTooOld())
            savedInstanceState == null && followLink(intent) -> {}
            else -> home(savedInstanceState?.getString(STATE_URL))
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (Site.isSupported(this)) followLink(intent)
    }

    override fun onResume() {
        super.onResume()
        val shown = screen
        site?.view?.onResume()
        when {
            site == null && shown == null -> home()
            site?.failed == true && shown?.untilPage == true -> site?.let { it.load(it.url) }
        }
        sendState()
        if (pageSignedIn && !prefs.signedIn) finishSignIn()
        // After a failed sync always: someone may be back from allowing access in the phone's settings.
        if (prefs.signedIn && (!prefs.lastOk || System.currentTimeMillis() - prefs.lastAttemptAt > SYNC_AGAIN_AFTER_MS)) syncNow()
    }

    override fun onPause() {
        site?.view?.onPause()
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        site?.let { outState.putString(STATE_URL, it.url) }
    }

    override fun onDestroy() {
        site?.close()
        super.onDestroy()
    }

    // Links that open the app

    /** True when [intent] carried a link. Links are showup://open?url=https://..., or "connect" from version 1's website. */
    private fun followLink(intent: Intent): Boolean {
        val data = intent.data ?: return false
        if (data.scheme != "showup" || !data.isHierarchical) return false
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return false
        follow(Links.fromOutside(data.getQueryParameter("url")))
        return true
    }

    private fun follow(link: Links.Target?) {
        checking?.cancel()
        when {
            link is Links.SignIn -> check(link)
            link is Links.SyncOnly && !(prefs.signedIn && prefs.site == link.origin) -> show(signInOnWebsite(link.origin))
            link != null && link.origin == prefs.site -> load(link.origin, if (link is Links.Page) link.url else "${link.origin}/sync")
            // Strava's answer belongs to someone who started in this app.
            link is Links.Page && !link.path.startsWith("/api/") -> show(confirmSite(link))
            else -> show(notALink())
        }
    }

    private fun check(link: Links.SignIn) {
        show(Screen("Checking your link", link.host, busy = true, back = ::leaveScreen))
        checking = lifecycleScope.launch {
            when (val answer = Account.open(link)) {
                is Account.Answer.Yes ->
                    if (prefs.signedIn && prefs.site == link.origin && prefs.syncUrl == answer.syncUrl) signIn(link.origin, answer)
                    else show(confirm(link, answer))
                Account.Answer.No -> show(
                    Screen(
                        "This link doesn't work any more",
                        "It may have been replaced by a newer one. Open Show Up in your browser, go to Sync and tap Open Show Up.",
                        primary = Screen.Action("OK", ::leaveScreen),
                        back = ::leaveScreen,
                    ),
                )
                Account.Answer.NotShowUp -> show(notALink())
                Account.Answer.Unreachable -> show(
                    Screen(
                        "Can't reach Show Up",
                        "${link.host} didn't answer. Check your internet connection, then try again.",
                        primary = Screen.Action("Try again") { check(link) },
                        secondary = Screen.Action("Cancel", ::leaveScreen),
                        back = ::leaveScreen,
                    ),
                )
            }
        }
    }

    private fun signIn(origin: String, answer: Account.Answer.Yes) {
        val cookies = CookieManager.getInstance()
        answer.cookies.forEach { cookies.setCookie(origin, it) }
        cookies.flush()
        prefs.signIn(origin, answer.syncUrl)
        SyncWorker.schedule(this)
        show(Screen("Signing in", "Opening Show Up as ${answer.name}.", busy = true, untilPage = true))
        // Without Health Connect the Sync page says what to do.
        load(origin, if (Phone.hasHealthConnect(this)) "$origin/" else "$origin/sync", forget = true)
        allowSteps()
    }

    // The screens the app draws itself

    /** What opening the app shows: the website, or how to sign in. */
    private fun home(url: String? = null) {
        val origin = prefs.site
        if (origin == null) show(start())
        else load(origin, url?.takeIf { Links.parse(it)?.origin == origin } ?: "$origin/")
    }

    private fun start(): Screen = prefs.syncUrl?.let { Links.parse(it) }?.let { signInOnWebsite(it.origin) } ?: Screen(
        "Open Show Up from your browser",
        "Go back to the Show Up page in your browser and tap Open Show Up. That signs you in here and sets up sync.",
        primary = Screen.Action("Go to my browser") {
            open(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER))
        },
        secondary = Screen.Action("Paste my link", ::paste),
    )

    /** For people who had version 1: it knows where to send steps, but not who they are. */
    private fun signInOnWebsite(origin: String) = Screen(
        "One more step",
        "Show Up is now the whole app, not only the sync. Open the Sync page in your browser and tap Open Show Up to sign in here." +
            if (prefs.syncUrl != null) " Your steps keep syncing until then." else "",
        primary = Screen.Action("Open the Sync page") { open(Intent(Intent.ACTION_VIEW, Uri.parse("$origin/sync"))) },
        secondary = Screen.Action("Paste my link", ::paste),
        back = if (prefs.site != null) ::leaveScreen else null,
    )

    private fun confirm(link: Links.SignIn, answer: Account.Answer.Yes) = Screen(
        "Continue as ${answer.name}?",
        "This phone's steps and workouts will go to ${answer.name}'s account on ${link.host}.",
        primary = Screen.Action("Continue as ${answer.name}") { signIn(link.origin, answer) },
        secondary = Screen.Action("Cancel", ::leaveScreen),
        back = ::leaveScreen,
    )

    private fun confirmSite(link: Links.Page): Screen {
        val old = prefs.syncUrl?.let { Links.parse(it) }?.takeIf { it.origin != link.origin }
        return Screen(
            "Open this Show Up site?",
            "Continue only if you know this address. Once you join or sign in there, this phone's steps and workouts go to it." +
                if (old != null) " They stop going to ${old.host}." else "",
            address = link.host,
            primary = Screen.Action("Continue") {
                if (old != null) stopSync()
                prefs.site = link.origin
                show(Screen("Opening Show Up", link.host, busy = true, untilPage = true))
                load(link.origin, link.url, forget = true)
            },
            secondary = Screen.Action("Cancel", ::leaveScreen),
            back = ::leaveScreen,
        )
    }

    private fun notALink() = Screen(
        "That isn't a Show Up link",
        "Open Show Up in your browser, go to Sync and tap Open Show Up. You can also copy your sign-in link from the Me page there and paste it here.",
        primary = Screen.Action("Paste my link", ::paste),
        secondary = Screen.Action("Cancel", ::leaveScreen),
        back = ::leaveScreen,
    )

    private fun unreachable(): Screen = Screen(
        "Can't reach Show Up",
        "Check your internet connection, or try again in a minute.",
        primary = Screen.Action("Try again") {
            show(Screen("Can't reach Show Up", "Trying again.", busy = true, untilPage = true))
            site?.let { it.load(it.url) } ?: home()
        },
        untilPage = true,
        back = if (site?.view?.canGoBack() == true) ({ site?.back() }) else null,
    )

    private fun webViewTooOld(): Screen {
        val part = WebView.getCurrentWebViewPackage()
        val name = part?.applicationInfo?.loadLabel(packageManager) ?: "Android System WebView"
        return Screen(
            "Update $name",
            "Show Up needs a newer version of it to show its pages. The update is free in the Play Store.",
            primary = Screen.Action("Open the Play Store") { openStore(part?.packageName ?: "com.google.android.webview") },
        )
    }

    private fun paste() {
        val clip = getSystemService(ClipboardManager::class.java).primaryClip
        follow(Links.find(clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()))
    }

    private fun leaveScreen() {
        checking?.cancel()
        val current = site
        when {
            current == null -> {
                show(null)
                home()
            }
            current.failed -> show(unreachable())
            else -> show(null)
        }
    }

    /** Shows one of the app's own screens over the website, or the website again when [next] is null. */
    private fun show(next: Screen?) {
        screen = next
        if (next != null) {
            letDraw()
            if (screens == null) {
                screens = ComposeView(this).also { view ->
                    view.setContent { screen?.let { ScreenView(it, pageColor) } }
                    root.addView(view, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
                }
            }
        }
        screens?.isVisible = next != null
        site?.view?.importantForAccessibility =
            if (next != null) View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        onMoved()
    }

    // The website

    private fun load(origin: String, url: String, forget: Boolean = false) {
        val current = site?.takeIf { it.origin == origin } ?: newSite(origin)
        // A link that opens a page closes whatever screen was up; the ones that wait for the page stay.
        if (screen?.untilPage == false) show(null)
        current.load(url, forget)
    }

    private fun newSite(origin: String): Site {
        site?.close()
        pageSignedIn = false
        return Site(this, origin, this).also {
            it.view.setBackgroundColor(pageColor)
            root.addView(it.view, 0, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            site = it
        }
    }

    override fun onShown() {
        letDraw()
        if (screen?.untilPage == true) show(null)
    }

    override fun onUnreachable() {
        if (screen == null || screen?.untilPage == true) show(unreachable())
    }

    override fun onMoved() {
        val shown = screen
        back.isEnabled = if (shown != null) shown.back != null else site?.view?.canGoBack() == true
    }

    override fun onSignInLink(link: Links.SignIn) = follow(link)

    override fun onOutsideLink(url: Uri) {
        if (url.scheme == "https" || url.scheme == "http") open(Intent(Intent.ACTION_VIEW, url))
    }

    override fun onStopped() {
        val url = site?.url
        site?.close()
        site = null
        val now = System.currentTimeMillis()
        val again = now - stoppedAt < 10_000
        stoppedAt = now
        when {
            again -> show(
                Screen("Show Up stopped", "Something went wrong while showing the page.", primary = Screen.Action("Try again") {
                    show(null)
                    home(url)
                }),
            )
            // In the background, wait: onResume opens it again.
            screen == null && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) -> home(url)
        }
    }

    override fun onMessage(message: JSONObject) {
        when (message.optString("type")) {
            "hello" -> {
                letDraw()
                pageSignedIn = message.optBoolean("signedIn")
                if (pageSignedIn && !prefs.signedIn) finishSignIn()
                if (!pageSignedIn && prefs.signedIn) stopSync()
            }
            "bars" -> rgb(message.optString("color"))?.let {
                paint(it)
                if (message.optBoolean("keep") && prefs.background(isNight()) != it) prefs.saveBackground(isNight(), it)
            }
            "state" -> sendState()
            "sync" -> syncNow()
            "health" -> allowSteps()
            "background" -> ask(setOf(Health.BACKGROUND), needed = setOf(Health.BACKGROUND))
            "battery" -> allowOnLowBattery()
            "store" -> openStore(Health.PROVIDER)
            "settings" -> open(Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS))
            "share" -> open(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, message.optString("text")), null))
            "about" -> startActivity(Intent(this, PrivacyActivity::class.java))
        }
    }

    // Sync

    /** Someone joined or signed in on a page. The site says who it is and where this phone's steps go. */
    private fun finishSignIn() {
        val origin = site?.origin ?: return
        lifecycleScope.launch {
            val answer = Account.current(origin) as? Account.Answer.Yes ?: return@launch
            // Someone may have signed out, or gone to another site, while this one answered.
            if (!pageSignedIn || site?.origin != origin) return@launch
            prefs.signIn(origin, answer.syncUrl)
            SyncWorker.schedule(this@MainActivity)
            if (Phone.granted(this@MainActivity).containsAll(Health.REQUIRED)) syncNow() else sendState()
        }
    }

    private fun stopSync() {
        SyncWorker.cancel(this)
        prefs.signOut()
    }

    private fun syncNow() {
        if (syncing) return
        syncing = true
        sendState()
        lifecycleScope.launch {
            val outcome = try {
                Sync.run(this@MainActivity)
            } finally {
                syncing = false
            }
            sendState()
            if (outcome.ok) site?.send(JSONObject().put("type", "refresh"))
        }
    }

    private fun sendState() {
        lifecycleScope.launch {
            site?.send(JSONObject().put("type", "state").put("state", Phone.state(this@MainActivity, syncing)))
        }
    }

    private fun allowSteps() =
        ask(if (Phone.canReadInBackground(this)) Health.ALL + Health.BACKGROUND else Health.ALL, needed = Health.REQUIRED)

    private fun ask(permissions: Set<String>, needed: Set<String>) {
        if (!Phone.hasHealthConnect(this)) return
        lifecycleScope.launch {
            val missing = needed - Phone.granted(this@MainActivity)
            when {
                missing.isEmpty() -> syncNow()
                // Health Connect stops showing its question after two refusals; its settings always work.
                missing.all { prefs.refusals(it) >= 2 } -> openPermissionSettings()
                else -> {
                    asked = permissions
                    askHealthConnect.launch(permissions)
                }
            }
        }
    }

    /** Show Up's own page in Health Connect, or its front page on phones that keep that one to themselves. */
    private fun openPermissionSettings() {
        val ours = Intent(HealthConnectManager.ACTION_MANAGE_HEALTH_PERMISSIONS).putExtra(Intent.EXTRA_PACKAGE_NAME, packageName)
        if (Build.VERSION.SDK_INT >= 34 && open(ours)) return
        if (open(Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS))) {
            Toast.makeText(this, "Tap App permissions, then Show Up.", Toast.LENGTH_LONG).show()
        }
    }

    @SuppressLint("BatteryLife")
    private fun allowOnLowBattery() {
        open(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
    }

    // Small things

    private fun openStore(id: String) {
        if (!open(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$id")))) {
            open(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$id")))
        }
    }

    private fun open(intent: Intent): Boolean = try {
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    }

    private fun isNight(): Boolean =
        resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    private fun paint(color: Int) {
        pageColor = color
        root.setBackgroundColor(color)
        site?.view?.setBackgroundColor(color)
        with(WindowCompat.getInsetsController(window, root)) {
            isAppearanceLightStatusBars = !isDark(color)
            isAppearanceLightNavigationBars = !isDark(color)
        }
    }

    private fun rgb(css: String): Int? =
        Regex("""rgb\((\d{1,3}), (\d{1,3}), (\d{1,3})\)""").matchEntire(css)?.destructured?.let { (r, g, b) -> Color.rgb(r.toInt(), g.toInt(), b.toInt()) }

    /** Opening the app goes from its icon straight to the page, without an empty screen in between. */
    private fun keepIconUntilReady() {
        root.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (ready) root.viewTreeObserver.removeOnPreDrawListener(this)
                return ready
            }
        })
        root.postDelayed(::letDraw, 3_000)
    }

    private fun letDraw() {
        if (ready) return
        ready = true
        root.invalidate()
    }

    private companion object {
        const val STATE_URL = "url"
        const val SYNC_AGAIN_AFTER_MS = 10 * 60_000L
    }
}
