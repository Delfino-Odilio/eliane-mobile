package app.ocmobile.ui.components

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.Graph
import app.ocmobile.data.BusPermissions

private val BusNavy = Color(0xFF041E42)
private val BusPanel = Color(0xFF062B5B)
private val BusLine = Color(0xFF1D6FD1)
private val BusAccent = Color(0xFF2EA8FF)
private val BusSoft = Color(0xFFB9D6F5)

/**
 * Full-screen bus permission step over chat/home/voice. The conversation underneath
 * is not disposed: allowing (or "Agora não") closes this screen and the pending
 * bus question continues to its SIU answer by itself.
 */
@Composable
fun BusPermissionHost() {
    val req by BusPermissions.pending.collectAsState()
    val ctx = LocalContext.current
    var stage by remember(req) { mutableStateOf(0) }
    var notifDone by remember(req) { mutableStateOf(BusPermissions.hasNotifications()) }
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
        Graph.prefs.busNotifAsked = true
        notifDone = granted || BusPermissions.hasNotifications()
        val r = req ?: return@rememberLauncherForActivityResult
        if (r.kind == BusPermissions.Kind.NOTIFICATIONS) BusPermissions.resolve(r, granted) else stage = 0
    }
    val settingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        val r = req ?: return@rememberLauncherForActivityResult
        BusPermissions.resolve(r, when (r.kind) {
            BusPermissions.Kind.GPS_OFF -> BusPermissions.gpsOn()
            else -> BusPermissions.hasLocation()
        })
    }
    val r = req ?: return
    if (stage == 1) return
    val activity = ctx as? Activity
    val permanentLocation = r.kind == BusPermissions.Kind.LOCATION && Graph.prefs.busLocationAsked &&
        activity != null &&
        !activity.shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION) &&
        !activity.shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_COARSE_LOCATION)
    val title = when {
        permanentLocation -> "Localização desligada para a Eliane"
        r.kind == BusPermissions.Kind.NOTIFICATIONS -> "Avisos de ônibus"
        r.kind == BusPermissions.Kind.GPS_OFF -> "Localização do celular desligada"
        else -> "Permissões dos ônibus"
    }
    val body = when {
        permanentLocation -> "O Android não mostra mais o pedido de localização. Para ver os ônibus perto de você, permita em Configurações → Apps → Eliane → Permissões → Localização (precisa ou aproximada). Depois volte: sua pergunta continua e a Eliane responde."
        r.kind == BusPermissions.Kind.LOCATION -> "Para responder onde estão os ônibus perto de você em Teresina, a Eliane precisa da localização do celular. Precisa ou aproximada serve — aproximada só deixa a busca um pouco mais larga. A localização é usada só na hora da pergunta, para consultar o SIU. Permitindo aqui, sua pergunta continua sozinha."
        r.kind == BusPermissions.Kind.NOTIFICATIONS -> "Para o alerta funcionar quando o ônibus estiver perto da parada, a Eliane precisa de permissão de notificações."
        r.kind == BusPermissions.Kind.GPS_OFF -> "A permissão está dada, mas o GPS/localização do aparelho está desligado. Ligue a localização e volte: sua pergunta continua e a Eliane responde."
        else -> "Permita a localização nas configurações para ver os ônibus perto de você."
    }
    val confirm = when {
        permanentLocation || r.kind == BusPermissions.Kind.LOCATION_SETTINGS -> "Abrir configurações"
        r.kind == BusPermissions.Kind.GPS_OFF -> "Ligar localização"
        else -> "Permitir"
    }
    Box(Modifier.fillMaxSize().background(BusNavy)) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                .verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Spacer(Modifier.height(12.dp))
            Text("Controle de Ônibus", color = BusSoft, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(title, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold, lineHeight = 34.sp)
            Text(body, color = BusSoft, fontSize = 16.sp, lineHeight = 23.sp)
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(BusPanel)
                    .border(1.dp, BusLine, RoundedCornerShape(16.dp)).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                StatusRow("Localização", when {
                    BusPermissions.preciseLocation() -> "permitida (precisa)"
                    BusPermissions.hasLocation() -> "permitida (aproximada)"
                    else -> "não permitida ainda"
                }, BusPermissions.hasLocation())
                StatusRow("GPS do celular", if (BusPermissions.gpsOn()) "ligado" else "desligado", BusPermissions.gpsOn())
                StatusRow("Notificações de alerta", if (notifDone) "permitidas" else "desligadas (só para alerta)", notifDone)
            }
            Button(
                onClick = {
                    stage = 1
                    when {
                        permanentLocation || r.kind == BusPermissions.Kind.LOCATION_SETTINGS ->
                            settingsLauncher.launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
                        r.kind == BusPermissions.Kind.LOCATION ->
                            locationLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                        r.kind == BusPermissions.Kind.NOTIFICATIONS ->
                            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        r.kind == BusPermissions.Kind.GPS_OFF ->
                            settingsLauncher.launch(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                    }
                },
                modifier = Modifier.fillMaxWidth().height(54.dp),
                colors = ButtonDefaults.buttonColors(containerColor = BusAccent, contentColor = Color.White),
                shape = RoundedCornerShape(14.dp),
            ) { Text(confirm, fontSize = 17.sp, fontWeight = FontWeight.SemiBold) }
            if (r.kind == BusPermissions.Kind.LOCATION && !notifDone && android.os.Build.VERSION.SDK_INT >= 33) {
                OutlinedButton(
                    onClick = { stage = 1; notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                ) { Text("Permitir notificações de alerta também", color = BusSoft) }
            }
            TextButton(
                onClick = { BusPermissions.resolve(r, false) },
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) { Text("Agora não", color = BusSoft, fontSize = 16.sp) }
        }
    }
}

@Composable
private fun StatusRow(label: String, value: String, ok: Boolean) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(RoundedCornerShape(5.dp))
            .background(if (ok) Color(0xFF2EE66B) else Color(0xFFFFB020)))
        Text("  $label: ", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Text(value, color = BusSoft, fontSize = 15.sp)
    }
}
