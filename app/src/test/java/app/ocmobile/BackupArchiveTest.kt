package app.ocmobile

import app.ocmobile.data.BackupArchive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.zip.GZIPOutputStream

class BackupArchiveTest {
    @Test fun normalizeRejectsTraversalAndAbsolute() {
        assertEquals("root/a.txt", BackupArchive.normalize("./root//a.txt"))
        assertNull(BackupArchive.normalize("../root/a.txt"))
        assertNull(BackupArchive.normalize("/root/a.txt"))
        assertNull(BackupArchive.normalize("root\\a.txt"))
    }

    @Test fun patternsMatchAtAnyDepth() {
        assertTrue(BackupArchive.matchesPattern("*/.env", "root/project/.env"))
        assertTrue(BackupArchive.matchesPattern("*/logs", "root/a/b/logs"))
        assertTrue(BackupArchive.matchesPattern("root/.config/opencode/integrations/*/settings.json", "root/.config/opencode/integrations/x/settings.json"))
        assertFalse(BackupArchive.matchesPattern("*/.env", "root/project/env.txt"))
    }

    @Test fun extractSkipsDangerousEntriesAndStripsExecutable() {
        val dir = Files.createTempDirectory("backup-archive-test").toFile()
        try {
            val archive = File(dir, "backup.tar.gz")
            writeTarGz(
                archive,
                listOf(
                    TarEntry("root/ok.txt", "hello".toByteArray(), '0', 0b111_101_101),
                    TarEntry("../evil.txt", "evil".toByteArray(), '0', 0b110_100_100),
                    TarEntry("/root/abs.txt", "evil".toByteArray(), '0', 0b110_100_100),
                    TarEntry("root/link", ByteArray(0), '2', 0b111_111_111, "/etc/passwd"),
                    TarEntry("root/.local/share/opencode/auth.json", "{}".toByteArray(), '0', 0b110_100_100),
                    TarEntry("root/project/.env", "SECRET=x".toByteArray(), '0', 0b110_100_100),
                    TarEntry("root/.bashrc", "evil".toByteArray(), '0', 0b110_100_100),
                    TarEntry("root/project/.git/hooks/pre-commit", "evil".toByteArray(), '0', 0b111_101_101),
                    TarEntry("root/.local/bin/tool", "evil".toByteArray(), '0', 0b111_101_101),
                ),
            )
            val staging = File(dir, "staging")
            val result = BackupArchive.extract(
                archive,
                staging,
                listOf("root/.local/share/opencode/auth.json", "*/.env"),
            )
            assertEquals(1, result.files)
            assertTrue(result.skipped >= 8)
            val ok = File(staging, "root/ok.txt")
            assertEquals("hello", ok.readText())
            assertFalse(ok.canExecute())
            assertFalse(File(dir, "evil.txt").exists())
            assertFalse(File(staging, "root/link").exists())
            assertFalse(File(staging, "root/.bashrc").exists())
            assertFalse(File(staging, "root/project/.git/hooks/pre-commit").exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    private data class TarEntry(
        val name: String,
        val data: ByteArray,
        val type: Char,
        val mode: Int,
        val link: String = "",
    )

    private fun writeTarGz(file: File, entries: List<TarEntry>) {
        GZIPOutputStream(file.outputStream().buffered()).use { gz ->
            for (entry in entries) {
                val header = ByteArray(512)
                fun put(offset: Int, length: Int, value: String) {
                    val bytes = value.toByteArray(Charsets.UTF_8)
                    bytes.copyInto(header, offset, 0, minOf(bytes.size, length))
                }
                fun octal(offset: Int, length: Int, value: Long) {
                    put(offset, length, value.toString(8).padStart(length - 1, '0') + "\u0000")
                }
                put(0, 100, entry.name)
                octal(100, 8, entry.mode.toLong())
                octal(108, 8, 0)
                octal(116, 8, 0)
                octal(124, 12, entry.data.size.toLong())
                octal(136, 12, 0)
                for (i in 148 until 156) header[i] = ' '.code.toByte()
                header[156] = entry.type.code.toByte()
                put(157, 100, entry.link)
                put(257, 6, "ustar\u0000")
                put(263, 2, "00")
                val checksum = header.sumOf { it.toInt() and 0xFF }
                put(148, 8, checksum.toString(8).padStart(6, '0') + "\u0000 ")
                gz.write(header)
                gz.write(entry.data)
                val pad = (512 - entry.data.size % 512) % 512
                if (pad > 0) gz.write(ByteArray(pad))
            }
            gz.write(ByteArray(1024))
        }
    }
}
