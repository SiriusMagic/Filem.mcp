package com.zirakusa.filem

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import com.zirakusa.filem.data.FileStore
import com.zirakusa.filem.mcp.Confirm
import com.zirakusa.filem.mcp.ConfirmAsk
import com.zirakusa.filem.mcp.ConfirmReceiver
import com.zirakusa.filem.mcp.PendingAsks
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** Arka's files_trash asks on the phone: the notification trashes nothing; only its «Confirmar» does, once. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "es")
class ConfirmAskTest {
    @get:Rule val tmp = TemporaryFolder()
    private val app = RuntimeEnvironment.getApplication()
    private val manager = app.getSystemService(NotificationManager::class.java)
    private val root by lazy { tmp.newFolder("storage").also { File(it, "DCIM").mkdirs(); File(it, "DCIM/a.jpg").writeText("a") } }

    private fun trash(vararg paths: String) = Confirm(Confirm.id(), "files_trash", JSONObject().put("paths", JSONArray(paths.toList())),
        paths.map { it.substringAfterLast('/') }, null, System.currentTimeMillis())

    @Test fun theNotificationAsksAndOnlyTheTapActs() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        ConfirmAsk.store = { FileStore(root) }
        val c = trash("DCIM/a.jpg")
        assertTrue(ConfirmAsk.post(app, c))
        val posted = shadowOf(manager).allNotifications.single()
        assertEquals("Arka quiere mover 1 elemento a la Papelera", posted.extras.getString("android.title"))
        assertEquals("Confirmar", posted.actions.single().title.toString())
        assertTrue(File(root, "DCIM/a.jpg").exists())                                       // asking trashed nothing
        ConfirmReceiver().onReceive(app, Intent("otra.accion").putExtra(ConfirmAsk.EXTRA_ID, c.id))
        ConfirmReceiver().onReceive(app, Intent(ConfirmAsk.ACTION))                          // no question named
        ConfirmReceiver().onReceive(app, Intent(ConfirmAsk.ACTION).putExtra(ConfirmAsk.EXTRA_ID, "inventado"))
        assertTrue(File(root, "DCIM/a.jpg").exists())
        ConfirmReceiver().runNow(app, c.id)
        assertFalse(File(root, "DCIM/a.jpg").exists())
        assertEquals(1, FileStore(root).trashed().size)
        assertNull(ConfirmReceiver().runNow(app, c.id))                                      // never twice
        assertEquals(0, shadowOf(manager).size())
    }

    @Test fun withoutNotificationsItCannotAsk() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val c = trash("DCIM/a.jpg")
        assertFalse(ConfirmAsk.post(app, c))
        assertEquals(0, shadowOf(manager).size())
        assertNull(ConfirmAsk.pending(app).take(c.id))                                       // nothing saved to run later
    }

    @Test fun questionsExpire() {
        var now = 1_000_000L
        val asks = PendingAsks(File(tmp.root, "p.json")) { now }
        val old = trash("DCIM/a.jpg").copy(at = now)
        asks.add(old)
        now += PendingAsks.TTL_MS + 1
        assertNull(asks.take(old.id))
        val fresh = trash("DCIM/a.jpg").copy(at = now)
        asks.add(fresh)
        assertEquals(listOf("a.jpg"), asks.take(fresh.id)!!.names)
    }

    /** Every [PendingAsks] on the same file shares one lock: questions added from many threads are all kept. */
    @Test fun manyQuestionsAtOnceAreAllKept() {
        val file = File(tmp.root, "shared.json")
        val made = java.util.Collections.synchronizedList(mutableListOf<Confirm>())
        (1..8).map { Thread { repeat(15) { trash("DCIM/a.jpg").also { made += it; PendingAsks(file).add(it) } } } }
            .onEach { it.start() }.forEach { it.join() }
        assertEquals(120, made.size)
        made.forEach { assertEquals(it.id, PendingAsks(file).take(it.id)?.id) }
    }

    @Test fun longPathsAreShortenedFromTheStart() {
        assertEquals("/DCIM/a.jpg", ConfirmAsk.shortPath("DCIM/a.jpg"))
        val long = ConfirmAsk.shortPath("a/".repeat(100) + "foto.jpg")
        assertEquals(81, long.length); assertTrue(long.startsWith("/…") && long.endsWith("/foto.jpg"))
    }
}
