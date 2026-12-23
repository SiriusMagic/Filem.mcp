package com.zirakusa.filem

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Looper
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.isRoot
import com.github.takahirom.roborazzi.captureRoboImage
import com.zirakusa.familia.hub.HubAsk
import com.zirakusa.familia.hub.HubIpc
import com.zirakusa.filem.data.FileFailure
import com.zirakusa.filem.data.FileStore
import com.zirakusa.filem.mcp.AskNotes
import com.zirakusa.filem.mcp.Confirm
import com.zirakusa.filem.mcp.PendingAsks
import com.zirakusa.filem.mcp.askAbout
import com.zirakusa.filem.mcp.paths
import com.zirakusa.filem.ui.Actions
import com.zirakusa.filem.ui.FilemApp
import com.zirakusa.filem.ui.FilesState
import com.zirakusa.filem.ui.Screen
import com.zirakusa.filem.ui.theme.FilemTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** What an AI asks: only the person's tap inside Filem does it, exactly as shown; and what other apps can't do by opening Filem. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "es-w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AsksTest {
    @get:Rule val tmp = TemporaryFolder()
    @get:Rule val compose = createComposeRule()
    private val app = RuntimeEnvironment.getApplication()
    private val manager = app.getSystemService(NotificationManager::class.java)
    private val root by lazy { tmp.newFolder("storage").also {
        File(it, "DCIM/Viaje").mkdirs(); File(it, "DCIM/a.jpg").writeText("aaaa"); File(it, "DCIM/Viaje/b.jpg").writeText("bb"); File(it, "DCIM/Viaje/.c").writeText("c")
        File(it, "Download").mkdirs(); File(it, "Download/a.jpg").writeText("otra")
    } }
    private var time = 1_800_000_000_000
    private val asks by lazy { PendingAsks(File(tmp.root, "asks.json")) { time } }
    private val state by lazy { FilesState(FileStore(root), null, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined).also { it.asks.pending = asks } }

    private fun confirm(tool: String, args: JSONObject) = Confirm(Confirm.id(), tool, args, emptyList(), time).let { it.copy(names = it.paths) }
    private fun ask(tool: String, args: JSONObject) = confirm(tool, args).also { assertTrue(asks.add(it)) }
    private fun show() = compose.setContent { FilemTheme { FilemApp(state, object : Actions {
        override fun open(item: com.zirakusa.filem.data.FileItem) = Unit
        override fun share(paths: List<String>) = Unit
        override fun openArka() = Unit
    }) {} } }
    private fun shot(name: String) { compose.waitForIdle(); onView(isRoot()).inRoot(isDialog()).captureRoboImage("build/screenshots/ask-$name.png") }

    // ── In the app ──

    @Test fun thePersonSeesTheWholePathsAndOnlyTheTapActs() {
        val c = ask("files_move", askAbout(listOf("DCIM/a.jpg", "DCIM/Viaje"), "to" to "Download"))
        show(); state.asks.review(c.id); compose.waitForIdle()
        listOf("Arka quiere mover 2 elementos", "3 archivos en total · 7 B", "/DCIM/a.jpg", "/DCIM/Viaje", "Carpeta con 2 archivos · 3 B", "A: /Download").forEach { compose.onNodeWithText(it).assertExists() }
        compose.onNodeWithText("«a (1).jpg»", substring = true).assertExists(); shot("mover")
        assertTrue(File(root, "DCIM/a.jpg").exists())
        compose.onNodeWithText("Confirmar").performClick(); compose.waitForIdle()
        assertEquals("aaaa", File(root, "Download/a (1).jpg").readText()); assertEquals("otra", File(root, "Download/a.jpg").readText()); assertTrue(File(root, "Download/Viaje/b.jpg").exists())
        state.asks.review(c.id); assertNull(state.asks.shown); assertEquals(R.string.ask_gone, state.notice!!.res)       // once
    }

    @Test fun noMeansNothingAndBackKeepsIt() {
        val c = ask("files_trash", askAbout(listOf("DCIM/a.jpg")))
        show(); state.asks.review(c.id); compose.waitForIdle(); state.asks.close(); assertNotNull(asks.get(c.id))
        state.asks.review(c.id); compose.waitForIdle(); compose.onNodeWithText("No").performClick(); compose.waitForIdle()
        assertNull(asks.get(c.id)); assertTrue(File(root, "DCIM/a.jpg").exists()); assertTrue(FileStore(root).trashed().isEmpty())
    }

    /** Whatever changes after it was read (a file, a new one inside a folder, the destination, the question itself): nothing is done. */
    @Test fun nothingRunsIfItIsNotWhatWasShown() {
        fun attempt(change: (String) -> Unit) {
            val c = ask("files_move", askAbout(listOf("DCIM/a.jpg", "DCIM/Viaje"), "to" to "Download")); state.asks.review(c.id); assertNotNull(state.asks.shown)
            change(c.id); state.asks.decide(true)
            assertTrue(state.notice!!.res in listOf(R.string.ask_changed, R.string.ask_gone)); assertTrue(File(root, "DCIM/a.jpg").exists() && File(root, "DCIM/Viaje").exists())
            time += PendingAsks.WINDOW_MS; state.notice = null
        }
        attempt { File(root, "DCIM/a.jpg").writeText("bbbbb") }
        attempt { File(root, "DCIM/Viaje/nuevo.txt").writeText("x") }
        attempt { File(root, "Download/Viaje").mkdirs() }
        attempt { File(tmp.root, "asks.json").let { f -> f.writeText(f.readText().replace("\"Download\"", "\"\"")) } }
        attempt { time += PendingAsks.TTL_MS + 1 }
        // Another question, or an id nobody made, doesn't touch the one being read.
        val first = ask("files_trash", askAbout(listOf("DCIM/a.jpg"))); state.asks.review(first.id)
        state.asks.review(ask("files_trash", askAbout(listOf("DCIM/Viaje"))).id); state.asks.review("nadie")
        assertEquals(first.id, state.asks.shown!!.confirm.id)
    }

    @Test fun emptyingTheTrashDeletesOnlyWhatWasShown() {
        val store = FileStore(root); store.trash("DCIM/a.jpg")
        val c = ask("files_trash_empty", JSONObject()); show(); state.asks.review(c.id); compose.waitForIdle()
        compose.onNodeWithText("Se borrará para siempre. No se puede deshacer.").performScrollTo().assertExists(); shot("vaciar")
        compose.onNodeWithText("Confirmar").performClick(); compose.waitForIdle(); assertTrue(store.trashed().isEmpty())
        store.trash("Download/a.jpg"); val again = ask("files_trash_empty", JSONObject()); state.asks.review(again.id)
        store.trash("DCIM/Viaje"); state.asks.decide(true); assertEquals(2, store.trashed().size)
    }

    @Test fun theOtherQuestionsSayWhatTheyDo() {
        File(root, "Download/x\u202Egpj.txt").writeText("x")
        show()
        val rename = ask("files_rename", askAbout(listOf("Download/x\u202Egpj.txt"), "new_name" to "factura.apk")); state.asks.review(rename.id); compose.waitForIdle()
        listOf("/Download/x\uFFFDgpj.txt", "Nuevo: /Download/factura.apk").forEach { compose.onNodeWithText(it).assertExists() }
        compose.onNodeWithText("Cambia el tipo de archivo", substring = true).assertExists(); shot("renombrar")
        state.asks.decide(true); compose.waitForIdle(); assertTrue(File(root, "Download/factura.apk").exists())
        val zip = ask("files_compress", askAbout(listOf("DCIM"), "to" to "", "name" to "DCIM.zip")); state.asks.review(zip.id); compose.waitForIdle()
        compose.onNodeWithText("A: /DCIM.zip").assertExists(); state.asks.decide(true); compose.waitForIdle()
        val out = ask("files_extract", askAbout(listOf("DCIM.zip"), "to" to "Download")); state.asks.review(out.id); compose.waitForIdle()
        compose.onNodeWithText("3 archivos en total · 7 B").assertExists(); compose.onNodeWithText("A: /Download/DCIM").assertExists()
        state.asks.decide(true); compose.waitForIdle(); assertTrue(File(root, "Download/DCIM/DCIM/a.jpg").exists())
        assertEquals(emptyList<String>(), root.walkTopDown().filter { it.name.endsWith("(1)") }.map { it.name }.toList())
    }

    // ── The questions ──

    @Test fun fewAtATimeOneAnswerAndAnEnd() {
        val old = ask("files_trash", askAbout(listOf("DCIM/a.jpg"))); time += PendingAsks.TTL_MS + 1
        assertNull(asks.get(old.id)); assertNull(asks.take(old.id))
        // From many threads at once, on the same file: never more than fit, and each is used once.
        val made = java.util.Collections.synchronizedList(mutableListOf<Confirm>())
        (1..8).map { Thread { repeat(15) { confirm("files_trash", askAbout(listOf("DCIM/a.jpg"))).let { c -> if (PendingAsks(File(tmp.root, "asks.json")) { time }.add(c)) made += c } } } }
            .onEach { it.start() }.forEach { it.join() }
        assertEquals(PendingAsks.PENDING, made.size)
        made.forEach { assertEquals(it.id, asks.take(it.id)?.id); assertNull(asks.take(it.id)) }
        repeat(PendingAsks.RECENT - PendingAsks.PENDING) { asks.take(ask("files_trash", askAbout(listOf("DCIM/a.jpg"))).id) }
        assertFalse(asks.add(confirm("files_trash", askAbout(listOf("DCIM/a.jpg")))))                                   // answering doesn't let it insist
        time += PendingAsks.WINDOW_MS; ask("files_trash", askAbout(listOf("DCIM/a.jpg")))
    }

    @Test fun theNotificationOnlyOpensFilem() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS); time = System.currentTimeMillis()
        listOf(confirm("files_trash", askAbout(listOf("DCIM/secreto.jpg"))), confirm("files_rename", askAbout(listOf("DCIM/a.jpg"), "new_name" to "secreto.jpg")),
            confirm("files_move", askAbout(listOf("DCIM/a.jpg"), "to" to "secreto"))).forEach { assertTrue(AskNotes.post(app, it)) }
        val all = shadowOf(manager).allNotifications; assertEquals(3, all.size)
        assertEquals(setOf("Arka quiere mover 1 elemento a la Papelera", "Arka quiere cambiar un nombre", "Arka quiere mover 1 elemento"), all.map { it.extras.getString("android.title") }.toSet())
        all.forEach { n ->
            assertTrue(n.actions.isNullOrEmpty()); assertNull(n.fullScreenIntent)
            val pending = shadowOf(n.contentIntent)
            assertTrue(pending.isActivityIntent && pending.isImmutable); assertEquals(MainActivity::class.java.name, pending.savedIntent.component!!.className)
            assertEquals(setOf(MainActivity.ASK), pending.savedIntent.extras!!.keySet()); assertNull(pending.savedIntent.data)
            val words = n.extras.keySet().joinToString { @Suppress("DEPRECATION") n.extras.get(it).toString() }
            assertFalse(words, words.contains("secreto") || words.contains("a.jpg"))
        }
        assertEquals("TOO_MANY", assertThrows(FileFailure::class.java) { AskNotes.post(app, confirm("files_trash", askAbout(listOf("DCIM/a.jpg")))) }.code)
    }

    @Test fun withoutNotificationsItCannotAsk() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val c = confirm("files_trash", askAbout(listOf("DCIM/a.jpg"))).copy(at = System.currentTimeMillis())
        assertFalse(AskNotes.post(app, c))
        assertEquals(0, shadowOf(manager).size())
        assertNull(AskNotes.pending(app).take(c.id))                                                                    // nothing saved to run later
    }

    // ── Other apps ──

    @Test fun noIntentFromOutsideConfirmsInstallsOrConnects() {
        val c = confirm("files_trash_empty", JSONObject()).copy(at = System.currentTimeMillis()); AskNotes.pending(app).add(c)
        fun main(action: String? = null) = Intent(app, MainActivity::class.java).setAction(action)
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS); org.robolectric.shadows.ShadowEnvironment.addExternalDir("storage")
        assertTrue(android.os.Environment.isExternalStorageManager())                                                   // the whole app opens, not its permission page
        val apk = android.net.Uri.parse("content://otra.app/virus.apk")
        listOf(main().putExtra(HubAsk.OPEN, true), main("com.zirakusa.filem.action.CONFIRM").putExtra("com.zirakusa.filem.CONFIRM_ID", c.id), main(ACTION_SEARCH), main().putExtra(MainActivity.ASK, "nadie"),
            main(Intent.ACTION_VIEW).setDataAndType(apk, "application/vnd.android.package-archive"), main("com.zirakusa.gatewayhub.action.APP").putExtra("enable", true)).forEach { hostile ->
            Robolectric.buildActivity(MainActivity::class.java, hostile).use { it.setup(); shadowOf(Looper.getMainLooper()).idle() }
            assertTrue(generateSequence { shadowOf(app).nextStartedActivity }.none { it.type == "application/vnd.android.package-archive" })
        }
        // «Elegir archivo» answers no question.
        Robolectric.buildActivity(PickActivity::class.java, Intent(Intent.ACTION_GET_CONTENT).setType("*/*").putExtra(MainActivity.ASK, c.id).putExtra(HubAsk.OPEN, true)).use { it.setup() }
        assertNotNull(AskNotes.pending(app).get(c.id)); assertFalse(HubIpc.enabled)
    }

    @Test fun onlyTheseDoorsAreOpen() {
        val flags = PackageManager.GET_ACTIVITIES or PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS or PackageManager.GET_SERVICES
        val info = app.packageManager.getPackageInfo(app.packageName, flags)
        fun mine(name: String) = name.startsWith("com.zirakusa")
        assertEquals(setOf(MainActivity::class.java.name, PickActivity::class.java.name), info.activities!!.filter { it.exported && mine(it.name) }.map { it.targetActivity ?: it.name }.toSet())
        assertTrue(info.receivers.orEmpty().none { it.exported && mine(it.name) }); assertTrue(info.services.orEmpty().none { it.exported && mine(it.name) })
        info.providers!!.filter { it.exported }.forEach { assertNotNull(it.name, it.readPermission); assertNotNull(it.name, it.writePermission) }
    }

    @Test fun arkasConnectOpensThePageAndSwitchesNothing() {
        HubIpc.load(app); state.openHub = true; state.go(Screen.Settings); show(); compose.waitForIdle()
        compose.onNodeWithText("Solo tú puedes encenderlo", substring = true).assertExists(); assertFalse(state.openHub); assertFalse(HubIpc.enabled)
    }

    /** Coming from 1.0.0 with the switch on: off, and said once. */
    @Test fun theUpdateTurnsItOffAndSaysItOnce() {
        app.getSharedPreferences("hub_ipc", 0).edit().clear().putBoolean("enabled", true).commit()
        HubIpc.javaClass.getDeclaredField("prefs").apply { isAccessible = true }.set(HubIpc, null)
        HubIpc.load(app); assertFalse(HubIpc.enabled)
        show(); compose.waitForIdle()
        compose.onNodeWithText("ya no está conectada con Arka", substring = true).assertExists()
        compose.onNodeWithText("Entendido").performClick(); compose.waitForIdle(); assertNull(HubIpc.notice)
    }
}
