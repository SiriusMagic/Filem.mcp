package com.zirakusa.filem

import com.zirakusa.filem.data.FileStore
import com.zirakusa.filem.mcp.Access
import com.zirakusa.filem.mcp.Confirm
import com.zirakusa.filem.mcp.McpHandler
import com.zirakusa.filem.mcp.MoreTools
import com.zirakusa.filem.mcp.Phone
import com.zirakusa.filem.mcp.Token
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** Filem's MCP: tools list, good calls, bad arguments, not found, read-only, paths that try to escape, hub link. */
@RunWith(RobolectricTestRunner::class)
class McpTest {
    @get:Rule val tmp = TemporaryFolder()
    private val root by lazy { tmp.newFolder("storage").also {
        File(it, "Download").mkdirs(); File(it, "Download/informe.txt").writeText("Hola Filem"); File(it, "DCIM").mkdirs()
    } }
    private val reader = Token("fil_" + "r".repeat(40), Access.READ)
    private val writer = Token("fil_" + "w".repeat(40), Access.WRITE)
    private var changes = 0
    private var canAsk = true
    private val asked = mutableListOf<Confirm>()
    private val stars = mutableSetOf<String>()
    private val phone = object : Phone {
        override fun favorites() = stars.toSet()
        override fun setFavorite(path: String, on: Boolean) { if (on) stars += path else stars -= path }
        override fun ask(confirm: Confirm) = canAsk.also { if (it) asked += confirm }
    }
    private val handler by lazy { McpHandler({ listOf(reader, writer) }, { FileStore(root) }, "0.1.0", onChanged = { changes++ }, phone = { phone }) }
    /** The person tapped «Confirmar» on the last question. */
    private fun confirmLast() = MoreTools.confirmed(asked.removeAt(asked.lastIndex), FileStore(root))

    private fun raw(token: Token, method: String, params: JSONObject = JSONObject()) = runBlocking {
        handler.handle("POST", "/mcp", mapOf("Authorization" to "Bearer ${token.secret}"), emptyMap(),
            JSONObject().put("jsonrpc", "2.0").put("id", 1).put("method", method).put("params", params).toString())
    }
    private fun rpc(token: Token, method: String, params: JSONObject = JSONObject()) = JSONObject(raw(token, method, params).body).getJSONObject("result")
    private fun tool(token: Token, name: String, args: JSONObject) = rpc(token, "tools/call", JSONObject().put("name", name).put("arguments", args))
    private fun ok(token: Token, name: String, args: JSONObject = JSONObject()) =
        tool(token, name, args).also { assertFalse(it.toString(), it.optBoolean("isError")) }.getJSONObject("structuredContent")
    private fun code(token: Token, name: String, args: JSONObject = JSONObject()) = tool(token, name, args).also { assertTrue(it.optBoolean("isError")) }
        .getJSONObject("structuredContent").getJSONObject("error").getString("code")

    @Test fun toolsFollowTheAccess() {
        fun names(t: Token) = rpc(t, "tools/list").getJSONArray("tools").let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("name") } }
        assertEquals(listOf("files_list", "files_search", "files_info", "files_recent", "files_storage", "files_read_text",
            "files_trash_list", "files_archive_list", "files_large", "files_old", "files_duplicates", "files_favorites"), names(reader))
        assertTrue(names(writer).containsAll(listOf("files_create_folder", "files_rename", "files_copy", "files_move", "files_trash",
            "files_trash_restore", "files_trash_empty", "files_compress", "files_extract", "files_favorite_set")))
        val tools = rpc(writer, "tools/list").getJSONArray("tools").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
        assertEquals(setOf("files_trash", "files_move", "files_trash_empty"), tools.filter {
            it.getJSONObject("annotations").getBoolean("destructiveHint") }.map { it.getString("name") }.toSet())
        assertEquals("filem", rpc(reader, "initialize").getJSONObject("serverInfo").getString("name"))
    }

    @Test fun goodCalls() {
        assertEquals(2, ok(reader, "files_list").getInt("total"))
        assertEquals("Hola Filem", ok(reader, "files_read_text", JSONObject().put("path", "Download/informe.txt")).getString("text"))
        assertEquals("Download/informe.txt", ok(reader, "files_search", JSONObject().put("query", "INFORME")).getJSONArray("files")
            .getJSONObject(0).getString("path"))
        File(root, "Download/fotos.zip").writeText("zip")
        assertEquals("zips", ok(reader, "files_search", JSONObject().put("category", "zips")).getJSONArray("files")
            .getJSONObject(0).getString("category"))
        assertEquals(2, ok(reader, "files_search", JSONObject().put("category", "received")).getJSONArray("files").length())
        val storage = ok(reader, "files_storage").getJSONObject("categories")
        assertEquals(1, storage.getJSONObject("zips").getInt("files"))
        assertEquals(2, storage.getJSONObject("downloads").getInt("files"))
        assertEquals("folder", ok(writer, "files_create_folder", JSONObject().put("path", "DCIM").put("name", "Viaje")).getString("kind"))
        ok(writer, "files_copy", JSONObject().put("paths", JSONArray().put("Download/informe.txt")).put("to", "DCIM/Viaje"))
        assertTrue(File(root, "DCIM/Viaje/informe.txt").exists())
        assertTrue(ok(writer, "files_trash", JSONObject().put("path", "Download/informe.txt")).getBoolean("asked"))
        assertTrue(File(root, "Download/informe.txt").exists()) // asking moved nothing
        confirmLast()
        assertFalse(File(root, "Download/informe.txt").exists())
        assertEquals(2, changes)
    }

    @Test fun badArgumentsAndNotFound() {
        assertEquals("BAD_ARGUMENT", code(reader, "files_list", JSONObject().put("sort", "color")))
        assertEquals("BAD_ARGUMENT", code(reader, "files_list", JSONObject().put("extra", 1)))
        assertEquals("BAD_ARGUMENT", code(reader, "files_search", JSONObject()))
        assertEquals("BAD_ARGUMENT", code(reader, "files_search", JSONObject().put("category", "rars")))
        assertEquals("BAD_ARGUMENT", code(writer, "files_move", JSONObject().put("paths", "Download").put("to", "DCIM")))
        assertEquals("BAD_NAME", code(writer, "files_rename", JSONObject().put("path", "DCIM").put("new_name", "../x")))
        assertEquals("NOT_FOUND", code(reader, "files_info", JSONObject().put("path", "nada/aqui.txt")))
        assertEquals("NOT_FOUND", code(reader, "files_search", JSONObject().put("category", "zips").put("under", "nada")))
        assertEquals("BAD_PATH", code(reader, "files_list", JSONObject().put("path", "../")))
        assertEquals("BAD_PATH", code(reader, "files_list", JSONObject().put("path", ".filem")))
        assertEquals("UNKNOWN_TOOL", code(reader, "files_format"))
    }

    @Test fun readOnlyPausedAndWrongTokens() {
        assertEquals("READ_ONLY", code(reader, "files_trash", JSONObject().put("path", "DCIM")))
        assertTrue(File(root, "DCIM").exists())
        assertEquals(401, raw(Token("wrong_" + "x".repeat(40)), "tools/list").status)
        assertEquals(401, runBlocking { handler.handle("POST", "/mcp", emptyMap(), emptyMap(), "{}") }.status)
    }

    /** Arka runs the tools through the signed IPC door (`familia` › hub): only Arka, only with the switch on, no public link. */
    @Test fun arkaRunsToolsOverIpc() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        com.zirakusa.filem.mcp.McpMode.load(app)
        val list = JSONObject(com.zirakusa.filem.mcp.McpMode.local("""{"jsonrpc":"2.0","id":1,"method":"tools/list"}""")!!)
        assertTrue(list.getJSONObject("result").getJSONArray("tools").length() > 0)
        com.zirakusa.familia.hub.HubIpc.load(app)
        fun ask(method: String, arka: Boolean = true) = com.zirakusa.familia.hub.HubIpc.answer(method,
            android.os.Bundle().apply { putString("request", """{"jsonrpc":"2.0","id":2,"method":"tools/list"}""") }, arka, "com.zirakusa.gatewayhub", run = { com.zirakusa.filem.mcp.McpMode.local(it) })
        com.zirakusa.familia.hub.HubIpc.enable(false)
        assertEquals("NOT_SAME_DEVELOPER", ask("tool", arka = false).getString("error"))
        assertEquals("IPC_OFF", ask("tool").getString("error"))
        com.zirakusa.familia.hub.HubIpc.enable(true)
        assertEquals(2, JSONObject(ask("tool").getString("response")!!).getInt("id"))
        assertEquals("IPC_ONLY", ask("link").getString("error"))
        com.zirakusa.familia.hub.HubIpc.enable(false)
    }

    /** files_trash, files_move and files_trash_empty only ask; the person's «Confirmar» does it; without notifications, CANNOT_ASK. */
    @Test fun askingToolsNeverActAlone() {
        File(root, "Download/b.txt").writeText("b")
        val out = ok(writer, "files_trash", JSONObject().put("paths", JSONArray().put("Download/informe.txt").put("Download/b.txt")))
        assertEquals(2, out.getInt("items")); assertFalse(out.getBoolean("done"))
        assertEquals(listOf("Download/informe.txt", "Download/b.txt"), asked.last().names) // paths: same names can be told apart
        assertTrue(File(root, "Download/b.txt").exists())
        confirmLast()
        assertEquals(2, FileStore(root).trashed().size)
        ok(writer, "files_move", JSONObject().put("paths", JSONArray().put("DCIM")).put("to", "Download"))
        assertEquals("/Download", asked.last().target)
        assertTrue(File(root, "DCIM").exists())
        confirmLast()
        assertTrue(File(root, "Download/DCIM").isDirectory)
        ok(writer, "files_trash_empty")
        assertEquals(2, FileStore(root).trashed().size)
        assertEquals(2, confirmLast().getInt("emptied"))
        assertEquals(0, ok(writer, "files_trash_empty").getInt("emptied")) // nothing to ask
        canAsk = false
        assertEquals("CANNOT_ASK", code(writer, "files_trash", JSONObject().put("path", "Download/DCIM")))
        assertEquals("CANNOT_ASK", code(writer, "files_move", JSONObject().put("paths", JSONArray().put("Download/DCIM")).put("to", "")))
        assertTrue(File(root, "Download/DCIM").exists()); assertTrue(asked.isEmpty())
        canAsk = true
        assertEquals("BAD_ARGUMENT", code(writer, "files_trash", JSONObject()))
        assertEquals("BAD_ARGUMENT", code(writer, "files_trash", JSONObject().put("path", "a").put("paths", JSONArray().put("b"))))
        assertEquals("NOT_FOUND", code(writer, "files_trash", JSONObject().put("path", "nada.txt")))
        assertEquals("BAD_PATH", code(writer, "files_trash", JSONObject().put("path", "")))
        assertEquals("INTO_ITSELF", code(writer, "files_move", JSONObject().put("paths", JSONArray().put("Download")).put("to", "Download/DCIM")))
        File(root, "Download/informe.txt").writeText("x")
        assertEquals("NOT_A_FOLDER", code(writer, "files_move", JSONObject().put("paths", JSONArray().put("Download/DCIM")).put("to", "Download/informe.txt")))
        assertEquals("READ_ONLY", code(reader, "files_trash_empty"))
        assertTrue(asked.isEmpty())
    }

    @Test fun trashListAndRestore() {
        ok(writer, "files_trash", JSONObject().put("path", "Download/informe.txt")); confirmLast()
        val list = ok(reader, "files_trash_list")
        assertEquals(1, list.getInt("total"))
        val entry = list.getJSONArray("items").getJSONObject(0)
        assertEquals(30, entry.getInt("daysLeft")); assertEquals("Download/informe.txt", entry.getString("original"))
        assertEquals(0, ok(reader, "files_trash_list", JSONObject().put("query", "nada")).getInt("total"))
        File(root, "Download/informe.txt").writeText("nuevo")
        val back = ok(writer, "files_trash_restore", JSONObject().put("id", entry.getString("id")))
        assertTrue(back.getBoolean("renamed")); assertEquals("informe (1).txt", back.getString("name"))
        assertEquals("nuevo", File(root, "Download/informe.txt").readText())
        assertEquals("NOT_FOUND", code(writer, "files_trash_restore", JSONObject().put("id", "nada")))
        assertEquals("BAD_ARGUMENT", code(writer, "files_trash_restore", JSONObject()))
        assertEquals("BAD_ARGUMENT", code(reader, "files_trash_list", JSONObject().put("limit", 0)))
    }

    @Test fun zipTools() {
        val zip = ok(writer, "files_compress", JSONObject().put("paths", JSONArray().put("Download")))
        assertEquals("Download.zip", zip.getString("name"))
        val inside = ok(reader, "files_archive_list", JSONObject().put("path", "Download.zip"))
        assertEquals(2, inside.getInt("total"))
        assertTrue(inside.getJSONArray("items").getJSONObject(1).getBoolean("safe"))
        val out = ok(writer, "files_extract", JSONObject().put("path", "Download.zip").put("to", "DCIM"))
        assertEquals("DCIM/Download", out.getString("path"))
        assertEquals("Hola Filem", File(root, "DCIM/Download/Download/informe.txt").readText())
        assertEquals("DCIM/Download (1)", ok(writer, "files_extract", JSONObject().put("path", "Download.zip").put("to", "DCIM")).getString("path"))
        assertEquals("NOT_A_ZIP", code(reader, "files_archive_list", JSONObject().put("path", "Download/informe.txt")))
        assertEquals("NOT_FOUND", code(writer, "files_extract", JSONObject().put("path", "nada.zip")))
        assertEquals("BAD_ARGUMENT", code(writer, "files_compress", JSONObject().put("paths", "Download")))
        assertEquals("BAD_NAME", code(writer, "files_compress", JSONObject().put("paths", JSONArray().put("DCIM")).put("name", "a/b")))
        assertEquals("BAD_PATH", code(writer, "files_extract", JSONObject().put("path", "../x.zip")))
        assertEquals("READ_ONLY", code(reader, "files_extract", JSONObject().put("path", "Download.zip")))
    }

    @Test fun cleanupTools() {
        File(root, "DCIM/a.jpg").writeText("Hola Filem"); File(root, "DCIM/grande.mp4").writeBytes(ByteArray(2_000_000))
        val large = ok(reader, "files_large", JSONObject().put("min_mb", 1))
        assertEquals(1, large.getInt("total")); assertEquals(2_000_000L, large.getLong("totalBytes"))
        assertEquals(0, ok(reader, "files_large").getInt("total"))
        File(root, "DCIM/a.jpg").setLastModified(System.currentTimeMillis() - 100 * 86_400_000L)
        assertEquals("DCIM/a.jpg", ok(reader, "files_old").getJSONArray("files").getJSONObject(0).getString("path"))
        val dupes = ok(reader, "files_duplicates").getJSONArray("groups")
        assertEquals(1, dupes.length()); assertEquals(2, dupes.getJSONObject(0).getJSONArray("files").length())
        assertEquals(0, ok(reader, "files_duplicates", JSONObject().put("under", "Music")).getJSONArray("groups").length())
        assertEquals("BAD_ARGUMENT", code(reader, "files_large", JSONObject().put("min_mb", 0)))
        assertEquals("BAD_ARGUMENT", code(reader, "files_old", JSONObject().put("days", "mucho")))
        assertEquals("BAD_ARGUMENT", code(reader, "files_duplicates", JSONObject().put("under", 3)))
        assertTrue(File(root, "DCIM/a.jpg").exists() && File(root, "Download/informe.txt").exists()) // read only
    }

    @Test fun favoritesStorageAndReceived() {
        assertEquals(0, ok(reader, "files_favorites").getJSONArray("items").length())
        assertTrue(ok(writer, "files_favorite_set", JSONObject().put("path", "DCIM").put("starred", true)).getBoolean("starred"))
        assertEquals("DCIM", ok(reader, "files_favorites").getJSONArray("items").getJSONObject(0).getString("path"))
        assertEquals("NOT_FOUND", code(writer, "files_favorite_set", JSONObject().put("path", "nada").put("starred", true)))
        assertEquals("BAD_ARGUMENT", code(writer, "files_favorite_set", JSONObject().put("path", "DCIM").put("starred", "sí")))
        assertEquals("READ_ONLY", code(reader, "files_favorite_set", JSONObject().put("path", "DCIM").put("starred", false)))
        val storage = ok(reader, "files_storage")
        assertEquals(storage.getLong("totalBytes") - storage.getLong("freeBytes"), storage.getLong("usedBytes"))
        assertTrue(storage.has("otherBytes") && storage.has("trashBytes"))
        File(root, "Bluetooth").mkdirs(); File(root, "Bluetooth/foto.jpg").writeText("bt")
        val bt = ok(reader, "files_search", JSONObject().put("category", "received").put("source", "bluetooth")).getJSONArray("files")
        assertEquals(1, bt.length()); assertEquals("Bluetooth/foto.jpg", bt.getJSONObject(0).getString("path"))
        assertEquals("BAD_ARGUMENT", code(reader, "files_search", JSONObject().put("category", "zips").put("source", "bluetooth")))
        assertEquals("BAD_ARGUMENT", code(reader, "files_search", JSONObject().put("category", "received").put("source", "sms")))
    }

    /** 120 calls a minute; the IPC side keeps one handler, so the window is not reset on every call. */
    @Test fun rateLimitHolds() {
        var clock = 0L
        val limited = McpHandler({ listOf(reader) }, { FileStore(root) }, "0.1.0", now = { clock })
        fun status() = runBlocking { limited.handle("POST", "/mcp", mapOf("Authorization" to "Bearer ${reader.secret}"), emptyMap(),
            """{"jsonrpc":"2.0","id":1,"method":"ping"}""") }.status
        repeat(McpHandler.PER_MINUTE) { assertEquals(200, status()) }
        assertEquals(429, status())
        clock += 60_001
        assertEquals(200, status())
        assertTrue(com.zirakusa.filem.mcp.McpMode.handler === com.zirakusa.filem.mcp.McpMode.handler)
    }
}
