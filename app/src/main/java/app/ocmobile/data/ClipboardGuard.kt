package app.ocmobile.data

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build

/**
 * Depois que o app captura uma chave da área de transferência, ela não fica lá para
 * qualquer outro app ler (a área de transferência é compartilhada no Android).
 * Só limpa se o conteúdo atual ainda contém a chave capturada — nunca apaga outra
 * coisa que a pessoa tenha copiado depois.
 */
object ClipboardGuard {
    fun clearIfContains(ctx: Context, secret: String) {
        if (secret.isBlank()) return
        runCatching {
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val text = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
            if (!text.contains(secret)) return
            if (Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip()
            else cm.setPrimaryClip(ClipData.newPlainText("", ""))
        }
    }
}
