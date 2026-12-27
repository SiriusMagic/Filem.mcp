package com.zirakusa.filem.mcp

import com.zirakusa.filem.data.Archives
import com.zirakusa.filem.data.Cleanup
import com.zirakusa.filem.data.CleanupRules
import com.zirakusa.filem.data.FileFailure
import com.zirakusa.filem.data.FileRules
import com.zirakusa.filem.data.FileStore
import com.zirakusa.filem.data.TrashEntry
import com.zirakusa.filem.data.ZipRules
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
 * files_move. Everything that changes files only asks ([Phone.ask]); [AskLook.run] does it after the person's tap in Filem. The lists only read: an AI that wants to free space sends files to the trash with files_trash.
 */
object MoreTools {
    private val ID = "id" to str("The trash entry id (from files_trash_list).")

    val tools: List<Tool> by lazy { listOf(
        Tool("files_trash_list", "What is in Filem's trash: id, name, where it was, when it was deleted and the days left " +
            "(30 in all). Optional «query» finds by name.", false, schema("query" to str("Words of the name."), LIMIT)),
        Tool("files_trash_restore", "Ask the person to put a trashed item back where it was. If that name is taken now, it comes back as " +
            "'name (1)'. " + FileTools.ONLY_ASKS, true, schema(ID, required = listOf("id"))),
        Tool("files_trash_empty", "Ask the person to empty Filem's trash for good. " + FileTools.ONLY_ASKS, true, schema()),
        Tool("files_compress", "Ask the person to compress files and folders into a new .zip (next to the first one, or in «to»). Never " +
            "overwrites: a taken name gets ' (1)'. " + FileTools.ONLY_ASKS, true, schema("paths" to strings("What to compress (up to 50)."),
            "name" to str("Name of the .zip (optional)."), "to" to str("Folder for the .zip (optional)."), required = listOf("paths"))),
        Tool("files_extract", "Ask the person to extract an archive (.zip, .7z, .tar, .tar.gz/.bz2/.xz/.zst or a single .gz/.bz2/.xz/.zst; not .rar) into a new folder named after it (next to it, or inside «to»). Never " +
            "overwrites; entries that would leave the folder, bombs and archives with a password are refused. " + FileTools.ONLY_ASKS, true,
            schema(PATH, "to" to str("Folder where the new folder goes (optional)."), required = listOf("path"))),
        Tool("files_archive_list", "The entries inside a .zip, .7z or .tar (also .gz, .bz2, .xz, .zst) without extracting it: name, folder or file, size and " +
            "compressed size (absent when the archive does not say). «safe» false marks an entry Filem would refuse to extract.", false,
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
            ask(phone, name, askAbout(items(one?.let { listOf(it) } ?: paths(args), store)))
        }
        "files_move", "files_copy" -> {
            val items = items(paths(args), store)
            val dest = folder(text(args, "to", PATH_MAX, required = true)!!, store)
            if (items.any { FileRules.isInside(dest.lowercase(), it.lowercase()) }) throw FileFailure("INTO_ITSELF", "A folder cannot go inside itself.")
            ask(phone, name, askAbout(items, "to" to dest))
        }
        "files_rename" -> {
            val items = items(listOf(text(args, "path", PATH_MAX, required = true)!!), store)
            val new = FileTools.newName(args, "new_name")!!
            if (store.exists(FileRules.join(FileRules.parent(items.single()), new))) throw FileFailure("ALREADY_EXISTS", "«$new» already exists here.")
            ask(phone, name, askAbout(items, "new_name" to new))
        }
        "files_compress" -> {
            val items = items(paths(args), store)
            val dest = folder(text(args, "to", PATH_MAX) ?: FileRules.parent(items.first()), store)
            val wanted = (FileTools.newName(args, "name", required = false) ?: ZipRules.proposedName(items.map { it.substringAfterLast('/') })).let { if (ZipRules.isZip(it)) it else "$it.zip" }
            ask(phone, name, askAbout(items, "to" to dest, "name" to wanted))
        }
        "files_extract" -> {
            val items = items(listOf(text(args, "path", PATH_MAX, required = true)!!), store)
            val dest = folder(text(args, "to", PATH_MAX) ?: FileRules.parent(items.single()), store)
            Archives(store).list(items.single()).firstOrNull { !it.safe }?.let { throw FileFailure("UNSAFE_ENTRY", "«${FileRules.plain(it.name).take(80)}» would leave the folder.") }
            ask(phone, name, askAbout(items, "to" to dest))
        }
        "files_trash_restore" -> {
            val id = text(args, "id", 64, required = true)!!
            val entry = store.trashed().firstOrNull { it.id == id } ?: throw FileFailure("NOT_FOUND", "Nothing in the trash with id $id.")
            ask(phone, name, JSONObject().put("id", id), listOf(entry.original))
        }
        "files_trash_empty" -> {
            val all = store.trashed()
            if (all.isEmpty()) JSONObject().put("asked", false).put("emptied", 0) else ask(phone, name, JSONObject(), all.map { it.original })
        }
        "files_trash_list" -> {
            val q = text(args, "query", FileTools.QUERY_MAX).orEmpty()
            val found = store.trashed().filter { q.isBlank() || FileRules.matches(it.name, q) }.sortedByDescending { it.deletedAt }
            JSONObject().put("total", found.size).put("items", JSONArray(found.take(limit(args)).map { trash(it, store) }))
        }
        "files_archive_list" -> {
            val entries = Archives(store).list(text(args, "path", PATH_MAX, required = true)!!)
            val offset = FileTools.offset(args)
            JSONObject().put("total", entries.size).put("items", JSONArray(entries.drop(offset).take(limit(args)).map {
                JSONObject().put("name", it.name).put("kind", if (it.isDir) "folder" else "file").put("size", it.size.takeIf { n -> n >= 0 })
                    .put("compressed", it.compressed.takeIf { n -> n >= 0 }).put("safe", it.safe)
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
                JSONObject().put("size", g.size).put("wastedBytes", g.wasted).put("files", JSONArray(g.files.map(::json)))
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

    /** The checked paths of [list]: everything exists, and none is the whole storage nor holds what is private. */
    private fun items(list: List<String>, store: FileStore) = list.map { store.info(it).path }.distinct().also {
        if (it.any(String::isEmpty)) throw FileFailure("BAD_PATH", "The storage itself cannot be used here.")
        // «Android» whole would take the other apps' private folders along, to where they can be read.
        if ((it + list.mapNotNull(FileRules::cleanPath)).any { p -> FileRules.isPrivate("$p/data") }) throw FileFailure("BAD_PATH", "The «Android» folder cannot be used here.")
    }
    private fun folder(path: String, store: FileStore) = store.info(path).also { if (!it.isDir) throw FileFailure("NOT_A_FOLDER", "«$path» is a file.") }.path

    private fun ask(phone: Phone, tool: String, args: JSONObject, names: List<String>? = null): JSONObject {
        val c = Confirm(Confirm.id(), tool, args, emptyList(), System.currentTimeMillis()).let { it.copy(names = names ?: it.paths) }
        if (!phone.ask(c)) throw FileFailure("CANNOT_ASK", "Filem cannot show notifications, so it cannot ask the person: " +
            "they can do it in Filem on the phone, or allow Filem's notifications.")
        return JSONObject().put("asked", true).put("done", false).put("needs_confirmation", true).put("items", c.names.size)
            .put("note", "Not done yet: it happens only if the person opens the notification, reads it in Filem and taps «Confirmar» (within 15 minutes).")
    }

    private fun trash(e: TrashEntry, store: FileStore) = JSONObject().put("id", e.id).put("name", e.name).put("original", e.original)
        .put("kind", if (e.isDir) "folder" else "file").put("deleted", Instant.ofEpochMilli(e.deletedAt).toString())
        .put("daysLeft", store.daysLeft(e)).apply { if (!e.isDir) put("size", e.size) }

    private fun files(items: List<com.zirakusa.filem.data.FileItem>, args: JSONObject) = JSONObject().put("total", items.size)
        .put("totalBytes", CleanupRules.total(items)).put("files", JSONArray(items.take(limit(args)).map(::json)))

    private fun number(args: JSONObject, key: String, range: IntRange, default: Int): Int = if (!args.has(key)) default
        else (args.opt(key) as? Int)?.takeIf { it in range } ?: throw FileFailure("BAD_ARGUMENT", "«$key» must be ${range.first}–${range.last}.")
}
