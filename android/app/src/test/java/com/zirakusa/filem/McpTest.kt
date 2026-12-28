package com.zirakusa.filem

import com.zirakusa.filem.data.FileStore
import com.zirakusa.filem.mcp.Access
import com.zirakusa.filem.mcp.AskLook
import com.zirakusa.filem.mcp.Confirm
import com.zirakusa.filem.mcp.McpHandler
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
    /** A second goes by with each call, so a long test isn't stopped by the 120 a minute ([rateLimitHolds] checks them). */
    private var clock = 0L
    private var canAsk = true
    private val asked = mutableListOf<Confirm>()
    private val stars = mutableSetOf<String>()
    private val phone = object : Phone {
        override fun favorites() = stars.toSet()
        override fun setFavorite(path: String, on: Boolean) { if (on) stars += path else stars -= path }
        override fun ask(confirm: Confirm) = canAsk.also { if (it) asked += confirm }
    }
    private val handler by lazy { McpHandler({ listOf(reader, writer) }, { FileStore(root, guarded = true) }, "0.1.0", onChanged = { changes++ }, now = { clock += 1000; clock }, phone = { phone }) }
    /** The person read the last question in Filem and tapped «Confirmar». */
    private fun confirmLast() { val c = asked.removeAt(asked.lastIndex); val store = FileStore(root, guarded = true); AskLook.run(c, AskLook.of(c, store), store) }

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

    @Test fun archivesOfOtherKinds() {
        java.util.zip.GZIPOutputStream(File(root, "Download/nota.txt.gz").outputStream()).use { it.write("hola".toByteArray()) }
        val inside = ok(reader, "files_archive_list", JSONObject().put("path", "Download/nota.txt.gz")).getJSONArray("items").getJSONObject(0)
        assertEquals("nota.txt", inside.getString("name")); assertFalse("the archive does not say", inside.has("size"))
        File(root, "Download/a.rar").writeText("Rar!")
        assertEquals("NOT_A_ZIP", code(reader, "files_archive_list", JSONObject().put("path", "Download/a.rar")))
    }

    @Test fun goodCalls() {
        assertEquals(2, ok(reader, "files_list").getInt("total"))
        assertEquals("Hola Filem", ok(reader, "files_read_text", JSONObject().put("path", "Download/informe.txt")).getString("text"))
        assertEquals("Download/informe.txt", ok(reader, "files_search", JSONObject().put("query", "INFORME")).getJSONArray("files")
            .getJSONObject(0).getString("path"))
        assertFalse(ok(reader, "files_search", JSONObject().put("query", "informe")).has("approximate"))
        val near = ok(reader, "files_search", JSONObject().put("query", "infrome"))
        assertTrue(near.getBoolean("approximate")); assertEquals("Download/informe.txt", near.getJSONArray("files").getJSONObject(0).getString("path"))
        File(root, "Download/fotos.zip").writeText("zip")
        assertEquals("zips", ok(reader, "files_search", JSONObject().put("category", "zips")).getJSONArray("files")
            .getJSONObject(0).getString("category"))
        assertEquals(2, ok(reader, "files_search", JSONObject().put("category", "received")).getJSONArray("files").length())
        val storage = ok(reader, "files_storage").getJSONObject("categories")
        assertEquals(1, storage.getJSONObject("zips").getInt("files"))
        assertEquals(2, storage.getJSONObject("downloads").getInt("files"))
        assertEquals("folder", ok(writer, "files_create_folder", JSONObject().put("path", "DCIM").put("name", "Viaje")).getString("kind"))
        ok(writer, "files_copy", JSONObject().put("paths", JSONArray().put("Download/informe.txt")).put("to", "DCIM/Viaje"))
        assertFalse(File(root, "DCIM/Viaje/informe.txt").exists())                           // since 1.0.1 copying asks too
        confirmLast()
        assertTrue(File(root, "DCIM/Viaje/informe.txt").exists())
        assertTrue(ok(writer, "files_trash", JSONObject().put("path", "Download/informe.txt")).getBoolean("asked"))
        assertTrue(File(root, "Download/informe.txt").exists()) // asking moved nothing
        confirmLast()
        assertFalse(File(root, "Download/informe.txt").exists())
        assertEquals(1, changes)                                                              // only the new folder was made by the AI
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
        // Without a signed session nothing runs, not even with the switch on (1.0.0 let the first ones through).
        assertEquals("NO_SESSION", ask("tool").getString("error"))
        val key = ByteArray(32) { 9 }
        val hub = com.zirakusa.familia.hub.HubIpc
        fun send(method: String, extras: android.os.Bundle) = hub.answer(method, extras, true, "com.zirakusa.gatewayhub", run = { com.zirakusa.filem.mcp.McpMode.local(it) })
        send("handshake", android.os.Bundle().apply { putString("key", com.zirakusa.familia.hub.HubSession.encode(key)) })
        assertEquals("BAD_NONCE", ask("tool").getString("error"))
        val request = """{"jsonrpc":"2.0","id":2,"method":"tools/list"}"""
        fun signed(n: Int, at: Long, sent: String = request) = android.os.Bundle().apply {
            val nonce = com.zirakusa.familia.hub.HubSession.encode(ByteArray(16) { n.toByte() })
            putString("request", sent); putString("nonce", nonce); putLong("at", at)
            putString("mac", com.zirakusa.familia.hub.HubSession.run { encode(hmac(key, request(nonce, at, request))) })
        }
        val now = System.currentTimeMillis()
        assertEquals(2, JSONObject(send("tool", signed(1, now)).getString("response")!!).getInt("id"))
        assertEquals("REPLAY", send("tool", signed(1, now)).getString("error"))
        assertEquals("STALE", send("tool", signed(2, now - 120_000)).getString("error"))
        assertEquals("BAD_MAC", send("tool", signed(3, now, sent = request.replace("list", "call"))).getString("error"))
        // Off, Arka can only ask: a notification, never the switch.
        hub.enable(false)
        assertEquals("NEEDS_PERSON", send("connect", android.os.Bundle()).getString("error")); assertFalse(hub.enabled)
        assertEquals("IPC_OFF", send("tool", signed(4, now)).getString("error"))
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
        assertEquals("Download", asked.last().args.getString("to"))
        assertTrue(File(root, "DCIM").exists())
        confirmLast()
        assertTrue(File(root, "Download/DCIM").isDirectory)
        ok(writer, "files_trash_empty")
        assertEquals(2, FileStore(root).trashed().size)
        confirmLast(); assertEquals(0, FileStore(root).trashed().size)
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
        assertTrue(back.getBoolean("needs_confirmation")); assertFalse(File(root, "Download/informe (1).txt").exists())
        confirmLast(); assertTrue(File(root, "Download/informe (1).txt").exists())
        assertEquals("nuevo", File(root, "Download/informe.txt").readText())
        assertEquals("NOT_FOUND", code(writer, "files_trash_restore", JSONObject().put("id", "nada")))
        assertEquals("BAD_ARGUMENT", code(writer, "files_trash_restore", JSONObject()))
        assertEquals("BAD_ARGUMENT", code(reader, "files_trash_list", JSONObject().put("limit", 0)))
    }

    @Test fun zipTools() {
        ok(writer, "files_compress", JSONObject().put("paths", JSONArray().put("Download")))
        assertFalse(File(root, "Download.zip").exists()); confirmLast(); assertTrue(File(root, "Download.zip").exists())
        val inside = ok(reader, "files_archive_list", JSONObject().put("path", "Download.zip"))
        assertEquals(2, inside.getInt("total"))
        assertTrue(inside.getJSONArray("items").getJSONObject(1).getBoolean("safe"))
        ok(writer, "files_extract", JSONObject().put("path", "Download.zip").put("to", "DCIM"))
        assertFalse(File(root, "DCIM/Download").exists()); confirmLast()
        assertEquals("Hola Filem", File(root, "DCIM/Download/Download/informe.txt").readText())
        ok(writer, "files_extract", JSONObject().put("path", "Download.zip").put("to", "DCIM")); confirmLast()
        assertTrue(File(root, "DCIM/Download (1)").isDirectory)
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

    /** Every tool that changes files only asks; only a new folder and a star act at once. Sharing and installing don't exist. */
    @Test fun onlyFoldersAndStarsActAtOnce() {
        val tools = com.zirakusa.filem.mcp.FileTools.tools
        assertEquals(setOf("files_create_folder", "files_favorite_set"), tools.filter { it.write }.map { it.name }.toSet() - com.zirakusa.filem.mcp.FileTools.ASKING)
        assertTrue(tools.none { Regex("share|install|open|delete|write|link").containsMatchIn(it.name) })
        fun tree() = root.walkTopDown().map { it.path + it.lastModified() + it.length() }.toList()
        val before = tree()
        ok(writer, "files_rename", JSONObject().put("path", "Download/informe.txt").put("new_name", "otro.txt"))
        assertEquals(before, tree())
        confirmLast(); assertEquals("Hola Filem", File(root, "Download/otro.txt").readText())
        assertEquals("ALREADY_EXISTS", code(writer, "files_rename", JSONObject().put("path", "DCIM").put("new_name", "Download")))
        assertEquals("ALREADY_EXISTS", code(writer, "files_create_folder", JSONObject().put("path", "").put("name", "DCIM")))
        assertEquals("BAD_NAME", code(writer, "files_create_folder", JSONObject().put("path", "DCIM").put("name", ".nomedia")))
        listOf("foto\u202Egpj.apk", "a\u200Bb", "a\nb").forEach { bad ->
            assertEquals("BAD_NAME", code(writer, "files_rename", JSONObject().put("path", "DCIM").put("new_name", bad)))
            assertEquals("BAD_NAME", code(writer, "files_create_folder", JSONObject().put("path", "DCIM").put("name", bad)))
            assertEquals("BAD_NAME", code(writer, "files_compress", JSONObject().put("paths", JSONArray().put("DCIM")).put("name", bad)))
        }
        assertEquals("INTO_ITSELF", code(writer, "files_copy", JSONObject().put("paths", JSONArray().put("Download")).put("to", "Download")))
        assertTrue(asked.isEmpty())
    }

    /** No path leaves the storage, reaches Filem's own folder or other apps' private ones: not «..», links, absolute, content:// nor odd spellings. */
    @Test fun hostilePathsAreRefusedEverywhere() {
        val outside = tmp.newFolder("private").also { File(it, "prefs.xml").writeText("secreto") }
        java.nio.file.Files.createSymbolicLink(File(root, "DCIM/enlace").toPath(), outside.toPath())
        java.nio.file.Files.createSymbolicLink(File(root, "DCIM/uno.txt").toPath(), File(outside, "prefs.xml").toPath())
        File(root, ".filem/trash").mkdirs(); File(root, ".filem/trash.json").writeText("[]")
        java.nio.file.Files.createSymbolicLink(File(root, "DCIM/papelera").toPath(), File(root, ".filem").toPath())
        File(root, "Android/data/otra.app").mkdirs(); File(root, "Android/data/otra.app/clave.txt").writeText("secreto"); File(root, "Android/media").mkdirs()
        val bad = listOf("../private/prefs.xml", "DCIM/../../private/prefs.xml", "DCIM/enlace/prefs.xml", "DCIM/enlace", "DCIM/uno.txt", "DCIM/papelera/trash.json", "/etc/passwd",
            outside.path + "/prefs.xml", "/data/data/com.zirakusa.filem/files/asks.json", "content://com.zirakusa.filem.files/storage/x", "file:///etc/passwd", "DCIM\\..\\x", "a\u0000b",
            ".filem", ".filem/trash.json", ".FILEM/trash.json", "./.Filem/trash.json", ".fi\u200Blem/trash.json", ".\uFF46ilem", "Android/data/otra.app/clave.txt", "android/DATA/otra.app/clave.txt",
            "Android/da\u200Dta/otra.app/clave.txt", "Android/obb", "..")
        bad.forEach { p ->
            val one = JSONObject().put("path", p); fun many() = JSONObject().put("paths", JSONArray().put(p))
            assertEquals(p, "BAD_PATH", code(reader, "files_read_text", one)); assertEquals(p, "BAD_PATH", code(reader, "files_info", one)); assertEquals(p, "BAD_PATH", code(reader, "files_list", one))
            assertEquals(p, "BAD_PATH", code(reader, "files_archive_list", one)); assertEquals(p, "BAD_PATH", code(reader, "files_search", JSONObject().put("query", "a").put("under", p)))
            assertEquals(p, "BAD_PATH", code(writer, "files_trash", one)); assertEquals(p, "BAD_PATH", code(writer, "files_extract", one)); assertEquals(p, "BAD_PATH", code(writer, "files_compress", many()))
            assertEquals(p, "BAD_PATH", code(writer, "files_rename", JSONObject().put("path", p).put("new_name", "x"))); assertEquals(p, "BAD_PATH", code(writer, "files_favorite_set", JSONObject().put("path", p).put("starred", true)))
            assertEquals(p, "BAD_PATH", code(writer, "files_copy", many().put("to", "DCIM"))); assertEquals(p, "BAD_PATH", code(writer, "files_move", many().put("to", "DCIM")))
            assertEquals(p, "BAD_PATH", code(writer, "files_copy", JSONObject().put("paths", JSONArray().put("Download/informe.txt")).put("to", p)))
            assertEquals(p, "BAD_PATH", code(writer, "files_create_folder", JSONObject().put("path", p).put("name", "x")))
        }
        listOf("Android", "ANDROID", "Andr\u200Boid").forEach { p ->
            File(root, p).mkdirs(); val many = JSONObject().put("paths", JSONArray().put(p))
            listOf("files_copy", "files_move").forEach { t -> assertEquals("BAD_PATH", code(writer, t, JSONObject(many.toString()).put("to", "Download"))) }
            assertEquals("BAD_PATH", code(writer, "files_compress", many)); assertEquals("BAD_PATH", code(writer, "files_trash", many))
            assertEquals("BAD_PATH", code(writer, "files_rename", JSONObject().put("path", p).put("new_name", "x")))
        }
        // Lists don't follow links nor show what is private, and a copy of the folder doesn't take what a link leads to.
        assertEquals(0, ok(reader, "files_list", JSONObject().put("path", "DCIM")).getInt("total"))
        assertEquals(1, ok(reader, "files_list", JSONObject().put("path", "Android")).getInt("total"))
        listOf("prefs", "clave").forEach { assertEquals(0, ok(reader, "files_search", JSONObject().put("query", it)).getJSONArray("files").length()) }
        ok(writer, "files_copy", JSONObject().put("paths", JSONArray().put("DCIM")).put("to", "Download")); confirmLast()
        ok(writer, "files_compress", JSONObject().put("paths", JSONArray().put("DCIM"))); confirmLast()
        assertEquals(0, File(root, "Download/DCIM").list()!!.size)
        assertEquals(1, ok(reader, "files_archive_list", JSONObject().put("path", "DCIM.zip")).getInt("total"))
        ok(writer, "files_trash", JSONObject().put("path", "DCIM")); confirmLast()
        ok(writer, "files_trash_empty"); confirmLast()
        assertEquals("secreto", File(outside, "prefs.xml").readText())                         // emptying the trash never goes through a link
    }

    /** The trash's list is on the shared storage: one written by another app deletes and restores nothing outside the trash. */
    @Test fun aForgedTrashListDoesNothing() {
        val victim = File(root, "DCIM/foto.jpg").apply { writeText("x") }
        File(root, ".filem/trash").mkdirs()
        fun forge(id: String, original: String) = File(root, ".filem/trash.json").writeText(JSONArray().put(JSONObject().put("id", id).put("name", "n").put("original", original).put("deletedAt", 1L)).toString())
        listOf("../../DCIM", "../../../storage/DCIM", "", ".", "..").forEach { id ->
            forge(id, "Download/n"); assertEquals(0, ok(reader, "files_trash_list").getInt("total")); assertEquals("NOT_FOUND", code(writer, "files_trash_restore", JSONObject().put("id", id)))
            assertEquals(0, FileStore(root).emptyTrash()); FileStore(root).deleteForever(id); assertTrue(id, victim.exists())
        }
    }

    @Test fun textsGoOutWithoutTheirCodes() {
        fun read(name: String, text: String): JSONObject { File(root, "Download/$name").writeText(text); return ok(reader, "files_read_text", JSONObject().put("path", "Download/$name")) }
        val out = read("notas.txt", "Compra 2 panes\nMi clave es 482913\nTarjeta 4111 1111 1111 1111\nLlega a las 15:30")
        listOf("482913", "4111").forEach { assertFalse(it, out.getString("text").contains(it)) }
        assertTrue(out.getBoolean("hidden")); assertTrue(out.getString("text").contains("Compra 2 panes")); assertTrue(out.getString("text").contains("15:30"))
        assertFalse(read("claves.txt", "correo 739164\nbanco 205817").getString("text").contains(Regex("739164|205817")))
        assertFalse(read("lista.txt", "Pan, leche y 12 huevos").getBoolean("hidden"))
        // Two equal files don't tell what is inside: a hash of six digits could be tried until it matches.
        File(root, "DCIM/copia.txt").writeText("Pan, leche y 12 huevos")
        assertFalse(ok(reader, "files_duplicates").getJSONArray("groups").getJSONObject(0).has("sha256"))
        // The biggest text allowed doesn't hang the answer.
        val start = System.nanoTime(); read("grande.txt", "código 4829 y ".repeat(17_000)); assertTrue((System.nanoTime() - start) / 1_000_000 < 10_000)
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
