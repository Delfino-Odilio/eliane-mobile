package app.ocmobile.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import app.ocmobile.Graph
import app.ocmobile.ui.Nav
import app.ocmobile.ui.components.IconBtn
import app.ocmobile.ui.components.OcSwitch
import app.ocmobile.ui.components.SectionLabel
import app.ocmobile.ui.components.SettingsGroup
import app.ocmobile.ui.components.SettingsRow
import app.ocmobile.ui.components.TopBar
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.screenBackdrop

/** Settings → Appearance → Winter: the whole winter look on or off, and each part of it on its own. */
@Composable
fun WinterScreen(nav: Nav) {
    val prefs = Graph.prefs
    Column(Modifier.fillMaxSize().screenBackdrop("WinterScreen")) {
        TopBar("Winter", left = { IconBtn(Ic.Back, { nav.pop() }) }, serif = true)
        Column(Modifier.weight(1f).verticalScroll(app.ocmobile.ui.components.rememberKeptScroll("WinterScreen")).navigationBarsPadding().padding(bottom = 32.dp)) {
            SettingsGroup {
                SettingsRow("Winter look", subtitle = "From 1 December to 15 January", icon = Ic.Sparkle, trailing = { OcSwitch(prefs.winter) { prefs.winter = it } })
            }
            Spacer(Modifier.height(8.dp))
            Column(Modifier.alpha(if (prefs.winter) 1f else 0.4f)) {
                SectionLabel("What stays")
                SettingsGroup {
                    Part("Winter icons in the app", "Snowflakes, fir trees and a jingle bell in place of the usual icons inside the app", prefs.winterIcons) { prefs.winterIcons = it }
                    Part("Frost while it works", "A line of frost runs round the input while the agent works", prefs.winterFrost) { prefs.winterFrost = it }
                    Part("Falling snow", "Snow falls on the home screen", prefs.winterSnowfall) { prefs.winterSnowfall = it }
                    Part("New Year countdown", "Days, hours, minutes and seconds to 1 January, then a day of fireworks", prefs.winterCountdown) { prefs.winterCountdown = it }
                    Part("Snowflake by the model", "The chosen model is marked with a turning snowflake", prefs.winterFlake) { prefs.winterFlake = it }
                }
            }
        }
    }
}

@Composable
private fun Part(title: String, subtitle: String, on: Boolean, set: (Boolean) -> Unit) {
    val enabled = Graph.prefs.winter
    SettingsRow(title, subtitle = subtitle, trailing = { OcSwitch(on) { if (enabled) set(it) } }, onClick = if (enabled) ({ set(!on) }) else null)
}
