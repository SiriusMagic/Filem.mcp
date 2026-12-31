package com.zirakusa.filem

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextInput
import com.zirakusa.filem.ui.screens.rememberNameForm
import com.zirakusa.filem.ui.screens.NameField
import androidx.compose.material3.Surface
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.zirakusa.filem.data.Opener
import com.zirakusa.filem.data.Openers
import com.zirakusa.filem.ui.screens.DropNeeded
import com.zirakusa.filem.ui.screens.OpenWithDialog
import com.zirakusa.filem.data.FileItem
import com.zirakusa.filem.data.FileStore
import com.zirakusa.filem.ui.Actions
import com.zirakusa.filem.ui.FilemApp
import com.zirakusa.filem.ui.FilesState
import com.zirakusa.filem.ui.Screen
import com.zirakusa.filem.ui.screens.PermissionScreen
import com.zirakusa.filem.ui.theme.FilemColors
import com.zirakusa.filem.ui.theme.FilemTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The main screens drawn on a phone, saved to app/build/screenshots, and the taps that move between them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "es-w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenshotsTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val tmp = TemporaryFolder()
    private val opened = mutableListOf<String>()
    private val shared = mutableListOf<String>()
    private val sent = mutableListOf<String>()
    private val actions = object : Actions {
        override fun open(item: FileItem) { opened += item.path }
        override fun share(paths: List<String>) { shared += paths }
        override fun send(paths: List<String>) { sent += paths }
        override fun openArka() {}
    }

    private fun storage() = tmp.newFolder("storage").also { root ->
        listOf("Alarms", "Android", "Audiobooks", "bbb", "codex bot caja", "DCIM", "Documents", "Download", "Movies", "Music")
            .forEach { File(root, it).mkdirs() }
        val now = System.currentTimeMillis()
        fun put(path: String, bytes: Int, daysAgo: Int) = File(root, path).apply { parentFile!!.mkdirs(); writeBytes(ByteArray(bytes)) }
            .setLastModified(now - daysAgo * 86_400_000L - 60_000)
        File(root, "Download/build.txt").writeText("30 bytes de texto de prueba..")
        File(root, "Documents/README.md").writeText("# Filem")
        put("Music/cancion.mp3", 2048, 0)
        put("Download/Stone-1.7.23.apk", 9_400_000, 0)
        put("Download/fotos-viaje.zip", 52_000_000, 1)
        put("Documents/informe final.pdf", 640_000, 1)
        put("Movies/video.mp4", 120_000_000, 4)
        put("Documents/notas.txt", 900, 12)
    }

    private fun state() = FilesState(FileStore(storage()), null, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined)
        .also { it.refresh() }

    /** Ajustes › Icono de la app: the five folders, «Plano» chosen (the default). */
    @Test fun appIcons() {
        compose.setContent { FilemTheme { Box(Modifier.padding(16.dp)) {
            IconCard(FilemColors.Card, FilemColors.Text, FilemColors.Muted, FilemColors.Accent)
        } } }
        compose.onNodeWithText("Plano").assertExists()
        compose.onNodeWithText("Suave").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/filem-icons.png")
    }

    @Test fun navigatorFolderGridAndSelection() {
        val state = state()
        compose.setContent { FilemTheme { FilemApp(state, actions) {} } }
        compose.onNodeWithText("Archivos locales").assertExists()
        compose.onNodeWithText("Ubicación").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/filem-navigator.png")
        compose.onNodeWithText("Mi teléfono").performScrollTo().performClick()
        compose.onNodeWithText("codex bot caja").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/filem-folder-list.png")
        compose.onNodeWithContentDescription("Ver en cuadrícula").performClick()
        compose.onNodeWithTag("grid").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/filem-folder-grid.png")
        compose.onNodeWithText("Download").performClick()
        compose.onNodeWithText("build.txt").performClick()
        assertEquals(listOf("Download/build.txt"), opened)
        compose.onNodeWithText("build.txt").performTouchInput { longClick() }
        compose.onNodeWithText("1 seleccionado").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/filem-selection.png")
        compose.onNodeWithText("build.txt").performClick()                     // a tap while selecting drops it
        compose.onNodeWithContentDescription("Ver en lista").performClick()
        compose.onNodeWithTag("list").assertExists()
        compose.onNodeWithText("build.txt").performTouchInput { longClick() }
        compose.onNodeWithText("1 seleccionado").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/filem-selection-list.png")
    }

    /** A folder can't go to another app, but it goes whole to another phone: from ⋮ and from the selection. */
    @Test fun sendToAnotherPhone() {
        val state = state(); state.go(Screen.Browse(""))
        compose.setContent { FilemTheme { FilemApp(state, actions) {} } }
        compose.onNodeWithText("DCIM").performTouchInput { longClick() }
        compose.onNodeWithContentDescription("Compartir").performClick()
        compose.onNodeWithText("Enviar a otro teléfono").assertExists()
        captureScreenRoboImage("build/screenshots/filem-share-menu.png")
        compose.onNodeWithText("Compartir con otra app").performClick()
        assertEquals(listOf("DCIM"), shared); assertEquals(emptyList<String>(), sent)
        compose.onNodeWithContentDescription("Compartir").performClick()
        compose.onNodeWithText("Enviar a otro teléfono").performClick()
        assertEquals(listOf("DCIM"), sent)
        state.selection = emptySet()
        compose.onAllNodesWithContentDescription("Más opciones")[1].performClick()
        compose.onNodeWithText("Compartir").assertDoesNotExist()
        compose.onNodeWithText("Enviar a otro teléfono").performClick()
        assertEquals(2, sent.size)
    }

    @Test fun stoneDropMissing() {
        var store = 0
        compose.setContent { FilemTheme { DropNeeded(false, { store++ }) {} } }
        captureScreenRoboImage("build/screenshots/filem-drop-missing.png")
        compose.onNodeWithText("Abrir la Tienda").performClick()
        assertEquals(1, store)
    }

    @Test fun categoriesOpenTheirLists() {
        val state = state()
        compose.setContent { FilemTheme { FilemApp(state, actions) {} } }
        compose.onNodeWithText("Zips").performClick()
        compose.onNodeWithText("fotos-viaje.zip").assertExists()
        compose.onNodeWithContentDescription("Atrás").performClick()
        compose.onNodeWithText("APKs").performClick()
        compose.onNodeWithText("Stone-1.7.23.apk").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/filem-apks.png")
        compose.onNodeWithText("Stone-1.7.23.apk").performClick()
        assertEquals(listOf("Download/Stone-1.7.23.apk"), opened)
    }

    @Test fun recentGroups() {
        val state = state()
        compose.setContent { FilemTheme { FilemApp(state, actions) {} } }
        compose.onNodeWithText("Reciente").performClick()
        compose.onNodeWithText("Hoy").assertExists()
        compose.onNodeWithText("cancion.mp3").assertExists()
        compose.onNodeWithText("Ayer").performClick()
        compose.onNodeWithText("fotos-viaje.zip").assertExists()
        // build.txt and README.md are new too: 8 files in the last 30 days.
        compose.onNodeWithTag("recent").performScrollToNode(hasText("8 elementos · Se muestran solo los archivos añadidos en los últimos 30 días"))
        compose.onNodeWithTag("recent").performScrollToIndex(0)
        compose.onRoot().captureRoboImage("build/screenshots/filem-recent.png")
        // «Recargar»: a file saved meanwhile by another app shows up.
        File(state.store.root, "Download/nuevo.pdf").writeText("pdf")
        compose.onNodeWithText("nuevo.pdf").assertDoesNotExist()
        compose.onNodeWithContentDescription("Recargar").performClick()
        compose.onNodeWithText("nuevo.pdf").assertExists()
        compose.onNodeWithText("Navegador").performClick()
        compose.onNodeWithText("Archivos locales").assertExists()
    }

    /** The magnifier of a folder looks only inside it, and says so; one tap widens it to the whole phone. */
    @Test fun searchInsideAFolder() {
        val state = state()
        state.go(Screen.Browse("Documents"))
        compose.setContent { FilemTheme { FilemApp(state, actions) {} } }
        compose.onRoot().captureRoboImage("build/screenshots/filem-folder.png")
        compose.onNodeWithContentDescription("Buscar en esta carpeta").performClick()
        compose.onNodeWithText("Buscar en «Documents»").assertExists()
        compose.onNodeWithText("README.md").assertExists()
        compose.onNodeWithText("fotos-viaje.zip").assertDoesNotExist()
        compose.onRoot().captureRoboImage("build/screenshots/filem-search-folder.png")
        compose.onNodeWithTag("search_field").performTextInput("viaje")
        compose.onNodeWithText("fotos-viaje.zip").assertDoesNotExist()
        compose.onNodeWithText("Buscar en todo el teléfono").performClick()
        compose.onNodeWithText("fotos-viaje.zip").assertExists()
        // And back to the folder with the first chip.
        compose.onNodeWithText("Todo el teléfono").performClick()
        compose.onNodeWithText("Solo en «Documents»").performClick()
        compose.onNodeWithText("fotos-viaje.zip").assertDoesNotExist()
    }

    @Test fun searchWithHistory() {
        val state = state()
        state.rememberSearch("informe"); state.rememberSearch("fotos"); state.rememberSearch("Stone")
        compose.setContent { FilemTheme { FilemApp(state, actions) {} } }
        compose.onNodeWithContentDescription("Buscar").performClick()
        compose.onNodeWithText("Buscar historial").assertExists()
        compose.onNodeWithText("README.md").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/filem-search.png")
        compose.onNodeWithTag("search_field").performTextInput("ftoos")
        compose.onNodeWithText("Nada se llama «ftoos». Esto se parece:").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/filem-search-similar.png")
        compose.onNodeWithTag("search_field").performTextClearance()
        compose.onNodeWithText("fotos").performClick()
        compose.onNodeWithText("fotos-viaje.zip").performClick()
        assertEquals(listOf("fotos", "Stone", "informe"), state.history)
    }

    @OptIn(ExperimentalRoborazziApi::class)
    @Test fun openWithPutsOurAppsFirst() {
        val apps = Openers.order(listOf(Opener("org.videolan.vlc", "Main", "VLC"), Opener(Openers.STONE, "Main", "Stone"),
            Opener(Openers.STONE_VIDEO, "Main", "Stone Video")), "video/mp4", "com.zirakusa.filem")
        val picked = mutableListOf<String>(); var others = false
        compose.setContent { FilemTheme { OpenWithDialog("video.mp4", apps, Openers.ours("video/mp4"), { picked += it.label }, { others = true }) {} } }
        compose.onNodeWithText("Abrir con…").assertExists()
        captureScreenRoboImage("build/screenshots/filem-open-with.png")
        compose.onNodeWithText("Stone Video").performClick()
        compose.onNodeWithText("Otras apps").performClick()
        assertEquals(listOf("Stone Video"), picked); assertTrue(others)
    }

    /** Ajustes: hidden files, then Stone's settings shared by the family (module familia). */
    @Test fun settingsShareTheFamilysPages() {
        val state = state()
        compose.setContent { FilemTheme { FilemApp(state, actions) {} } }
        compose.runOnIdle { state.go(com.zirakusa.filem.ui.Screen.Settings) }
        listOf("Temas y personalización", "Pantalla inmersiva", "Idioma", "Conexión IPC con Gateway Hub", "Opiniones y sugerencias", "Sobre Filem").forEach {
            compose.onNodeWithText(it).performScrollTo().assertExists()
        }
        compose.onRoot().captureRoboImage("build/screenshots/filem-settings.png")
        compose.onNodeWithText("Temas y personalización").performScrollTo().performClick()
        compose.onNodeWithText("Restablecer personalización").performScrollTo().assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/filem-settings-look.png")
    }

    @Test fun permissionScreen() {
        compose.setContent { FilemTheme { PermissionScreen {} } }
        compose.onNodeWithText("Dar acceso").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/filem-permission.png")
    }

    @OptIn(ExperimentalRoborazziApi::class)
    /** «Estados y errores»: an empty folder with its button, «ya existe» under the field, a folder that is gone, an empty bin. */
    @Test fun emptyFailedAndFieldStates() {
        val state = state()
        compose.setContent { FilemTheme { FilemApp(state, actions) {} } }
        compose.runOnIdle { state.go(Screen.Browse("Alarms")) }
        compose.onNodeWithText("Esta carpeta está vacía").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/filem-empty-folder.png")
        compose.runOnIdle { state.go(Screen.Browse("")) }
        compose.runOnIdle { state.go(Screen.Browse("ya-no-existe")) }
        compose.onNodeWithText("No se pudo abrir esta carpeta").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/filem-folder-failed.png")
        compose.onNodeWithText("Volver").performClick(); assertEquals(Screen.Browse(""), state.screen)
        compose.runOnIdle { state.go(Screen.Trash) }
        compose.onNodeWithText("La papelera está vacía").assertExists()
    }

    /** «Carpeta nueva» with a name already in the folder: why not, right under the field. The field is tested on its
     *  own: inside the dialog's window Robolectric never goes idle once the field has the focus. */
    @Test fun nameTakenIsSaidUnderTheField() {
        compose.setContent { FilemTheme { Surface(color = FilemColors.Scrim) { NameField(rememberNameForm("", listOf("Download", "Music"))) {} } } }
        compose.onNodeWithText("Ya hay algo con ese nombre en esta carpeta.").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).performTextInput("download")
        compose.onNodeWithText("Ya hay algo con ese nombre en esta carpeta.").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/filem-name-taken.png")
    }

    /** «Liberar espacio»: the storage bar, «Archivos grandes» to the trash (asked first), «Duplicados» keeping one copy. */
    @Test fun storageAndCleanup() {
        val state = state()
        File(state.store.root, "Music/copia.mp3").writeBytes(ByteArray(2048))       // same content as cancion.mp3
        compose.setContent { FilemTheme { FilemApp(state, actions) {} } }
        compose.onNodeWithText("Liberar espacio").performScrollTo().performClick()
        compose.onNodeWithTag("storage_bar").assertExists()
        compose.onNodeWithText("Archivos grandes").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/filem-storage.png")
        compose.onNodeWithText("Archivos grandes").performClick()
        compose.onNodeWithText("video.mp4").performClick()
        compose.onNodeWithText("A la Papelera (1 · 120 MB)").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/filem-clean-large.png")
        compose.onNodeWithText("A la Papelera (1 · 120 MB)").performClick()
        compose.onNodeWithText("Mover a la papelera").performClick()
        assertFalse(File(state.store.root, "Movies/video.mp4").exists())
        assertEquals(listOf("video.mp4"), state.store.trashed().map { it.name })
        compose.onNodeWithContentDescription("Atrás").performClick()
        compose.onNodeWithText("Duplicados").performClick()
        compose.onNodeWithText("Marcar copias extra").performClick()
        assertEquals(1, state.selection.size)
        compose.onRoot().captureRoboImage("build/screenshots/filem-clean-duplicates.png")
    }

    /** A ZIP opens inside Filem: its folders and files, and «Extraer» into a new folder next to it. */
    @Test fun lookInsideAZip() {
        val state = state()
        java.util.zip.ZipOutputStream(File(state.store.root, "Download/album.zip").outputStream()).use { z ->
            listOf("Fotos/1.jpg", "Fotos/2.jpg", "leeme.txt").forEach { z.putNextEntry(java.util.zip.ZipEntry(it)); z.write(1); z.closeEntry() }
        }
        val opening = object : Actions by actions {
            override fun open(item: FileItem) { state.go(Screen.Archive(item.path)) }
        }
        compose.setContent { FilemTheme { FilemApp(state, opening) {} } }
        compose.runOnIdle { state.go(Screen.Browse("Download")) }
        compose.onNodeWithText("album.zip").performClick()
        compose.onNodeWithText("Fotos").assertExists()
        compose.onNodeWithText("leeme.txt").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/filem-zip.png")
        compose.onNodeWithText("Fotos").performClick()
        compose.onNodeWithText("2.jpg").assertExists()
        compose.onNodeWithText("Extraer").performClick()
        assertTrue(File(state.store.root, "Download/album/Fotos/2.jpg").exists())
    }

    /** «Papelera»: search inside and the days left of each item. */
    @Test fun trashSearchAndDaysLeft() {
        val state = state()
        state.store.trash("Documents/notas.txt"); state.store.trash("Music/cancion.mp3")
        compose.setContent { FilemTheme { FilemApp(state, actions) {} } }
        compose.runOnIdle { state.go(Screen.Trash) }
        compose.onNodeWithText("cancion.mp3").assertExists()
        compose.onNodeWithTag("trash_search").performTextInput("notas")
        compose.onNodeWithText("cancion.mp3").assertDoesNotExist()
        compose.onNodeWithText("notas.txt").assertExists()
        compose.onNodeWithText("quedan 30 días", substring = true).assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/filem-trash-search.png")
    }

    /** ⋮ › «Mover a la papelera» asks first, like the selection bar; «Cancelar» keeps the file. */
    @Test fun trashFromTheItemMenuAsksFirst() {
        val state = state()
        compose.setContent { FilemTheme { FilemApp(state, actions) {} } }
        compose.runOnIdle { state.go(Screen.Browse("Music")) }
        fun menu() = compose.onAllNodesWithContentDescription("Más opciones")[1].performClick()
        menu(); compose.onNodeWithText("Mover a la papelera").performClick()
        compose.onNodeWithText("¿Mover 1 elemento a la papelera?").assertExists()
        assertTrue(File(state.store.root, "Music/cancion.mp3").exists())
        compose.onNodeWithText("Cancelar").performClick()
        assertTrue(File(state.store.root, "Music/cancion.mp3").exists())
        menu(); compose.onNodeWithText("Mover a la papelera").performClick()
        compose.onAllNodesWithText("Mover a la papelera").onLast().performClick()
        assertFalse(File(state.store.root, "Music/cancion.mp3").exists())
        assertEquals(listOf("cancion.mp3"), state.store.trashed().map { it.name })
    }
}
