package app.ocmobile

import app.ocmobile.data.SafFiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lógica pura do SAF: caminhos relativos nunca saem da árvore, nomes/tipos validados. */
class SafFilesTest {
    @Test fun relativePathsInsideTree() {
        assertEquals(emptyList<String>(), SafFiles.segments(""))
        assertEquals(emptyList<String>(), SafFiles.segments("."))
        assertEquals(listOf("notas.txt"), SafFiles.segments("notas.txt"))
        assertEquals(listOf("pasta", "sub", "a.md"), SafFiles.segments("pasta/sub/a.md"))
        assertEquals(listOf("pasta", "a.md"), SafFiles.segments("pasta\\a.md"))
    }

    @Test fun escapeAttemptsRejected() {
        assertNull(SafFiles.segments("../segredo"))
        assertNull(SafFiles.segments("pasta/../../segredo"))
        assertNull(SafFiles.segments("/etc/passwd"))
        assertNull(SafFiles.segments("content://com.android.externalstorage.documents/tree/primary"))
        assertNull(SafFiles.segments("pasta/./a.txt"))
        assertNull(SafFiles.segments("a".repeat(30) + "/b".repeat(1) + "/c".repeat(25)))
    }

    @Test fun namesValidated() {
        assertTrue(SafFiles.validName("notas da Eliane.txt"))
        assertFalse(SafFiles.validName(""))
        assertFalse(SafFiles.validName(".."))
        assertFalse(SafFiles.validName("a/b"))
        assertFalse(SafFiles.validName("a:b"))
        assertFalse(SafFiles.validName("fim."))
    }

    @Test fun textTypesOnly() {
        assertTrue(SafFiles.isTextName("notas.md"))
        assertTrue(SafFiles.isTextName("dados.json"))
        assertTrue(SafFiles.isTextName("sem-extensao", "text/plain"))
        assertFalse(SafFiles.isTextName("foto.jpg", "image/jpeg"))
        assertFalse(SafFiles.isTextName("app.apk", "application/vnd.android.package-archive"))
        assertEquals("text/markdown", SafFiles.mimeFor("a.md"))
        assertEquals("text/plain", SafFiles.mimeFor("a.txt"))
    }

    @Test fun moveIntoSelfDetected() {
        assertTrue(SafFiles.moveIntoSelf("pasta", "pasta"))
        assertTrue(SafFiles.moveIntoSelf("pasta", "pasta/sub"))
        assertFalse(SafFiles.moveIntoSelf("pasta", "outra"))
        assertFalse(SafFiles.moveIntoSelf("pasta/sub", "pasta"))
        assertTrue(SafFiles.moveIntoSelf("../fora", "pasta"))
    }

    @Test fun pendingDescribesAction() {
        assertTrue(SafFiles.Pending("1", "delete", "a.txt").describe().contains("Excluir"))
        assertTrue(SafFiles.Pending("2", "edit", "a.txt").describe().contains("sobrescrever"))
        assertTrue(SafFiles.Pending("3", "move", "a.txt", "b/a.txt").describe().contains("b/a.txt"))
    }
}
