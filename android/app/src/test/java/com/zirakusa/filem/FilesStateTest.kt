package com.zirakusa.filem

import com.zirakusa.filem.data.Category
import com.zirakusa.filem.data.FileStore
import com.zirakusa.filem.data.RecentGroup
import com.zirakusa.filem.ui.FilesState
import com.zirakusa.filem.ui.Screen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** The screen state: navigation and back, new folder, selection, copy/move with «Pegar aquí», trash and errors. */
@RunWith(RobolectricTestRunner::class)
class FilesStateTest {
    @get:Rule val tmp = TemporaryFolder()
    private val root by lazy { tmp.newFolder("storage").also { File(it, "Download").mkdirs(); File(it, "Download/a.pdf").writeText("pdf") } }
    private val state by lazy { FilesState(FileStore(root), null, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined) }

    @Test fun browseCreateAndGoBack() {
        state.go(Screen.Browse(""))
        assertEquals(listOf("Download"), state.items.map { it.name })
        state.open(state.items.first())
        assertEquals(listOf("a.pdf"), state.items.map { it.name })
        state.createFolder("Facturas")
        assertEquals(listOf("Facturas", "a.pdf"), state.items.map { it.name })
        state.createFolder("Facturas")
        assertTrue(state.message!!.contains("already exists"))
        assertTrue(state.back()); assertEquals(Screen.Browse(""), state.screen)
        assertTrue(state.back()); assertEquals(Screen.Navigator, state.screen)
        assertFalse(state.back())
    }

    @Test fun selectMoveAndTrash() {
        state.go(Screen.Browse("Download"))
        state.createFolder("Docs")
        state.toggle(state.items.first { it.name == "a.pdf" })
        state.copy(move = true)
        assertTrue(state.selection.isEmpty())
        state.go(Screen.Browse("Download/Docs"))
        state.paste()
        assertNull(state.clip)
        assertEquals(listOf("a.pdf"), state.items.map { it.name })
        state.selectAll(); state.trashSelected()
        assertTrue(state.items.isEmpty())
        state.go(Screen.Trash)
        assertEquals(listOf("a.pdf"), state.trash.map { it.name })
        state.restore(state.trash.first())
        assertTrue(File(root, "Download/Docs/a.pdf").exists())
    }

    @Test fun favoritesAndCategories() {
        File(root, "Download/fotos.zip").writeText("zip")
        state.go(Screen.Browse("Download"))
        state.star(state.items.first { it.name == "a.pdf" })
        state.go(Screen.Starred)
        assertEquals(listOf("a.pdf"), state.items.map { it.name })
        state.go(Screen.CategoryList(Category.ZIPS))
        assertEquals(listOf("fotos.zip"), state.items.map { it.name })
        state.go(Screen.CategoryList(Category.RECEIVED))
        assertEquals(setOf("a.pdf", "fotos.zip"), state.items.map { it.name }.toSet())
    }

    @Test fun opensOnNavigatorAndTabsKeepNoHistory() {
        assertEquals(Screen.Navigator, state.screen)
        state.refresh()
        assertTrue(state.space.second > 0)
        state.tab(Screen.Recent)
        state.go(Screen.Search())
        assertTrue(state.back()); assertEquals(Screen.Recent, state.screen)
        assertTrue(state.back()); assertEquals(Screen.Navigator, state.screen) // back from «Reciente» goes to «Navegador»
        assertFalse(state.back())
        state.go(Screen.Browse("")); state.tab(Screen.Recent); state.tab(Screen.Navigator)
        assertFalse(state.back())
    }

    @Test fun searchFromAFolderStaysInsideIt() {
        File(root, "Download/Fotos/Viaje").mkdirs(); File(root, "Documents").mkdirs()
        File(root, "Download/Fotos/factura.jpg").writeText("1"); File(root, "Download/Fotos/Viaje/factura-hotel.pdf").writeText("2")
        File(root, "Download/factura.pdf").writeText("3"); File(root, "Documents/factura.txt").writeText("4")
        state.go(Screen.Browse("Download/Fotos")); state.go(Screen.Search("Download/Fotos"))
        state.search("factura", null, 0, true, "Download/Fotos")
        assertEquals(setOf("Download/Fotos/factura.jpg", "Download/Fotos/Viaje/factura-hotel.pdf"), state.items.map { it.path }.toSet())
        state.search("factura", null, 0, true)
        assertEquals(4, state.items.size)
        assertTrue(state.back()); assertEquals("vuelve a la carpeta", Screen.Browse("Download/Fotos"), state.screen)
    }

    @Test fun recentGroupsFilterAndFold() {
        val now = System.currentTimeMillis()
        File(root, "Download/a.pdf").setLastModified(now)
        File(root, "Download/foto.jpg").apply { writeText("j") }.setLastModified(now - 3 * 86_400_000L)
        File(root, "Download/viejo.txt").apply { writeText("v") }.setLastModified(now - 60 * 86_400_000L)
        state.tab(Screen.Recent)
        assertEquals(listOf("a.pdf", "foto.jpg"), state.recents.map { it.name })
        assertEquals(listOf(RecentGroup.TODAY, RecentGroup.LAST_7_DAYS), state.recentGroups.keys.toList())
        assertEquals(setOf(RecentGroup.TODAY), state.expanded)
        state.toggleGroup(RecentGroup.LAST_7_DAYS); state.toggleGroup(RecentGroup.TODAY)
        assertEquals(setOf(RecentGroup.LAST_7_DAYS), state.expanded)
        state.filterRecent(Category.IMAGES)
        assertEquals(mapOf(RecentGroup.LAST_7_DAYS to listOf("foto.jpg")), state.recentGroups.mapValues { g -> g.value.map { it.name } })
        state.filterRecent(null)
        assertEquals(2, state.recentGroups.values.sumOf { it.size })
    }

    @Test fun searchHistory() {
        state.rememberSearch("informe"); state.rememberSearch("  "); state.rememberSearch("fotos"); state.rememberSearch("Informe")
        assertEquals(listOf("Informe", "fotos"), state.history)
        state.clearHistory()
        assertTrue(state.history.isEmpty())
    }

    @Test fun newDownloadsShowUpWithoutReopening() {
        state.tab(Screen.Recent)
        assertEquals(listOf("a.pdf"), state.recents.map { it.name })
        state.toggle(state.recents.first())
        File(root, "Download/nuevo.pdf").writeText("descargado ahora")           // a browser finished a download
        state.refreshQuietly()
        assertEquals(listOf("a.pdf", "nuevo.pdf"), state.recents.map { it.name }.sorted())
        assertFalse(state.loading); assertEquals(1, state.selection.size)       // no loading bar, the selection stays
    }

    @Test fun freshnessReadsOnlyWhenVisibleAndNotTooOften() {
        val f = com.zirakusa.filem.data.Freshness(gap = 2_000)
        assertNull(f.next(visible = true, now = 0))                              // nothing changed: nothing to do
        f.changed()
        assertNull(f.next(visible = false, now = 10))                            // in the background: only remembered
        assertEquals(0L, f.next(visible = true, now = 10))                       // back on screen: read at once
        f.refreshed(10)
        assertNull(f.next(visible = true, now = 500))
        f.changed(); f.changed(); f.changed()                                    // a download writes many times
        assertEquals(1_510L, f.next(visible = true, now = 500))                  // one read, 2 s after the last
        assertTrue(f.dirty); f.refreshed(2_010); assertFalse(f.dirty)
    }

    /** A folder that can't be read is a failed screen (Volver, Reintentar), not an empty one nor a passing message. */
    @Test fun aFolderThatIsGoneFails() {
        state.go(Screen.Browse("Download/no-existe"))
        assertTrue(state.loadFailed); assertNull(state.message); assertTrue(state.items.isEmpty())
        File(root, "Download/no-existe").mkdirs()
        state.refresh(); assertFalse(state.loadFailed)                                          // «Reintentar» once it is back
        assertTrue(state.back()); state.go(Screen.Browse("Download"))
        assertFalse(state.loadFailed); assertEquals(listOf("a.pdf", "no-existe"), state.items.map { it.name }.sorted())
        assertEquals(listOf("a.pdf", "no-existe"), state.names.sorted())                       // for «ya existe» under the field
    }

    /** «Duplicados»: «Marcar copias extra» marks all but one, and the last copy of a group can never be marked. */
    @Test fun duplicatesKeepOneAndGoToTheTrash() {
        File(root, "DCIM").mkdirs(); File(root, "DCIM/a.pdf").writeText("pdf"); File(root, "DCIM/b.pdf").writeText("pdf")
        state.go(Screen.Clean(com.zirakusa.filem.data.CleanKind.DUPLICATES))
        assertEquals(1, state.dupes.size); assertEquals(3, state.items.size)
        state.selectAll()
        assertEquals(2, state.selection.size)
        val kept = state.items.first { it.path !in state.selection }
        state.toggle(kept)
        assertEquals(2, state.selection.size); assertFalse(kept.path in state.selection) // refused: one stays
        state.trashSelected()
        assertEquals(2, FileStore(root).trashed().size)
        assertTrue(File(root, kept.path).exists())
        assertTrue(state.dupes.isEmpty())
    }

    @Test fun largeOldStorageAndReceived() {
        File(root, "Download/big.bin").writeBytes(ByteArray(11_000_000))
        val large = com.zirakusa.filem.data.CleanKind.LARGE
        state.go(Screen.Storage)
        assertEquals(0L to 0, state.cleanTotals[large])              // 50 MB by default
        state.chooseLargeMb(10)
        assertEquals(11_000_000L to 1, state.cleanTotals[large])
        state.go(Screen.Clean(large))
        assertEquals(listOf("Download/big.bin"), state.items.map { it.path })
        assertTrue(state.breakdown.isNotEmpty())
        File(root, "Bluetooth").mkdirs(); File(root, "Bluetooth/f.jpg").writeText("bt")
        state.go(Screen.CategoryList(Category.RECEIVED))
        assertEquals(3, state.shown.size)
        state.filterReceived("bluetooth")
        assertEquals(listOf("Bluetooth/f.jpg"), state.shown.map { it.path })
        state.go(Screen.CategoryList(Category.RECEIVED))
        assertNull(state.receivedSource)
    }

    @Test fun compressExtractAndLookInside() {
        state.compress(listOf("Download/a.pdf"), "a.zip")
        assertNull(state.job)
        assertTrue(File(root, "Download/a.zip").exists())
        state.go(Screen.Archive("Download/a.zip"))
        assertEquals(listOf("a.pdf"), state.archive.map { it.name })
        state.extract("Download/a.zip")
        assertEquals("pdf", File(root, "Download/a/a.pdf").readText())
        assertEquals("a", state.notice!!.arg)
        state.go(Screen.Archive("Download/a.pdf"))
        assertTrue(state.loadFailed)
    }

    @Test fun restoringToATakenNameTellsThePerson() {
        val entry = FileStore(root).trash("Download/a.pdf")
        File(root, "Download/a.pdf").writeText("nuevo")
        state.go(Screen.Trash)
        state.restore(state.trash.single { it.id == entry.id })
        assertEquals("a (1).pdf", state.notice!!.arg)
        assertEquals("nuevo", File(root, "Download/a.pdf").readText())
    }
}
