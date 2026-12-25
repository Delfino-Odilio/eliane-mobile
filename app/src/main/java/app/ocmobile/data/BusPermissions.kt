package app.ocmobile.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import app.ocmobile.Graph
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Runtime permissions for the Teresina bus assistant, asked in context — only when a bus
 * question actually needs them, never on app start and never for a named stop (which works
 * without GPS). The UI host (BusPermissionHost, mounted in MainActivity) shows a pt-BR
 * explanation first, then the Android system dialog; a permanent denial offers the app
 * settings, and GPS switched off offers the location settings.
 */
object BusPermissions {
    enum class Kind { LOCATION, NOTIFICATIONS, GPS_OFF, LOCATION_SETTINGS }

    class Request(val kind: Kind) {
        val answer = CompletableDeferred<Boolean>()
    }

    /** The request the UI host should be showing right now, if any. */
    val pending = MutableStateFlow<Request?>(null)

    private val ctx: Context get() = Graph.app

    fun hasLocation(): Boolean =
        ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun preciseLocation(): Boolean =
        ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun gpsOn(): Boolean {
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
        return runCatching {
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }.getOrDefault(false)
    }

    fun hasNotifications(): Boolean {
        if (Build.VERSION.SDK_INT < 33) {
            val nm = ctx.getSystemService(android.app.NotificationManager::class.java)
            return nm?.areNotificationsEnabled() ?: true
        }
        return ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Makes sure a bus question can use the phone location: asks the permission in the app
     * when missing (precise or approximate — either works, approximate just widens the
     * radius), then checks GPS is actually on. Returns a clear pt-BR problem, or null
     * when everything is ready.
     */
    suspend fun ensureLocation(): String? {
        if (!hasLocation()) {
            if (!ask(Kind.LOCATION)) {
                return "Sem permissão de localização eu não consigo ver os ônibus perto de você. " +
                    "Pergunte de novo e toque em Permitir — se o Android não mostrar mais o pedido, " +
                    "permite em Configurações do Android → Apps → Eliane → Permissões → Localização. " +
                    "Você também pode perguntar por uma parada pelo nome, tipo “próximos ônibus na parada da Fripisa”."
            }
        }
        if (!gpsOn()) {
            ask(Kind.GPS_OFF)
            if (!gpsOn()) return "A localização (GPS) do celular está desligada. Ligue a localização nas configurações rápidas do Android e pergunte de novo."
        }
        return null
    }

    /** Bus alerts need notifications; returns false when the user keeps them off. */
    suspend fun ensureNotifications(): Boolean {
        if (hasNotifications()) return true
        if (Build.VERSION.SDK_INT < 33) return false // revoked in settings; nothing to prompt
        return ask(Kind.NOTIFICATIONS) && hasNotifications()
    }

    private suspend fun ask(kind: Kind): Boolean {
        val req = Request(kind)
        pending.value = req
        return try {
            withTimeoutOrNull(120_000) { req.answer.await() } ?: false
        } finally {
            if (pending.value === req) pending.value = null
        }
    }

    fun resolve(req: Request, granted: Boolean) {
        if (!req.answer.isCompleted) req.answer.complete(granted)
        if (pending.value === req) pending.value = null
    }
}
