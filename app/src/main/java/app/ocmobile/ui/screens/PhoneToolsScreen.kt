package app.ocmobile.ui.screens

import app.ocmobile.ui.theme.screenBackdrop
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.Graph
import app.ocmobile.api.obj
import app.ocmobile.api.str
import app.ocmobile.data.BusAlerts
import app.ocmobile.data.I18n
import app.ocmobile.data.PhoneBridge
import app.ocmobile.ui.Nav
import app.ocmobile.ui.components.IconBtn
import app.ocmobile.ui.components.OcDialog
import app.ocmobile.ui.components.OcSwitch
import app.ocmobile.ui.components.OcTextField
import app.ocmobile.ui.components.SectionLabel
import app.ocmobile.ui.components.SettingsGroup
import app.ocmobile.ui.components.SettingsRow
import app.ocmobile.ui.components.TopBar
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import kotlinx.coroutines.launch

/** What the agent can do on the phone: the "phone" MCP server the app runs itself. */
@Composable
fun PhoneToolsScreen(nav: Nav) {
    val c = Oc.c
    val ctx = LocalContext.current
    val prefs = Graph.prefs
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var rev by remember { mutableIntStateOf(0) }
    var showKey by remember { mutableStateOf(false) }
    LaunchedEffect(prefs.phoneTools, rev) {
        status = runCatching { Graph.api.mcpStatus().obj(PhoneBridge.NAME)?.str("status") }.getOrNull()
    }
    val off = prefs.phoneToolsOff.split(',').filter { it.isNotBlank() }.toSet()
    var locGranted by remember {
        mutableStateOf(
            ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED,
        )
    }
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        Graph.prefs.busLocationAsked = true
        locGranted = ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }
    var notifGranted by remember { mutableStateOf(app.ocmobile.data.BusPermissions.hasNotifications()) }
    val askNotif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        Graph.prefs.busNotifAsked = true
        notifGranted = app.ocmobile.data.BusPermissions.hasNotifications()
    }

    Column(Modifier.fillMaxSize().screenBackdrop("PhoneToolsScreen1")) {
        TopBar("Phone tools", left = { IconBtn(Ic.Back, { nav.pop() }) })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 32.dp)) {
            Txt(
                "OpenCode runs on this phone, so it can also act on it: read or fill the clipboard, take a photo for the chat, put files into Downloads, open links and show the sites it builds.",
                Modifier.padding(horizontal = 20.dp).padding(bottom = 14.dp), size = 15.sp, color = c.textDim, lineHeight = 21.sp,
            )
            SettingsGroup {
                SettingsRow(
                    "Let OpenCode use this phone", icon = Ic.Phone,
                    subtitle = when {
                        Graph.devices.isRemote -> "Only for the server on this phone"
                        !prefs.phoneTools -> "Off"
                        status == "connected" -> "Connected, ${PhoneBridge.enabledTools().size} tools"
                        status == null -> "Starts with the server"
                        else -> "Status: $status"
                    },
                    trailing = { OcSwitch(prefs.phoneTools) { prefs.phoneTools = it; scope.launch { PhoneBridge.register(); rev++ } } },
                )
            }
            if (prefs.phoneTools) {
                SettingsGroup {
                    SettingsRow(
                        "Location", icon = Ic.Pin,
                        subtitle = when {
                            !locGranted -> "Not allowed: tap to allow (precise or approximate)"
                            !app.ocmobile.data.BusPermissions.gpsOn() -> "Allowed, but phone location (GPS) is off"
                            app.ocmobile.data.BusPermissions.preciseLocation() -> "Allowed (precise): nearby buses and phone location"
                            else -> "Allowed (approximate): nearby buses, wider search"
                        },
                        onClick = {
                            if (locGranted) ctx.startActivity(
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            ) else askLocation.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                        },
                    )
                }
                SettingsGroup {
                    SettingsRow(
                        "Bus alert notifications", icon = Ic.Bell,
                        subtitle = if (notifGranted) "Allowed: warns when your bus is near the stop" else "Not allowed: tap to allow bus alerts",
                        onClick = {
                            if (notifGranted || android.os.Build.VERSION.SDK_INT < 33) ctx.startActivity(
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            ) else askNotif.launch(Manifest.permission.POST_NOTIFICATIONS)
                        },
                    )
                }
                SettingsGroup {
                    SettingsRow(
                        "Google Maps API key", icon = Ic.Key,
                        subtitle = if (prefs.googleMapsKey.isBlank()) "Optional: not set, using free OpenStreetMap search" else "Set: Google Maps helps find addresses and places",
                        onClick = { showKey = true },
                    )
                }
                if (showKey) {
                    var draft by remember { mutableStateOf(prefs.googleMapsKey) }
                    OcDialog("Google Maps API key", { showKey = false }, "Save", {
                        prefs.googleMapsKey = draft.trim(); showKey = false
                    }) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Txt(
                                "Optional. Google Maps Geocoding and Places make address and landmark searches more accurate in Teresina. Without a key, the app uses OpenStreetMap's free search. Create a key in Google Cloud Console with Geocoding API and Places API (New) enabled.",
                                size = 14.sp, color = c.textDim, lineHeight = 20.sp,
                            )
                            OcTextField(draft, { draft = it }, placeholder = "Paste your Google Maps API key", mono = true)
                        }
                    }
                }
                SectionLabel("Módulo Ônibus Teresina — paradas favoritas, alertas e registro")
                val alerts = remember(prefs.busAlertsJson) { BusAlerts.list() }
                if (alerts.isEmpty()) {
                    SettingsGroup {
                        SettingsRow(
                            "No favourite stops yet", icon = Ic.Bell,
                            subtitle = "Ask the assistant: “notify me when bus 202 is near the Fripisa stop”",
                        )
                    }
                } else {
                    SettingsGroup {
                        alerts.forEach { alert ->
                            SettingsRow(
                                title = alert.stopName.ifBlank { I18n.t("Stop ${alert.stopCode}") },
                                subtitle = listOf(
                                    if (alert.line.isBlank()) I18n.t("Any line") else I18n.t("Line") + " " + alert.line,
                                    I18n.t("Alerts at ${alert.thresholdMin} min or less"),
                                    I18n.t("Stop ${alert.stopCode}"),
                                ).joinToString(" · "),
                                icon = Ic.Bell,
                                trailing = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        OcSwitch(alert.enabled) { BusAlerts.setEnabled(alert.id, it) }
                                        IconBtn(Ic.Trash, { BusAlerts.remove(alert.id) })
                                    }
                                },
                            )
                        }
                    }
                }
                Txt(
                    "Alerts use the live SIU forecasts and keep working with the app closed: a discreet " +
                        "\"active bus alert\" notification stays while an alert is on, checking about every 45 s, " +
                        "and everything stops by itself when no alert is enabled. It uses little battery; " +
                        "aggressive battery savers can delay it, and Android blocks it after a force-stop until " +
                        "you open Eliane again. No GPS is used for a saved stop.",
                    Modifier.padding(horizontal = 20.dp).padding(top = 10.dp), size = 13.sp, color = c.textDim, lineHeight = 19.sp,
                )
                val busLog = remember(rev, prefs.busLog) { app.ocmobile.data.BusModuleLog.lines() }
                if (busLog.isNotEmpty()) {
                    SettingsGroup {
                        SettingsRow("Registro do módulo Ônibus", subtitle = busLog.take(5).joinToString("\n"), icon = Ic.Bell)
                    }
                }
                SectionLabel("Tools (ônibus e tela seguem os módulos: desligado some daqui para o agente)")
                SettingsGroup {
                    PhoneBridge.all.forEach { t ->
                        SettingsRow(t.title, subtitle = t.desc.substringBefore(". ").removeSuffix("."), trailing = {
                            OcSwitch(t.name !in off) { on -> prefs.phoneToolsOff = (if (on) off - t.name else off + t.name).joinToString(",") }
                        })
                    }
                }
                Txt(
                    "Try: “take a photo of the board and turn it into notes”, “save the report to Downloads”.\n\nCamera, clipboard and links work while the app is open: Android doesn't let apps do that from the background.",
                    Modifier.padding(20.dp), size = 13.sp, color = c.textDim, lineHeight = 19.sp,
                )
            }
        }
    }
}
