package app.ocmobile.data

import java.net.URI

/**
 * HTTP sem criptografia só para endereço local/privado.
 *
 * Senha (Basic Auth), chave de API e conversa nunca vão por `http://` para endereço
 * público: quem estiver no caminho lê tudo. HTTPS é sempre permitido. HTTP é
 * permitido sem fricção para loopback, rede local privada (10/8, 172.16/12,
 * 192.168/16), link-local, Tailscale (100.64/10), nomes `.local`/`.localhost` e
 * nome simples de máquina da rede local (ex.: "laptop:4096").
 *
 * Nome de domínio público é tratado como público mesmo se um dia resolver para IP
 * privado: não fazemos DNS aqui (evita TOCTOU entre conferir e conectar). Para
 * acessar de fora, o caminho é HTTPS ou VPN/Tailscale.
 */
object HttpGuard {
    const val BLOCKED_MESSAGE =
        "Endereço público por HTTP bloqueado: a senha e a conversa iriam sem criptografia. " +
            "Use HTTPS, VPN/Tailscale ou um endereço da rede local (ex.: 192.168.0.5, 10.0.0.5 ou o 100.x do Tailscale)."

    /** true quando [rawUrl] pode receber senha/conversa: HTTPS, ou HTTP local/privado. */
    fun isSafe(rawUrl: String): Boolean {
        val u = rawUrl.trim()
        if (u.isEmpty()) return false
        val withScheme = if ("://" in u) u else "http://$u"
        val uri = runCatching { URI(withScheme) }.getOrNull() ?: return false
        return when (uri.scheme?.lowercase()) {
            "https" -> !uri.host.isNullOrBlank()
            "http" -> isLocalHost(uri.host)
            else -> false
        }
    }

    /** Aviso para mostrar na tela antes de tentar, ou null quando está tudo bem. */
    fun warning(rawUrl: String): String? =
        if (rawUrl.isBlank() || isSafe(rawUrl)) null else BLOCKED_MESSAGE

    /** Barra a chamada antes de qualquer senha sair do aparelho. */
    fun requireSafe(rawUrl: String) {
        if (!isSafe(rawUrl)) throw IllegalArgumentException(BLOCKED_MESSAGE)
    }

    private fun isLocalHost(hostRaw: String?): Boolean {
        var host = hostRaw?.trim()?.lowercase()?.removeSuffix(".") ?: return false
        if (host.isEmpty()) return false
        if (host.startsWith("[") && host.endsWith("]")) host = host.substring(1, host.length - 1)
        if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local")) return true
        // nome simples, sem domínio: máquina da rede local ("laptop", "pc-casa")
        if ('.' !in host && ':' !in host) return host.all { it.isLetterOrDigit() || it == '-' || it == '_' }
        parseIpv4(host)?.let { return isPrivateIpv4(it) }
        if (':' in host) return isPrivateIpv6(host)
        return false
    }

    /** IPv4 estrito: 4 octetos decimais, sem zero à esquerda (ambíguo/octal em alguns parsers). */
    private fun parseIpv4(host: String): IntArray? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val out = IntArray(4)
        for ((i, p) in parts.withIndex()) {
            if (p.isEmpty() || p.length > 3 || !p.all { it.isDigit() }) return null
            if (p.length > 1 && p[0] == '0') return null
            out[i] = p.toInt()
            if (out[i] > 255) return null
        }
        return out
    }

    private fun isPrivateIpv4(o: IntArray): Boolean = when {
        o[0] == 127 -> true // loopback 127/8
        o[0] == 10 -> true // 10/8
        o[0] == 172 && o[1] in 16..31 -> true // 172.16/12
        o[0] == 192 && o[1] == 168 -> true // 192.168/16
        o[0] == 169 && o[1] == 254 -> true // link-local
        o[0] == 100 && o[1] in 64..127 -> true // Tailscale/CGNAT 100.64/10
        o.all { it == 0 } -> true // 0.0.0.0, este aparelho
        else -> false
    }

    /** IPv6 literal: ::1, fe80::/10 (link-local), fc00::/7 (unique-local) e ::ffff:<ipv4 privado>. */
    private fun isPrivateIpv6(hostRaw: String): Boolean {
        var host = hostRaw.substringBefore('%') // zona de interface, ex.: fe80::1%wlan0
        // IPv4 embutido no fim (::ffff:192.168.0.5): vira dois grupos hex
        if ('.' in host) {
            val cut = host.lastIndexOf(':')
            if (cut < 0) return false
            val v4 = parseIpv4(host.substring(cut + 1)) ?: return false
            host = host.substring(0, cut + 1) +
                ((v4[0] shl 8) or v4[1]).toString(16) + ":" + ((v4[2] shl 8) or v4[3]).toString(16)
        }
        val halves = host.split("::")
        if (halves.size > 2) return false
        fun groups(s: String): List<Int>? =
            if (s.isEmpty()) emptyList()
            else s.split(':').map { g -> g.toIntOrNull(16)?.takeIf { g.length in 1..4 && it in 0..0xffff } ?: return null }
        val left = groups(halves[0]) ?: return false
        val right = if (halves.size == 2) groups(halves[1]) ?: return false else emptyList()
        val all: List<Int> = when {
            halves.size == 1 -> left.takeIf { it.size == 8 } ?: return false
            left.size + right.size > 7 -> return false
            else -> left + List(8 - left.size - right.size) { 0 } + right
        }
        if (all.all { it == 0 }) return true // ::, este aparelho
        if (all.dropLast(1).all { it == 0 } && all.last() == 1) return true // ::1 loopback
        if (all[0] in 0xfe80..0xfebf) return true // fe80::/10
        if (all[0] in 0xfc00..0xfdff) return true // fc00::/7
        // ::ffff:a.b.c.d mapeado: vale a regra do IPv4
        if (all.take(5).all { it == 0 } && all[5] == 0xffff) {
            return isPrivateIpv4(intArrayOf(all[6] shr 8, all[6] and 0xff, all[7] shr 8, all[7] and 0xff))
        }
        return false
    }
}
