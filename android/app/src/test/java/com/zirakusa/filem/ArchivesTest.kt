package com.zirakusa.filem

import com.zirakusa.filem.data.Archives
import com.zirakusa.filem.data.FileFailure
import com.zirakusa.filem.data.FileStore
import com.zirakusa.filem.data.Progress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Real ZIPs in a temporary «storage»: compress, look inside, extract, and every unsafe ZIP refused without leftovers. */
@RunWith(RobolectricTestRunner::class)
class ArchivesTest {
    @get:Rule val tmp = TemporaryFolder()
    private val root by lazy { tmp.newFolder("storage") }
    private val store by lazy { FileStore(root) }
    private val zips by lazy { Archives(store) }

    private fun file(path: String, text: String = "x") = File(root, path).apply { parentFile!!.mkdirs(); writeText(text) }
    private fun zip(path: String, vararg entries: Pair<String, ByteArray>) = File(root, path).also { f ->
        f.parentFile!!.mkdirs()
        ZipOutputStream(FileOutputStream(f)).use { z -> entries.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } }
    }
    private fun code(block: () -> Unit) = assertThrows(FileFailure::class.java) { block() }.code
    /** Everything under the storage except Filem's folder: proves nothing was left behind or written outside. */
    private fun all() = root.walkTopDown().filter { it.isFile }.map { it.relativeTo(root).path }.toSet()

    @Test fun compressListAndExtractNeverOverwrite() {
        file("Viaje/a.txt", "hola"); file("Viaje/fotos/b.jpg", "foto"); file("Otra/a.txt", "otra")
        val made = zips.compress(listOf("Viaje"))
        assertEquals("Viaje.zip", made.name)
        assertEquals("Viaje (1).zip", zips.compress(listOf("Viaje")).name)
        assertEquals(setOf("Viaje/", "Viaje/a.txt", "Viaje/fotos/", "Viaje/fotos/b.jpg"), zips.list("Viaje.zip").map { it.name }.toSet())
        val two = zips.compress(listOf("Viaje/a.txt", "Otra/a.txt"), name = "dos", to = "")
        assertEquals("dos.zip", two.name)
        assertEquals(setOf("a.txt", "a (1).txt"), zips.list("dos.zip").map { it.name }.toSet())
        val out = zips.extract("Viaje.zip")
        assertEquals("Viaje (1)", out.name) // «Viaje» exists: a new folder, nothing touched
        assertEquals("hola", File(root, "Viaje (1)/Viaje/a.txt").readText())
        assertEquals("hola", File(root, "Viaje/a.txt").readText())
        assertEquals("Viaje (2)", zips.extract("Viaje.zip").name)
    }

    @Test fun repeatedEntriesInsideAreNumbered() {
        zip("d.zip", "a.txt" to "1".toByteArray(), "./a.txt" to "2".toByteArray(), ".//a.txt" to "3".toByteArray())
        zips.extract("d.zip")
        assertEquals(setOf("a.txt", "a (1).txt", "a (2).txt"), File(root, "d").list()!!.toSet())
        assertEquals("1", File(root, "d/a.txt").readText())
    }

    @Test fun zipSlipIsRefusedAndLeavesNothing() {
        listOf("../evil.txt", "/abs.txt", "ok/../../evil.txt", "..\\evil.txt").forEachIndexed { i, bad ->
            zip("bad$i.zip", "fine.txt" to "ok".toByteArray(), bad to "evil".toByteArray())
            val before = all()
            assertEquals(bad, "UNSAFE_ENTRY", code { zips.extract("bad$i.zip") })
            assertEquals(bad, before, all())
            assertFalse(File(root, "bad$i").exists())
            assertFalse(File(tmp.root, "evil.txt").exists())
            assertFalse(zips.list("bad$i.zip").last().safe)
        }
    }

    @Test fun bombsAndLimits() {
        zip("bomb.zip", "zeros.bin" to ByteArray(30 * 1024 * 1024))
        assertEquals("ZIP_BOMB", code { zips.extract("bomb.zip") })
        assertFalse(File(root, "bomb").exists())
        zip("many.zip", *(0..10_000).map { "f$it.txt" to ByteArray(0) }.toTypedArray())
        assertEquals("TOO_MANY_ENTRIES", code { zips.extract("many.zip") })
        assertEquals("TOO_MANY_ENTRIES", code { zips.list("many.zip") })
        file("nota.zip", "not a zip")
        assertEquals("NOT_A_ZIP", code { zips.list("nota.zip") })
        file("a.rar", "rar")
        assertEquals("NOT_A_ZIP", code { zips.extract("a.rar") })
        assertEquals("NOT_FOUND", code { zips.extract("nada.zip") })
        assertEquals("BAD_PATH", code { zips.extract("../x.zip") })
    }

    @Test fun cancelKeepsNothingHalfMade() {
        file("Big/a.bin", "a".repeat(200_000))
        val p = Progress().apply { cancelled = true }
        assertEquals("CANCELLED", code { zips.compress(listOf("Big"), progress = p) })
        assertFalse(File(root, "Big.zip").exists())
        zips.compress(listOf("Big"))
        assertEquals("CANCELLED", code { zips.extract("Big.zip", progress = Progress().apply { cancelled = true }) })
        assertFalse(File(root, "Big (1)").exists()); assertTrue(File(root, "Big/a.bin").exists())
    }
}
