package com.zirakusa.filem.mcp

import com.zirakusa.filem.data.Archives
import com.zirakusa.filem.data.Cleanup
import com.zirakusa.filem.data.CleanupRules
import com.zirakusa.filem.data.FileFailure
import com.zirakusa.filem.data.FileRules
import com.zirakusa.filem.data.FileStore
import com.zirakusa.filem.data.TrashEntry
import com.zirakusa.filem.mcp.FileTools.LIMIT
import com.zirakusa.filem.mcp.FileTools.PATH
import com.zirakusa.filem.mcp.FileTools.PATH_MAX
import com.zirakusa.filem.mcp.FileTools.Tool
import com.zirakusa.filem.mcp.FileTools.int
import com.zirakusa.filem.mcp.FileTools.json
import com.zirakusa.filem.mcp.FileTools.limit
import com.zirakusa.filem.mcp.FileTools.paths
import com.zirakusa.filem.mcp.FileTools.schema
import com.zirakusa.filem.mcp.FileTools.str
import com.zirakusa.filem.mcp.FileTools.strings
import com.zirakusa.filem.mcp.FileTools.text
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/**
 * Filem 1.0's tools: ZIP, «Liberar espacio», the trash and «Favoritos», plus the asking side of files_trash and
 * files_move. Everything that trashes, moves or empties the trash only asks ([Phone.ask]); [confirmed] does it after
 * the person's tap. The lists only read: an AI that wants to free space sends files to the trash with files_trash.
 */
object MoreTools {
    private val ID = "id" to str("The trash entry id (from files_trash_list).")

    val tools: List<Tool> by lazy { listOf(
        Tool("files_trash_list", "What is in Filem's trash: id, name, where it was, when it was deleted and the days left " +
            "(30 in all). Optional «query» finds by name.", false, schema("query" to str("Words of the name."), LIMIT)),
        Tool("files_trash_restore", "Put a trashed item back where it was. If that name is taken now, it comes back as " +
            "'name (1)': nothing is ever replaced.", true, schema(ID, required = listOf("id"))),
        Tool("files_trash_empty", "Ask the person to empty Filem's trash for good. Nothing is deleted until they tap " +
            "«Confirmar» in the notification on the phone.", true, schema()),
        Tool("files_compress", "Compress files and folders into a new .zip (next to the first one, or in «to»). Never " +
            "overwrites: a taken name gets ' (1)'.", true, schema("paths" to strings("What to compress (up to 50)."),
            "name" to str("Name of the .zip (optional)."), "to" to str("Folder for the .zip (optional)."), required = listOf("paths"))),
        Tool("files_extract", "Extract a .zip into a new folder named after it (next to it, or inside «to»). Never " +
            "overwrites; entries that would leave the folder, bombs and encrypted ZIPs are refused.", true,
            schema(PATH, "to" to str("Folder where the new folder goes (optional)."), required = listOf("path"))),
        Tool("files_archive_list", "The entries inside a .zip without extracting it: name, folder or file, size and " +
            "compressed size. «safe» false marks an entry Filem would refuse to extract.", false,
            schema(PATH, LIMIT, FileTools.OFFSET, required = listOf("path"))),
        Tool("files_large", "Files of at least «min_mb» MB (default 50), biggest first, with their total. Read only: " +
            "to free space, files_trash (the person confirms).", false, schema("min_mb" to int("1–100000 MB (default 50)."), LIMIT)),
        Tool("files_old", "Photos, videos, audio, documents and APKs not changed in «days» days (default 45), oldest " +
            "first, with their total. Read only.", false, schema("days" to int("1–3650 days (default 45)."), LIMIT)),
        Tool("files_duplicates", "Groups of files with exactly the same content (same size and SHA-256). Read only; " +
            "keep at least one copy of each group.", false, schema("under" to str("Only inside this folder (default: everywhere)."), LIMIT)),
        Tool("files_favorites", "The files and folders the person starred in «Favoritos».", false, schema()),
        Tool("files_favorite_set", "Star («starred» true) or unstar a file or folder in «Favoritos».", true,
            schema(PATH, "starred" to JSONObject().put("type", "boolean").put("description", "true to star, false to unstar."),
                required = listOf("path", "starred"))),
    ) }

    fun call(name: String, args: JSONObject, store: FileStore, phone: Phone): JSONObject = when (name) {
        "files_trash" -> {
            val one = text(args, "path", PATH_MAX)
            if ((one == null) == !args.has("paths")) throw FileFailure("BAD_ARGUMENT", "Give «path» or «paths», not both.")
            val list = one?.let { listOf(it) } ?: paths(args)
            val items = list.map { store.info(it) }
            if (items.any { it.path.isEmpty() }) throw FileFailure("BAD_PATH", "The storage itself cannot be deleted.")
            ask(phone, "files_trash", JSONObject().put("paths", JSONArray(items.map { it.path })), items.map { it.path }, null)
        }
        "files_move" -> {
            val list = paths(args); val to = text(args, "to", PATH_MAX, required = true)!!
            val dest = store.info(to)
            if (!dest.isDir) throw FileFailure("NOT_A_FOLDER", "«$to» is a file.")
            val items = list.map { store.info(it) }
            if (items.any { it.isDir && FileRules.isInside(dest.path, it.path) }) throw FileFailure("INTO_ITSELF", "A folder cannot go inside itself.")
            ask(phone, "files_move", JSONObject().put("paths", JSONArray(items.map { it.path })).put("to", dest.path),
                items.map { it.path }, "/" + dest.path)
        }
        "files_trash_empty" -> {
            val all = store.trashed()
            if (all.isEmpty()) JSONObject().put("asked", false).put("emptied", 0)
            else ask(phone, "files_trash_empty", JSONObject(), all.map { it.original }, null)
        }
        "files_trash_list" -> {
            val q = text(args, "query", FileTools.QUERY_MAX).orEmpty()
            val found = store.trashed().filter { q.isBlank() || FileRules.matches(it.name, q) }.sortedByDescending { it.deletedAt }
            JSONObject().put("total", found.size).put("items", JSONArray(found.take(limit(args)).map { trash(it, store) }))
        }
        "files_trash_restore" -> {
            val id = text(args, "id", 64, required = true)!!
            val entry = store.trashed().firstOrNull { it.id == id }
            val back = store.restore(id)
            json(back).put("renamed", entry != null && back.name != entry.name)
        }
        "files_compress" -> json(Archives(store).compress(paths(args), text(args, "name", 255), text(args, "to", PATH_MAX)))
        "files_extract" -> json(Archives(store).extract(text(args, "path", PATH_MAX, required = true)!!, text(args, "to", PATH_MAX)))
        "files_archive_list" -> {
            val entries = Archives(store).list(text(args, "path", PATH_MAX, required = true)!!)
            val offset = FileTools.offset(args)
            JSONObject().put("total", entries.size).put("items", JSONArray(entries.drop(offset).take(limit(args)).map {
                JSONObject().put("name", it.name).put("kind", if (it.isDir) "folder" else "file").put("size", it.size)
                    .put("compressed", it.compressed).put("safe", it.safe)
            }))
        }
        "files_large" -> {
            val mb = number(args, "min_mb", 1..100_000, CleanupRules.LARGE_DEFAULT_MB)
            files(Cleanup(store).large(CleanupRules.mb(mb)), args).put("minMb", mb)
        }
        "files_old" -> {
            val days = number(args, "days", 1..3650, CleanupRules.OLD_DEFAULT_DAYS)
            files(Cleanup(store).old(days), args).put("days", days)
        }
        "files_duplicates" -> {
            val under = text(args, "under", PATH_MAX).orEmpty()
            val groups = Cleanup(store).duplicates().filter { g -> under.isEmpty() || g.files.any { FileRules.isInside(it.path, under) } }
            JSONObject().put("groups", JSONArray(groups.take(limit(args)).map { g ->
                JSONObject().put("size", g.size).put("sha256", g.hash).put("wastedBytes", g.wasted).put("files", JSONArray(g.files.map(::json)))
            })).put("wastedBytes", groups.sumOf { it.wasted }).put("note", "Keep at least one copy of each group.")
        }
        "files_favorites" -> JSONObject().put("items", JSONArray(phone.favorites().sorted().mapNotNull { p ->
            runCatching { json(store.info(p)) }.getOrNull()
        }))
        "files_favorite_set" -> {
            val item = store.info(text(args, "path", PATH_MAX, required = true)!!)
            val on = args.opt("starred") as? Boolean ?: throw FileFailure("BAD_ARGUMENT", "«starred» must be true or false.")
            phone.setFavorite(item.path, on)
            json(item).put("starred", on)
        }
        else -> throw FileFailure("UNKNOWN_TOOL", "No tool called «$name».")
    }

    /** After the person tapped «Confirmar»: does what [c] asked, with every check again (things may have changed). */
    fun confirmed(c: Confirm, store: FileStore): JSONObject {
        val list = c.args.optJSONArray("paths")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
        return when (c.tool) {
            "files_trash" -> JSONObject().put("trashed", JSONArray(store.trashAll(list).map { it.original }))
            "files_move" -> JSONObject().put("files", JSONArray(store.transfer(list, c.args.getString("to"), move = true).map(::json)))
            "files_trash_empty" -> JSONObject().put("emptied", store.emptyTrash())
            else -> throw FileFailure("UNKNOWN_TOOL", "No tool called «${c.tool}».")
        }
    }

    private fun ask(phone: Phone, tool: String, args: JSONObject, names: List<String>, target: String?): JSONObject {
        val c = Confirm(Confirm.id(), tool, args, names, target, System.currentTimeMillis())
        if (!phone.ask(c)) throw FileFailure("CANNOT_ASK", "Filem cannot show notifications, so it cannot ask the person: " +
            "they can do it in Filem on the phone, or allow Filem's notifications.")
        return JSONObject().put("asked", true).put("done", false).put("items", names.size)
            .put("note", "Filem asked on the phone; it happens only if the person taps «Confirmar» (within 15 minutes).")
    }

    private fun trash(e: TrashEntry, store: FileStore) = JSONObject().put("id", e.id).put("name", e.name).put("original", e.original)
        .put("kind", if (e.isDir) "folder" else "file").put("deleted", Instant.ofEpochMilli(e.deletedAt).toString())
        .put("daysLeft", store.daysLeft(e)).apply { if (!e.isDir) put("size", e.size) }

    private fun files(items: List<com.zirakusa.filem.data.FileItem>, args: JSONObject) = JSONObject().put("total", items.size)
        .put("totalBytes", CleanupRules.total(items)).put("files", JSONArray(items.take(limit(args)).map(::json)))

    private fun number(args: JSONObject, key: String, range: IntRange, default: Int): Int = if (!args.has(key)) default
        else (args.opt(key) as? Int)?.takeIf { it in range } ?: throw FileFailure("BAD_ARGUMENT", "«$key» must be ${range.first}–${range.last}.")
}
