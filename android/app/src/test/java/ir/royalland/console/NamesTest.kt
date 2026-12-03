package ir.royalland.console

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

class NamesTest {
    @Test
    fun safeName_stripsTraversalAndSeparators() {
        assertEquals("x", Names.safeName("../../x"))
        assertEquals("b", Names.safeName("a/b"))
        assertEquals("b", Names.safeName("a\\b"))
        assertEquals("file", Names.safeName(".."))
        assertEquals("file", Names.safeName(""))
        assertEquals("file", Names.safeName(null))
        assertEquals("a_b_c", Names.safeName("a b\tc"))
    }

    @Test
    fun safeName_limitsLengthAndKeepsExtension() {
        val long = "a".repeat(200) + ".txt"
        val out = Names.safeName(long)
        assertEquals(80, out.length)
        assertTrue(out.endsWith(".txt"))
    }

    @Test
    fun safeName_unicodeIsReplacedNotDropped() {
        assertEquals("_", Names.safeName("é"))
        assertEquals("id_ed25519", Names.safeName("id_ed25519"))
    }

    @Test
    fun confinedFile_rejectsEscape() {
        val dir = File(System.getProperty("java.io.tmpdir"), "rc-test-dir").apply { mkdirs() }
        assertEquals(File(dir.canonicalFile, "ok.txt").canonicalPath,
            Names.confinedFile(dir, "ok.txt").canonicalPath)
        try {
            Names.confinedFile(dir, "../outside.txt")
            fail("expected IllegalArgumentException")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("escapes"))
        }
        dir.delete()
    }

    @Test
    fun externalUrl_allowList() {
        assertTrue(Names.isAllowedExternalUrl("https://example.com"))
        assertTrue(Names.isAllowedExternalUrl("http://example.com"))
        assertTrue(Names.isAllowedExternalUrl("mailto:a@b.c"))
        assertFalse(Names.isAllowedExternalUrl("intent://x"))
        assertFalse(Names.isAllowedExternalUrl("file:///etc/passwd"))
        assertFalse(Names.isAllowedExternalUrl("javascript:alert(1)"))
        assertFalse(Names.isAllowedExternalUrl("market://x"))
        assertFalse(Names.isAllowedExternalUrl("example.com"))
    }
}
