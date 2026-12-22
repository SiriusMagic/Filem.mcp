package com.zirakusa.filem

import com.zirakusa.filem.data.Cleanup
import com.zirakusa.filem.data.CleanupRules
import com.zirakusa.filem.data.DuplicateGroup
import com.zirakusa.filem.data.FileItem
import com.zirakusa.filem.data.FileStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** «Liberar espacio»: large and old files, duplicates by content (never by name), and one copy always kept. */
@RunWith(RobolectricTestRunner::class)
class CleanupTest {
    @get:Rule val tmp = TemporaryFolder()
    private val root by lazy { tmp.newFolder("storage") }
    private val day = 86_400_000L
    private val now = 1_000 * day
    private val store by lazy { FileStore(root) { now } }
    private val cleanup by lazy { Cleanup(store) { now } }

    private fun file(path: String, text: String = "x", age: Long = 0) = File(root, path).apply {
        parentFile!!.mkdirs(); writeText(text); setLastModified(now - age)
    }

    @Test fun largeAndOld() {
        file("Movies/big.mp4", "b".repeat(3000)); file("Movies/mid.mp4", "m".repeat(2000)); file("small.txt", "s")
        assertEquals(listOf("Movies/big.mp4", "Movies/mid.mp4"), cleanup.large(2000).map { it.path })
        file("DCIM/old.jpg", age = 50 * day); file("DCIM/new.jpg", age = 2 * day); file("Download/old.zip", age = 400 * day)
        file("Download/older.pdf", age = 300 * day); file("Android/data/x.jpg", age = 900 * day)
        assertEquals(listOf("Download/older.pdf", "DCIM/old.jpg"), cleanup.old(45).map { it.path }) // no ZIPs, no Android/
        assertEquals(listOf("Download/older.pdf"), cleanup.old(200).map { it.path })
        assertTrue(store.trashed().isEmpty()) // the lists never delete
    }

    @Test fun duplicatesCompareTheContent() {
        file("a/foto.jpg", "same content", age = 3 * day); file("b/foto (1).jpg", "same content", age = 1 * day)
        file("c/otra.jpg", "same content", age = 2 * day)
        file("d/foto.jpg", "diff content")          // same name and size, other content: not a copy
        file("e/vacio.txt", ""); file("f/vacio.txt", "") // empty files are never called copies
        val groups = cleanup.duplicates()
        assertEquals(1, groups.size)
        assertEquals(listOf("b/foto (1).jpg", "c/otra.jpg", "a/foto.jpg"), groups[0].files.map { it.path }) // newest first
        assertEquals(24L, groups[0].wasted)
        assertEquals(setOf("c/otra.jpg", "a/foto.jpg"), CleanupRules.extras(groups[0]))
    }

    @Test fun oneCopyAlwaysStays() {
        fun item(p: String) = FileItem(p, p, false, 5, 0)
        val g1 = DuplicateGroup("h1", 5, listOf(item("a"), item("b"), item("c")))
        val g2 = DuplicateGroup("h2", 5, listOf(item("x"), item("y")))
        assertEquals(setOf("b", "c", "y"), CleanupRules.keepOne(listOf(g1, g2), setOf("a", "b", "c", "x", "y")) - setOf("x"))
        assertEquals(setOf("b", "c"), CleanupRules.keepOne(listOf(g1, g2), setOf("a", "b", "c")))
        assertEquals(setOf("b"), CleanupRules.keepOne(listOf(g1, g2), setOf("b")))
        assertEquals(50_000_000L, CleanupRules.mb(50))
    }
}
