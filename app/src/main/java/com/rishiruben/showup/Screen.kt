// Show Up for Android. A modified, trimmed version of HC Webhook by MC.Naveen
// (https://github.com/mcnaveen/health-connect-webhook), AGPL-3.0. Modified December 2026; see NOTICE.
package com.rishiruben.showup

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils

/** One of the few screens the app draws itself: a title, a short text and up to two buttons. Everything else is the website. */
class Screen(
    val title: String,
    val text: String,
    val primary: Action? = null,
    val secondary: Action? = null,
    /** An address to check before going on. It gets its own line, because a long one breaks badly inside a title. */
    val address: String? = null,
    /** Something is happening; shown instead of the buttons. */
    val busy: Boolean = false,
    /** Goes away by itself once the page is there. */
    val untilPage: Boolean = false,
    /** What "back" does. Null leaves the app. */
    val back: (() -> Unit)? = null,
) {
    class Action(val label: String, val run: () -> Unit)
}

/** The website's own colours, for a page that is light or dark. */
private class Tones(val ink: Color, val soft: Color, val button: Color, val onButton: Color, val quiet: Color)

private val Light = Tones(Color(0xFF15171C), Color(0xFF565B67), Color(0xFF15171C), Color(0xFFFFFFFF), Color(0xFFF1F2F5))
private val Dark = Tones(Color(0xFFF1F2F4), Color(0xFFABAFBA), Color(0xFFF1F2F4), Color(0xFF15171C), Color(0xFF1B1D23))

/** The website's font. One file holds every weight. */
private val Sans = FontFamily(sans(FontWeight.Normal), sans(FontWeight.SemiBold), sans(FontWeight.Bold))

@OptIn(ExperimentalTextApi::class)
private fun sans(weight: FontWeight): Font =
    Font(R.font.instrument_sans, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))

fun isDark(color: Int): Boolean = ColorUtils.calculateLuminance(color) < 0.4

@Composable
fun ScreenView(screen: Screen, page: Int) {
    val tones = if (isDark(page)) Dark else Light
    Surface(Modifier.fillMaxSize(), color = Color(page), contentColor = tones.ink) {
        Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 480.dp).fillMaxSize().padding(horizontal = 24.dp)) {
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 56.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // The launcher icon: Android shows the middle two thirds of its drawing.
                    Box(
                        Modifier.padding(bottom = 12.dp).size(56.dp).clip(RoundedCornerShape(15.dp)).background(colorResource(R.color.brand)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = null, Modifier.requiredSize(84.dp))
                    }
                    Text(
                        screen.title,
                        Modifier.semantics { heading() },
                        fontSize = 30.sp,
                        lineHeight = 35.sp,
                        letterSpacing = (-0.6).sp,
                        fontFamily = Sans,
                        fontWeight = FontWeight.Bold,
                    )
                    screen.address?.let { Text(it, fontSize = 17.sp, lineHeight = 25.sp, fontFamily = Sans, fontWeight = FontWeight.SemiBold) }
                    Text(screen.text, color = tones.soft, fontSize = 17.sp, lineHeight = 25.sp, fontFamily = Sans)
                }
                Column(Modifier.padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (screen.busy) {
                        Box(Modifier.fillMaxWidth().heightIn(min = 52.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(28.dp), color = tones.ink, strokeWidth = 3.dp)
                        }
                    } else {
                        screen.primary?.let { WideButton(it, tones.button, tones.onButton) }
                        screen.secondary?.let { WideButton(it, tones.quiet, tones.ink) }
                    }
                }
            }
        }
    }
}

@Composable
private fun WideButton(action: Screen.Action, color: Color, textColor: Color) {
    Button(
        onClick = action.run,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = textColor),
    ) {
        Text(action.label, fontSize = 16.sp, fontFamily = Sans, fontWeight = FontWeight.SemiBold)
    }
}
