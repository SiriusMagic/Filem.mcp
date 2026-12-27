package com.zirakusa.filem

import com.zirakusa.filem.data.ArchiveEntry
import com.zirakusa.filem.data.ZipRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pure ZIP rules: which entry names are safe, proposed names and the levels of «Ver contenido». */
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

    @Test fun proposedNames() {
        assertEquals("Fotos.zip", ZipRules.proposedName(listOf("Fotos")))
        assertEquals("informe.zip", ZipRules.proposedName(listOf("informe.pdf")))
        assertEquals(".config.zip", ZipRules.proposedName(listOf(".config")))
        assertEquals("Archivos.zip", ZipRules.proposedName(listOf("a.txt", "b.txt"), "Archivos"))
        assertEquals("viaje", ZipRules.folderFor("viaje.zip"))
        assertEquals("viaje", ZipRules.folderFor("viaje.tar.gz")); assertEquals("mis.fotos", ZipRules.folderFor("mis.fotos.7Z")); assertEquals("notas.txt", ZipRules.folderFor("notas.txt.gz"))
        assertTrue(ZipRules.isZip("A.ZIP")); assertFalse(ZipRules.isZip("a.rar"))
        listOf("a.zip", "A.7Z", "a.tar", "a.tar.gz", "a.tgz", "a.tar.zst", "a.txt.xz", "a.bz2").forEach { assertTrue(it, ZipRules.opens(it)) }
        listOf("a.rar", "zip", "a.zip.txt", "a", "a.apk").forEach { assertFalse(it, ZipRules.opens(it)) }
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
