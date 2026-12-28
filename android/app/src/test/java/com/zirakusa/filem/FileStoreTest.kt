package com.zirakusa.filem

import com.zirakusa.filem.data.Category
import com.zirakusa.filem.data.FileFailure
import com.zirakusa.filem.data.FileStore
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

/** Real files in a temporary «storage»: list, create, rename, copy, move, trash and restore, and nothing escapes. */
@RunWith(RobolectricTestRunner::class)
class FileStoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private val root by lazy { tmp.newFolder("storage") }
    private var clock = 1_000_000L
    private val store by lazy { FileStore(root) { clock } }

    private fun file(path: String, text: String = "x") = File(root, path).apply { parentFile!!.mkdirs(); writeText(text) }

    @Test fun listsFoldersFirstAndHidesTheAppFolderAndDotFiles() {
        file("Download/b.pdf"); file("a.txt"); file(".nomedia"); File(root, ".filem").mkdirs()
        assertEquals(listOf("Download", "a.txt"), store.list("").map { it.name })
        assertEquals(1, store.list("").first().children)
        store.showHidden = true
        assertEquals(listOf("Download", ".nomedia", "a.txt"), store.list("").map { it.name })
    }

    @Test fun createRenameCopyMove() {
        file("Docs/nota.txt", "hola")
        assertEquals("Docs/Fotos", store.createFolder("Docs", "Fotos").path)
        assertEquals("ALREADY_EXISTS", assertThrows(FileFailure::class.java) { store.createFolder("Docs", "Fotos") }.code)
        assertEquals("BAD_NAME", assertThrows(FileFailure::class.java) { store.createFolder("Docs", "a/b") }.code)
        assertEquals("Docs/apunte.txt", store.rename("Docs/nota.txt", "apunte.txt").path)
        store.transfer(listOf("Docs/apunte.txt"), "Docs/Fotos", move = false)
        store.transfer(listOf("Docs/apunte.txt"), "Docs/Fotos", move = false)
        assertEquals(listOf("apunte (1).txt", "apunte.txt"), store.list("Docs/Fotos").map { it.name })
        store.transfer(listOf("Docs/Fotos"), "", move = true)
        assertTrue(File(root, "Fotos/apunte.txt").exists()); assertFalse(File(root, "Docs/Fotos").exists())
        assertEquals("INTO_ITSELF", assertThrows(FileFailure::class.java) { store.transfer(listOf("Docs"), "Docs", move = true) }.code)
    }

    @Test fun trashRestoresAndExpires() {
        file("Music/song.mp3", "abc")
        val entry = store.trash("Music/song.mp3")
        assertFalse(File(root, "Music/song.mp3").exists())
        assertEquals(listOf("song.mp3"), store.trashed().map { it.name })
        assertEquals("Music/song.mp3", store.restore(entry.id).path)
        store.trash("Music/song.mp3")
        clock += 31 * 86_400_000L
        assertEquals(1, store.emptyTrash(olderThanDays = 30))
        assertTrue(store.trashed().isEmpty())
    }

    @Test fun nothingOutsideTheStorage() {
        tmp.newFile("secret.txt")
        listOf("../secret.txt", ".filem/trash.json", "a/../../secret.txt").forEach {
            assertEquals("BAD_PATH", assertThrows(FileFailure::class.java) { store.info(it) }.code)
        }
        assertEquals("NOT_FOUND", assertThrows(FileFailure::class.java) { store.info("nada.txt") }.code)
    }

    @Test fun searchAndCategories() {
        file("DCIM/Cancion final.jpg"); file("Download/informe final.pdf", "12345"); file("Android/data/x.jpg")
        assertEquals(listOf("DCIM/Cancion final.jpg"), store.search("FINAL cancion").map { it.path })
        assertEquals(listOf("Download/informe final.pdf"), store.search("", Category.DOCUMENTS).map { it.path })
        // As typed first; only when there is nothing, what is one mistake away.
        assertEquals(listOf("Download/informe final.pdf") to false, store.find("informe").let { (f, near) -> f.map { it.path } to near })
        assertEquals(listOf("Download/informe final.pdf") to true, store.find("infrome").let { (f, near) -> f.map { it.path } to near })
        assertEquals(emptyList<com.zirakusa.filem.data.FileItem>() to false, store.find("contrato")); assertEquals(emptyList<com.zirakusa.filem.data.FileItem>() to false, store.find("infrome", Category.IMAGES))
        assertEquals(emptyList<com.zirakusa.filem.data.FileItem>() to false, store.find("infrome", under = "DCIM")); assertTrue(store.search("infrome").isEmpty())
        val cats = store.categories()
        assertEquals(1, cats.getValue(Category.IMAGES).second) // Android/ is skipped
        assertEquals(5L to 1, cats.getValue(Category.DOWNLOADS))
    }

    @Test fun zipsReceivedAndSince() {
        file("Download/fotos.zip", "zz"); file("Bluetooth/foto.jpg", "123"); file("Download/Telegram/doc.pdf", "4")
        file("Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/IMG-1.jpg", "56"); file("DCIM/otra.jpg")
        assertEquals(listOf("Download", "Android/media/com.whatsapp/WhatsApp/Media", "Bluetooth"), store.placeFolders(Category.RECEIVED))
        assertEquals(listOf("Download/fotos.zip"), store.search("", Category.ZIPS).map { it.path })
        val received = store.search("", Category.RECEIVED).map { it.path }.toSet()
        assertEquals(setOf("Download/fotos.zip", "Bluetooth/foto.jpg", "Download/Telegram/doc.pdf",
            "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/IMG-1.jpg"), received)
        assertEquals(listOf("Bluetooth/foto.jpg"), store.search("foto", Category.RECEIVED, under = "Bluetooth").map { it.path })
        assertEquals(listOf("Download/Telegram/doc.pdf"), store.search("", Category.DOWNLOADS, under = "Download/Telegram").map { it.path })
        val cats = store.categories()
        assertEquals(2L to 1, cats.getValue(Category.ZIPS))
        assertEquals(8L to 4, cats.getValue(Category.RECEIVED))
        assertEquals(3L to 2, cats.getValue(Category.DOWNLOADS))
        File(root, "DCIM/otra.jpg").setLastModified(1_000)
        assertEquals(listOf("DCIM/otra.jpg"), store.recent(10).map { it.path }.filter { it.startsWith("DCIM") })
        assertTrue(store.recent(10, sinceMs = 10_000).none { it.path == "DCIM/otra.jpg" })
    }

    @Test fun transferCountsKeepsDatesAndNeverOverwrites() {
        file("A/uno.txt", "12345").setLastModified(86_400_000L * 100)
        file("B/uno.txt", "otro")
        val p = com.zirakusa.filem.data.Progress()
        store.transfer(listOf("A/uno.txt"), "B", move = false, progress = p)
        assertEquals(5L, p.bytes); assertEquals(1, p.items)
        assertEquals("otro", File(root, "B/uno.txt").readText())
        assertEquals("12345", File(root, "B/uno (1).txt").readText())
        assertEquals(86_400_000L * 100, File(root, "B/uno (1).txt").lastModified())
        val cancelled = com.zirakusa.filem.data.Progress().apply { cancelled = true }
        assertEquals("CANCELLED", assertThrows(FileFailure::class.java) { store.transfer(listOf("A/uno.txt"), "B", move = false, progress = cancelled) }.code)
        assertTrue(File(root, "A/uno.txt").exists())
    }

    @Test fun restoreNeverReplacesAndCountsDays() {
        file("Docs/a.txt", "viejo")
        val entry = store.trash("Docs/a.txt")
        file("Docs/a.txt", "nuevo")
        assertEquals(30, store.daysLeft(entry))
        clock += 10 * 86_400_000L
        assertEquals(20, store.daysLeft(entry))
        assertEquals("a (1).txt", store.restore(entry.id).name)
        assertEquals("nuevo", File(root, "Docs/a.txt").readText())
        assertEquals("viejo", File(root, "Docs/a (1).txt").readText())
        file("x/1.txt"); file("x/2.txt")
        assertEquals(2, store.trashAll(listOf("x/1.txt", "x/2.txt")).map { it.id }.toSet().size)
    }
}
