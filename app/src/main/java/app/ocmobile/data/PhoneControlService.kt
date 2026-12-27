package app.ocmobile.data

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import app.ocmobile.Graph
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Eliane's accessibility service: the hands of "Controle do celular".
 * Reads the visible tree (passwords masked), taps/scrolls/types by node or
 * gesture, global actions, screenshot (Android 11+, user-confirmed), and the
 * floating ■ Parar + confirmation overlays (TYPE_ACCESSIBILITY_OVERLAY, so no
 * separate overlay permission). It records nothing: events only track the
 * foreground package name, never screen content.
 */
class ElianeAccessibilityService : AccessibilityService() {
    @Volatile var currentPackage: String? = null
        private set

    private val main = Handler(Looper.getMainLooper())
    private var stopView: View? = null
    private var confirmView: View? = null
    private var idleCheckRunning = false

    override fun onServiceConnected() {
        PhoneControl.service = this
        PhoneControl.log("acessibilidade", "serviço conectado")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event?.packageName?.toString()?.takeIf { it.isNotBlank() }?.let { currentPackage = it }
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        hideStopOverlay(); hideConfirmOverlay()
        if (PhoneControl.service === this) PhoneControl.service = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        hideStopOverlay(); hideConfirmOverlay()
        if (PhoneControl.service === this) PhoneControl.service = null
        super.onDestroy()
    }

    // ---------- overlays (Parar + confirmation), main thread ----------

    private fun overlayParams(wrap: Boolean = true) = WindowManager.LayoutParams(
        if (wrap) WindowManager.LayoutParams.WRAP_CONTENT else (resources.displayMetrics.widthPixels * 0.86).toInt(),
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
    )

    fun showStopOverlay() {
        main.post {
            if (stopView != null) { scheduleIdleCheck(); return@post }
            val wm = getSystemService(WindowManager::class.java) ?: return@post
            val btn = Button(this).apply {
                text = "■ Parar"
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.rgb(190, 24, 93))
                setPadding(36, 18, 36, 18)
                setOnClickListener { PhoneControl.stop() }
            }
            val lp = overlayParams().apply {
                gravity = Gravity.TOP or Gravity.END
                x = 16; y = 120
            }
            runCatching { wm.addView(btn, lp); stopView = btn }
            scheduleIdleCheck()
        }
    }

    fun hideStopOverlay() {
        main.post {
            stopView?.let { v -> runCatching { getSystemService(WindowManager::class.java)?.removeView(v) } }
            stopView = null
        }
    }

    private fun scheduleIdleCheck() {
        if (idleCheckRunning) return
        idleCheckRunning = true
        main.postDelayed({
            idleCheckRunning = false
            PhoneControl.sessionIdleExpired()
            if (stopView != null) scheduleIdleCheck()
        }, 10_000)
    }

    fun showConfirmOverlay(description: String, answer: (Boolean) -> Unit) {
        main.post {
            hideConfirmOverlayNow()
            val wm = getSystemService(WindowManager::class.java) ?: run { answer(false); return@post }
            val panel = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(Color.rgb(17, 24, 39))
                setPadding(44, 36, 44, 36)
            }
            panel.addView(TextView(this).apply {
                text = "Eliane — confirmar ação"
                setTextColor(Color.WHITE); textSize = 17f
            })
            panel.addView(TextView(this).apply {
                text = description
                setTextColor(Color.rgb(209, 213, 219)); textSize = 15f
                setPadding(0, 20, 0, 24)
            })
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(Button(this).apply {
                text = "Cancelar"
                setOnClickListener { hideConfirmOverlay(); answer(false) }
            })
            row.addView(Button(this).apply {
                text = "Confirmar"
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.rgb(190, 24, 93))
                setOnClickListener { hideConfirmOverlay(); answer(true) }
            })
            panel.addView(row)
            val lp = overlayParams(wrap = false).apply {
                gravity = Gravity.CENTER
                flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            }
            runCatching { wm.addView(panel, lp); confirmView = panel }
                .onFailure { answer(false) }
        }
    }

    fun hideConfirmOverlay() { main.post { hideConfirmOverlayNow() } }

    private fun hideConfirmOverlayNow() {
        confirmView?.let { v -> runCatching { getSystemService(WindowManager::class.java)?.removeView(v) } }
        confirmView = null
    }

    // ---------- screen reading ----------

    private fun nodeText(n: AccessibilityNodeInfo): String =
        (n.text?.toString()?.takeIf { it.isNotBlank() }
            ?: n.contentDescription?.toString()?.takeIf { it.isNotBlank() } ?: "").trim()

    private fun collect(root: AccessibilityNodeInfo, cap: Int = 500): List<AccessibilityNodeInfo> {
        val out = mutableListOf<AccessibilityNodeInfo>()
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.add(root)
        while (stack.isNotEmpty() && out.size < cap) {
            val n = stack.removeLast()
            out.add(n)
            for (i in n.childCount - 1 downTo 0) n.getChild(i)?.let { stack.add(it) }
        }
        return out
    }

    /** Visible texts/buttons with tap coordinates. Password content is never included. */
    fun snapshot(): String {
        val root = rootInActiveWindow ?: error("Não consegui ler a tela atual (janela ativa indisponível). Desbloqueie o celular e tente de novo.")
        val pkg = root.packageName?.toString() ?: currentPackage ?: "?"
        val lines = mutableListOf<String>()
        val seen = HashSet<String>()
        for (n in collect(root)) {
            if (lines.size >= 140) break
            val bounds = Rect().also { n.getBoundsInScreen(it) }
            if (bounds.width() <= 0 || bounds.height() <= 0) continue
            val label = if (n.isPassword) "(campo de senha)" else nodeText(n)
            if (label.isBlank() && !n.isClickable && !n.isEditable) continue
            val kind = when {
                n.isEditable -> "campo de texto"
                n.isClickable -> "tocável"
                else -> "texto"
            }
            val line = "• ${label.ifBlank { "(sem texto)" }.take(90)} [$kind] @${bounds.centerX()},${bounds.centerY()}"
            if (seen.add(line)) lines.add(line)
        }
        val w = resources.displayMetrics.widthPixels
        val h = resources.displayMetrics.heightPixels
        return "Tela atual (app: $pkg, ${w}x$h). Textos e botões visíveis:\n" +
            if (lines.isEmpty()) "(nenhum texto legível nesta tela)" else lines.joinToString("\n")
    }

    fun nodeTextAt(x: Int, y: Int): String? {
        val root = rootInActiveWindow ?: return null
        return collect(root)
            .map { n -> n to Rect().also { n.getBoundsInScreen(it) } }
            .filter { (_, r) -> r.contains(x, y) && r.width() > 0 }
            .minByOrNull { (_, r) -> r.width().toLong() * r.height() }
            ?.let { (n, _) -> if (n.isPassword) "senha" else nodeText(n).ifBlank { null } }
    }

    // ---------- actions ----------

    private fun findNode(query: String): AccessibilityNodeInfo? {
        val root = rootInActiveWindow ?: return null
        val wanted = Conversations.fold(query)
        val candidates = collect(root).mapNotNull { n ->
            if (n.isPassword) return@mapNotNull null
            val label = Conversations.fold(nodeText(n))
            if (label.isBlank()) return@mapNotNull null
            val score = when {
                label == wanted -> 0
                label.startsWith(wanted) -> 1
                label.contains(wanted) -> 2
                wanted.contains(label) && label.length >= 3 -> 3
                else -> return@mapNotNull null
            }
            Triple(score, if (n.isClickable || n.isEditable) 0 else 1, n)
        }
        return candidates.minWithOrNull(compareBy({ it.first }, { it.second },
            { nodeText(it.third).length }))?.third
    }

    suspend fun tapText(query: String): Boolean {
        val node = findNode(query) ?: return false
        var cur: AccessibilityNodeInfo? = node
        repeat(7) {
            val n = cur ?: return@repeat
            if (n.isClickable && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            cur = n.parent
        }
        val r = Rect().also { node.getBoundsInScreen(it) }
        return r.width() > 0 && tapXY(r.centerX(), r.centerY())
    }

    suspend fun tapXY(x: Int, y: Int): Boolean {
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        return gesture(GestureDescription.StrokeDescription(path, 0, 90))
    }

    suspend fun scroll(down: Boolean): Boolean {
        val root = rootInActiveWindow
        val scrollable = root?.let { collect(it).firstOrNull { n -> n.isScrollable } }
        if (scrollable != null) {
            val action = if (down) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            if (scrollable.performAction(action)) return true
        }
        val w = resources.displayMetrics.widthPixels
        val h = resources.displayMetrics.heightPixels
        val path = Path().apply {
            moveTo(w / 2f, if (down) h * 0.72f else h * 0.30f)
            lineTo(w / 2f, if (down) h * 0.30f else h * 0.72f)
        }
        return gesture(GestureDescription.StrokeDescription(path, 0, 320))
    }

    private suspend fun gesture(stroke: GestureDescription.StrokeDescription): Boolean {
        val done = CompletableDeferred<Boolean>()
        val ok = dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(),
            object : GestureResultCallback() {
                override fun onCompleted(g: GestureDescription?) { done.complete(true) }
                override fun onCancelled(g: GestureDescription?) { done.complete(false) }
            }, main)
        if (!ok) return false
        return withTimeoutOrNull(3_000) { done.await() } ?: false
    }

    data class Field(val isPassword: Boolean)

    fun focusedField(): Field? {
        val focused = findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (focused != null && focused.isEditable) return Field(focused.isPassword)
        val root = rootInActiveWindow ?: return null
        val editable = collect(root).firstOrNull { it.isEditable && it.isFocused }
            ?: collect(root).firstOrNull { it.isEditable }
        return editable?.let { Field(it.isPassword) }
    }

    suspend fun typeText(text: String, append: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        val field = findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable }
            ?: collect(root).firstOrNull { it.isEditable && it.isFocused }
            ?: collect(root).firstOrNull { it.isEditable }
            ?: return false
        field.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        delay(150)
        val current = if (field.isPassword) "" else field.text?.toString().orEmpty()
        if (append && field.isPassword && current.isNotEmpty()) return false
        val value = if (append) current + text else text
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }
        return field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun global(name: String): Boolean = performGlobalAction(when (name) {
        "back" -> GLOBAL_ACTION_BACK
        "home" -> GLOBAL_ACTION_HOME
        "recents" -> GLOBAL_ACTION_RECENTS
        "notifications" -> GLOBAL_ACTION_NOTIFICATIONS
        else -> return false
    })

    /** Screenshot (Android 11+), overlays hidden first; saved only on this phone. */
    suspend fun screenshot(): String {
        if (Build.VERSION.SDK_INT < 30)
            error("Print de tela pelo controle precisa de Android 11 ou mais novo.")
        val hadStop = stopView != null
        hideStopOverlay(); hideConfirmOverlay()
        delay(250)
        try {
            val shot = CompletableDeferred<Bitmap>()
            takeScreenshot(Display.DEFAULT_DISPLAY, Executors.newSingleThreadExecutor(),
                object : TakeScreenshotCallback {
                    override fun onSuccess(result: ScreenshotResult) {
                        val bmp = Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace)
                            ?.copy(Bitmap.Config.ARGB_8888, false)
                        result.hardwareBuffer.close()
                        if (bmp != null) shot.complete(bmp)
                        else shot.completeExceptionally(IllegalStateException("Print vazio."))
                    }
                    override fun onFailure(errorCode: Int) {
                        shot.completeExceptionally(IllegalStateException(
                            "O Android recusou o print (código $errorCode). Telas protegidas/banco podem bloquear captura."))
                    }
                })
            val bmp = withTimeoutOrNull(8_000) { shot.await() }
                ?: error("O print demorou demais e foi cancelado.")
            val name = "print-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".jpg"
            val dest = File(Graph.paths.host("/root/outbox/screenshots"), name)
                .apply { parentFile?.mkdirs() }
            dest.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            bmp.recycle()
            return "/root/outbox/screenshots/$name"
        } finally {
            if (hadStop && PhoneControl.active.value) showStopOverlay()
        }
    }
}
