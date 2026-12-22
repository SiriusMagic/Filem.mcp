package com.zirakusa.filem

import com.zirakusa.filem.data.ArchiveEntry
import com.zirakusa.filem.data.ZipRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pure ZIP rules: which entry names are safe, the bomb guard, proposed names and the levels of «Ver contenido». */
class ZipRulesTest {
    @Test fun entriesThatWouldLeaveTheFolderAreRefused() {
        listOf("../evil.txt", "a/../../evil.txt", "/etc/passwd", "\\windows\\x.dll", "C:\\x.txt", "c:/x.txt", "..",
            "a/..", "a\\..\\..\\b", "", "/", "./.", "a\u0000b").forEach { assertNull(it, ZipRules.safeEntry(it)) }
    }

    @Test fun safeEntriesAreCleaned() {
        assertEquals("a/b/c.txt", ZipRules.safeEntry("a//b/./c.txt"))
        assertEquals("fotos/viaje.jpg", ZipRules.safeEntry("fotos\\viaje.jpg"))
        assertEquals("x_b_c_.txt", ZipRules.safeEntry("x?b*c|.txt"))
        assertEquals("notas_ a.txt", ZipRules.safeEntry("notas: a.txt"))
        assertEquals("carpeta", ZipRules.safeEntry("carpeta/"))
        assertEquals("..a/b..", ZipRules.safeEntry("..a/b.."))
    }

    @Test fun bombsAreSpotted() {
        assertFalse(ZipRules.tooInflated(500_000, 10))                  // small entries may compress a lot
        assertFalse(ZipRules.tooInflated(10_000_000, 1_000_000))       // 10×: normal
        assertTrue(ZipRules.tooInflated(300_000_000, 1_000_000))       // 300×: a bomb
        assertTrue(ZipRules.tooInflated(2_000_000, -1))                // unknown compressed size past 1 MiB
    }

    @Test fun proposedNames() {
        assertEquals("Fotos.zip", ZipRules.proposedName(listOf("Fotos")))
        assertEquals("informe.zip", ZipRules.proposedName(listOf("informe.pdf")))
        assertEquals(".config.zip", ZipRules.proposedName(listOf(".config")))
        assertEquals("Archivos.zip", ZipRules.proposedName(listOf("a.txt", "b.txt"), "Archivos"))
        assertEquals("viaje", ZipRules.folderFor("viaje.zip"))
        assertTrue(ZipRules.isZip("A.ZIP")); assertFalse(ZipRules.isZip("a.rar"))
    }

    @Test fun levelsOfAnArchive() {
        fun e(name: String, dir: Boolean = false, size: Long = 1) = ArchiveEntry(name, dir, size, size, 0, true)
        val entries = listOf(e("b.txt", size = 5), e("Fotos/", true), e("Fotos/1.jpg"), e("Fotos/2/x.jpg"), e("Docs/a.pdf"), e("a10.txt"), e("a2.txt"))
        assertEquals(listOf("Docs", "Fotos", "a2.txt", "a10.txt", "b.txt"), ZipRules.level(entries, "").map { it.name })
        assertEquals(5L, ZipRules.level(entries, "").last().size)
        assertEquals(listOf("2", "1.jpg"), ZipRules.level(entries, "Fotos").map { it.name })
        assertEquals("Fotos/2", ZipRules.level(entries, "Fotos").first().path)
        assertTrue(ZipRules.level(entries, "Nada").isEmpty())
    }
}
