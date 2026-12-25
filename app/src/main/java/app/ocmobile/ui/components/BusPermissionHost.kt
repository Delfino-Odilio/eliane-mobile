package app.ocmobile.ui.components

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.ocmobile.Graph
import app.ocmobile.data.BusPermissions

/**
 * Shows the bus permission dialogs (location, notifications, GPS off) over whatever screen
 * is open — home, chat or voice — because a natural bus question can arrive in any of them.
 * Explanation in pt-BR first; the Android system dialog only after "Permitir".
 */
@Composable
fun BusPermissionHost() {
    val req by BusPermissions.pending.collectAsState()
    val ctx = LocalContext.current
    var stage by remember(req) { mutableStateOf(0) } // 0 = explanation, 1 = waiting system/settings

    val locationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val r = req ?: return@rememberLauncherForActivityResult
        Graph.prefs.busLocationAsked = true
        BusPermissions.resolve(r, result.values.any { it })
    }
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val r = req ?: return@rememberLauncherForActivityResult
        Graph.prefs.busNotifAsked = true
        BusPermissions.resolve(r, granted)
    }
    val settingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        val r = req ?: return@rememberLauncherForActivityResult
        BusPermissions.resolve(
            r,
            when (r.kind) {
                BusPermissions.Kind.GPS_OFF -> BusPermissions.gpsOn()
                else -> BusPermissions.hasLocation()
            },
        )
    }

    val r = req ?: return
    if (stage == 1) return // system dialog / settings on top; nothing of ours to show

    val activity = ctx as? Activity
    // Asked before and Android will not show the system dialog again: permanent denial.
    val permanentLocation = r.kind == BusPermissions.Kind.LOCATION && Graph.prefs.busLocationAsked &&
        activity != null &&
        !activity.shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION) &&
        !activity.shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_COARSE_LOCATION)

    val (title, body, confirm) = when {
        permanentLocation -> Triple(
            "Localização desligada para a Eliane",
            "O Android não mostra mais o pedido de localização. Para ver os ônibus perto de você, " +
                "permita em Configurações → Apps → Eliane → Permissões → Localização (precisa ou aproximada).",
            "Abrir configurações",
        )
        r.kind == BusPermissions.Kind.LOCATION -> Triple(
            "Posso usar sua localização?",
            "Para mostrar os ônibus e paradas perto de você em Teresina, a Eliane precisa da localização do celular. " +
                "Precisa ou aproximada serve — aproximada só deixa a busca um pouco mais larga. " +
                "A localização é usada só na hora da pergunta, para consultar o SIU.",
            "Permitir",
        )
        r.kind == BusPermissions.Kind.NOTIFICATIONS -> Triple(
            "Posso te avisar do ônibus?",
            "Para o alerta funcionar quando o ônibus estiver perto da parada, a Eliane precisa de permissão de notificações.",
            "Permitir",
        )
        r.kind == BusPermissions.Kind.GPS_OFF -> Triple(
            "Localização do celular desligada",
            "A permissão está dada, mas o GPS/localização do aparelho está desligado. Ligue a localização para eu ver os ônibus perto de você.",
            "Ligar localização",
        )
        else -> Triple(
            "Localização",
            "Permita a localização nas configurações para ver os ônibus perto de você.",
            "Abrir configurações",
        )
    }

    AlertDialog(
        onDismissRequest = { BusPermissions.resolve(r, false) },
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            TextButton(onClick = {
                stage = 1
                when {
                    permanentLocation || r.kind == BusPermissions.Kind.LOCATION_SETTINGS ->
                        settingsLauncher.launch(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
                        )
                    r.kind == BusPermissions.Kind.LOCATION ->
                        locationLauncher.launch(
                            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                        )
                    r.kind == BusPermissions.Kind.NOTIFICATIONS ->
                        notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    r.kind == BusPermissions.Kind.GPS_OFF ->
                        settingsLauncher.launch(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                }
            }) { Text(confirm) }
        },
        dismissButton = {
            TextButton(onClick = { BusPermissions.resolve(r, false) }) { Text("Agora não") }
        },
    )
}
