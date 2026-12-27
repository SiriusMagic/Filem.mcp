package com.zirakusa.filem

import com.zirakusa.filem.data.Archives
import com.zirakusa.filem.data.FileFailure
import com.zirakusa.filem.data.FileStore
import com.zirakusa.filem.data.Motor
import com.zirakusa.filem.data.Progress
import com.zirakusa.filem.data.ZipRules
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
import java.util.Base64
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Real archives in a temporary «storage»: compress, look inside, extract, and every unsafe one refused without leftovers. */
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

    @Test fun cancelHalfWay() {
        java.io.RandomAccessFile(File(root, "enorme.bin"), "rw").use { it.setLength(3_000_000_000) }
        val p = Progress(); var seen = 0L
        val t = Thread { while (p.bytes == 0L) Thread.sleep(5); seen = p.bytes; p.cancelled = true }.apply { isDaemon = true; start() }
        assertEquals("CANCELLED", code { zips.compress(listOf("enorme.bin"), progress = p) })
        t.join(5_000)
        assertTrue(seen in 1 until 3_000_000_000); assertEquals(3_000_000_000, p.totalBytes); assertEquals(1, p.totalItems)
        assertEquals(setOf("enorme.bin"), all())
    }

    /** A TAR by hand: name, kind ('0' file, '2' link, '5' folder) and what it holds. */
    private fun tar(vararg entries: Triple<String, Char, String>) = entries.fold(ByteArray(0)) { all, (name, kind, text) ->
        val h = ByteArray(512); fun put(at: Int, s: String) = s.toByteArray().copyInto(h, at)
        put(0, name); put(100, "0000644"); put(124, "%011o".format(text.length)); put(136, "%011o".format(1_700_000_000)); put(156, "$kind"); put(157, "/etc"); put(257, "ustar"); put(263, "00"); put(148, "        ")
        put(148, "%06o".format(h.sumOf { it.toInt() and 255 })); h[154] = 0
        all + h + text.toByteArray().copyOf((text.length + 511) / 512 * 512)
    } + ByteArray(1024)
    private fun raw(path: String, b: ByteArray) = File(root, path).writeBytes(b)
    private fun gz(b: ByteArray) = java.io.ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()

    @Test fun sevenZipTarAndSingleFiles() {
        raw("v.7z", Base64.getDecoder().decode(SEVEN)); raw("v.tar.gz", gz(tar(Triple("V/", '5', ""), Triple("V/a.txt", '0', "hola"), Triple("V/b.jpg", '0', "foto"))))
        for ((name, made) in listOf("v.7z" to "v", "v.tar.gz" to "v (1)")) {
            assertEquals(name, setOf("a.txt" to 4L, "b.jpg" to 4L), zips.list(name).filter { !it.isDir }.map { it.name.substringAfter('/') to it.size }.toSet())
            assertEquals(made, zips.extract(name).name)
            assertEquals("hola", File(root, "$made/V/a.txt").readText())
        }
        assertEquals(1_700_000_000_000, File(root, "v (1)/V/a.txt").lastModified())
        raw("nota.txt.gz", gz("solo".toByteArray()))
        assertEquals(-1L, zips.list("nota.txt.gz").single().size)
        assertEquals("solo", File(root, zips.extract("nota.txt.gz").path + "/nota.txt").readText())
        raw("clave.7z", Base64.getDecoder().decode(LOCKED))
        assertEquals("ENCRYPTED", code { zips.extract("clave.7z") }); assertFalse(File(root, "clave").exists())
    }

    @Test fun aTarCannotLeaveEither() {
        listOf("../evil.txt", "/abs.txt", "ok/../../evil.txt").forEachIndexed { i, bad ->
            raw("bad$i.tar", tar(Triple("fine.txt", '0', "ok"), Triple(bad, '0', "evil"))); val before = all()
            assertEquals(bad, "UNSAFE_ENTRY", code { zips.extract("bad$i.tar") }); assertEquals(before, all()); assertFalse(File(root, "bad$i").exists())
            assertFalse(zips.list("bad$i.tar").last().safe)
        }
        raw("link.tar", tar(Triple("out", '2', ""), Triple("out/x.txt", '0', "inside")))
        zips.extract("link.tar")
        assertEquals("inside", File(root, "link/out/x.txt").readText()); assertFalse(File("/etc/x.txt").exists())
        listOf("7z", "tar", "tar.gz", "tar.xz", "tar.bz2", "tar.zst", "gz").forEach { file("roto.$it", "no es nada"); assertEquals(it, "NOT_A_ZIP", code { zips.list("roto.$it") }) }
    }

    @Test fun theEngineCleansNamesLikeKotlin() {
        val bits = listOf("..", ".", "/", "\\", "a", "C:", ":", "*", " ", "\t", "\u0000", "\u00A0", "\u0085", "\u001C", "\u2003", "ñ", "日", "😀", "x".repeat(200), "é".repeat(130), "|")
        val r = java.util.Random(7)
        repeat(20_000) { val n = (0..r.nextInt(6)).joinToString("") { bits[r.nextInt(bits.size)] }; assertEquals(n, ZipRules.safeEntry(n), Motor.safeEntry(n)) }
    }

    private companion object {
        /** `7z a v.7z V`: V/a.txt «hola» and V/b.jpg «foto»; and the same with a password. */
        const val SEVEN = "N3q8ryccAASSuum1cQAAAAAAAAAhAAAAAAAAADzUtPcBAAdob2xhZm90bwAAAIEzB64PzpwGxQkqrtOqhSYoExi7AyVnHGkwVL0YUIumPARlwHgM+qassBNP1dh3bR723oHkzli+qA5L98abbGIB/Ecy6ad1+vyYZLXR4kd9g+EpXjKn1VBPRy9Jl8yGTJ4AABcGDAEJZQAHCwEAASMDAQEFXQAQAAAMgIIKARnp0PMAAA=="
        const val LOCKED = "N3q8ryccAAQZkOOHkwAAAAAAAAAiAAAAAAAAAMmG4/3uffpGQC8uwiQVeozs9T2eAACBMweuD87ysgwHsMPa919FiphISvmoxz9S1Lkj7zVujWhPcop8HG2LSJ2QmOhmkYZ6JYXb7R3EVjaGKDrL180ZfGhEOHSBnCMojV6yRO77XNJJeKTnQM5i+bGJrYjWFvbJoW3GXq/p9F35f77scBfUtrI7ZO4x9BepdpTiqyzAAAAXBhABCYCDAAcLAQABIwMBAQVdABAAAAyAogoBaGaLcAAA"
    }
}
