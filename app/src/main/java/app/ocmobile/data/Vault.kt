package app.ocmobile.data

import android.util.Log
import app.ocmobile.Graph
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/**
 * A backup of what must not be lost: the account sign-in (auth.json), memory and rules.
 * Lives next to the rootfs but outside it: reinstalling the environment or "Reset runtime" doesn't touch it.
 * Android backup/transfer only carries memory and rules (see res/xml/backup_rules.xml):
 * auth.json and opencode.jsonc hold secrets and never leave this phone.
 *
 * As cópias dos segredos (auth.json, opencode.jsonc) ficam cifradas com o mesmo
 * [SecretStore] das preferências (AES-GCM, chave no Android Keystore), em arquivos
 * ".enc" ao lado do caminho antigo. Cópia antiga em texto puro é migrada na primeira
 * leitura/escrita: cifra, confere decifrando e só então apaga o puro. Se o Keystore
 * falhar, nada novo é escrito em puro e o arquivo vivo no rootfs nunca é tocado —
 * a cópia antiga fica como está e a migração tenta de novo no próximo ciclo.
 * Limite conhecido: o auth.json vivo dentro do rootfs continua em texto puro,
 * porque o OpenCode precisa lê-lo assim; aqui fecha a cópia do Vault.
 */
object Vault {
    private val root get() = File(Graph.paths.rootfs.parentFile, "vault")
    private const val AUTH = "root/.local/share/opencode/auth.json"
    private const val RULES = "root/.config/opencode/AGENTS.md" // i18n-ignore
    private const val CONFIG = "root/.config/opencode/opencode.jsonc"
    private const val MEMORY = "root/memory"
    private const val TAG = "Vault"

    /** Log de falha de cifra uma vez por processo: save() roda a cada 30 s. */
    @Volatile private var warnedEncrypt = false
    @Volatile private var warnedDecrypt = false

    private fun copyIfNewer(from: File, to: File) {
        if (!from.isFile) return
        if (to.isFile && to.length() == from.length() && to.lastModified() >= from.lastModified()) return
        to.parentFile?.mkdirs()
        from.copyTo(to, overwrite = true)
        to.setLastModified(from.lastModified())
    }

    /** Escrita atômica: arquivo temporário no mesmo diretório, fsync e rename por cima. */
    private fun writeAtomic(to: File, text: String): Boolean = runCatching {
        to.parentFile?.mkdirs()
        val tmp = File(to.parentFile, to.name + ".tmp")
        FileOutputStream(tmp).use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.flush()
            runCatching { out.fd.sync() }
        }
        if (!tmp.renameTo(to)) {
            // rename por cima pode falhar em alguns sistemas de arquivo: troca manual
            if (to.exists() && !to.delete()) { tmp.delete(); return false }
            if (!tmp.renameTo(to)) { tmp.delete(); return false }
        }
        true
    }.getOrDefault(false)

    private fun encFile(rel: String) = File(root, "$rel.enc")

    /** Decifra um arquivo ".enc"; conteúdo sem o prefixo de cifra não é aceito como cópia. */
    private fun decryptEnc(enc: File): String? {
        val stored = runCatching { enc.readText() }.getOrNull() ?: return null
        if (!SecretStore.isEncrypted(stored)) return null
        return SecretStore.decrypt(stored)
    }
    private fun plainFile(rel: String) = File(root, rel)

    /**
     * Guarda [text] cifrado em "$rel.enc". Compara pelo conteúdo decifrado (o cifrado
     * muda a cada IV, tamanho/mtime não servem). Retorna true se a cópia cifrada está
     * íntegra e igual a [text]; false se o Keystore/escrita falhou (nada em puro).
     */
    private fun saveSecret(rel: String, text: String, sourceModified: Long): Boolean {
        if (text.isEmpty()) { encFile(rel).delete(); plainFile(rel).delete(); return true }
        val enc = encFile(rel)
        if (enc.isFile) {
            val current = decryptEnc(enc)
            if (current == text) {
                plainFile(rel).delete() // legado já migrado
                return true
            }
            if (current == null && !warnedDecrypt) {
                warnedDecrypt = true
                // cópia indecifrável (chave perdida): o vivo é a verdade, ele é recifrado abaixo
                Log.w(TAG, "copia cifrada de $rel nao decifra; recifrando a partir do arquivo vivo")
            }
        }
        val cipher = SecretStore.encrypt(text)
        if (cipher == null || !SecretStore.isEncrypted(cipher)) {
            if (!warnedEncrypt) {
                warnedEncrypt = true
                Log.w(TAG, "Keystore nao respondeu; copia de $rel nao foi escrita em texto puro")
            }
            return false
        }
        // confere antes de gravar: o que foi cifrado tem que voltar igual
        if (SecretStore.decrypt(cipher) != text) {
            if (!warnedEncrypt) {
                warnedEncrypt = true
                Log.w(TAG, "cifra de $rel nao conferiu; copia nao gravada")
            }
            return false
        }
        if (!writeAtomic(enc, cipher)) return false
        if (sourceModified > 0) enc.setLastModified(sourceModified)
        plainFile(rel).delete() // migração do legado em texto puro, só depois da cifra íntegra
        return true
    }

    /** Migra a cópia antiga em texto puro para ".enc", se ela for a mais nova ou a única. */
    private fun migratePlain(rel: String) {
        val plain = plainFile(rel)
        if (!plain.isFile) return
        val enc = encFile(rel)
        val plainText = runCatching { plain.readText() }.getOrNull() ?: return
        if (enc.isFile) {
            val current = decryptEnc(enc)
            when {
                current == plainText -> { plain.delete(); return }
                // cifrado íntegro e mais novo que o puro: o puro é sobra antiga
                current != null && enc.lastModified() >= plain.lastModified() -> { plain.delete(); return }
                // puro mais novo, ou cifrado indecifrável: o puro vira a cópia cifrada
            }
        }
        saveSecret(rel, plainText, plain.lastModified())
    }

    /** From the rootfs to the vault. An empty or broken auth.json doesn't overwrite a good copy. */
    fun save() {
        runCatching {
            val rf = Graph.paths.rootfs
            val auth = File(rf, AUTH)
            if (auth.isFile && auth.length() > 2 && runCatching { JSONObject(auth.readText()).length() > 0 }.getOrDefault(false)) {
                saveSecret(AUTH, auth.readText(), auth.lastModified())
            } else migratePlain(AUTH)
            copyIfNewer(File(rf, RULES), File(root, RULES))
            val config = File(rf, CONFIG)
            if (config.isFile) saveSecret(CONFIG, config.readText(), config.lastModified()) else migratePlain(CONFIG)
            File(rf, MEMORY).listFiles()?.forEach { copyIfNewer(it, File(root, "$MEMORY/${it.name}")) }
        }
    }

    /** Restaura um segredo para o rootfs só se falta lá; decifra a cópia, legado puro é a reserva. */
    private fun restoreSecret(rel: String) {
        val target = File(Graph.paths.rootfs, rel)
        if (target.isFile) { migratePlain(rel); return }
        val enc = encFile(rel)
        val text: String? = when {
            enc.isFile -> decryptEnc(enc).also {
                if (it == null && !warnedDecrypt) {
                    warnedDecrypt = true
                    Log.w(TAG, "copia cifrada de $rel nao decifra; login pode precisar ser refeito")
                }
            }
            else -> null
        } ?: plainFile(rel).takeIf { it.isFile }?.let { runCatching { it.readText() }.getOrNull() }
        if (text != null) writeAtomic(target, text)
        migratePlain(rel)
    }

    /** From the vault to the rootfs: only what's missing there (after reinstalling the environment). */
    fun restore() {
        runCatching {
            val rf = Graph.paths.rootfs
            fun back(rel: String) { val v = File(root, rel); val t = File(rf, rel); if (v.isFile && !t.isFile) { t.parentFile?.mkdirs(); v.copyTo(t) } }
            restoreSecret(AUTH); back(RULES); restoreSecret(CONFIG)
            File(root, MEMORY).listFiles()?.forEach { back("$MEMORY/${it.name}") }
        }
    }

    /** Explicit sign-out: wipe the copy too, otherwise the sign-in would come back after a runtime reset. */
    fun forgetAccount() {
        runCatching { plainFile(AUTH).delete(); encFile(AUTH).delete() }
    }

    /** The "signed in" flag in settings comes from what's actually saved on the server; the flag itself is never reset. */
    fun reconcileAccount() {
        runCatching {
            if (Graph.prefs.signedIn.isNotBlank()) return
            val f = File(Graph.paths.rootfs, AUTH)
            if (!f.isFile) return
            val keys = JSONObject(f.readText()).keys().asSequence().toSet()
            val m = when {
                "github-copilot" in keys -> "github"
                keys.any { it == "opencode" || it == "opencode-go" || it == "google" || it == "groq" || it == "openrouter" } -> "key"
                else -> ""
            }
            if (m.isNotEmpty()) { Graph.prefs.signedIn = m; Graph.prefs.loginSeen = true }
        }
    }
}
