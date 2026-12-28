package com.zirakusa.filem.mcp

import com.zirakusa.filem.data.Category
import com.zirakusa.filem.data.FileFailure
import com.zirakusa.filem.data.FileItem
import com.zirakusa.filem.data.FileRules
import com.zirakusa.filem.data.FileStore
import com.zirakusa.filem.data.Secrets
import com.zirakusa.filem.data.Sort
import com.zirakusa.filem.data.SortBy
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/**
 * Filem's MCP tools. READ tokens list, search, describe and read small text files; WRITE tokens also create folders
 * and star; everything else that changes files ([ASKING]) only asks, and the person does it inside Filem. Every path goes through FileStore, which keeps
 * it inside the storage and away from Filem's own folder. Arguments are checked one by one; nothing runs as code.
 */
object FileTools {
    class Tool(val name: String, val description: String, val write: Boolean, val schema: JSONObject)

    const val PATH_MAX = 1000
    const val QUERY_MAX = 200
    const val TEXT_MAX = 256 * 1024
    const val BATCH_MAX = 50

    internal fun schema(vararg props: Pair<String, JSONObject>, required: List<String> = emptyList()) = JSONObject()
        .put("type", "object").put("properties", JSONObject().apply { props.forEach { (k, v) -> put(k, v) } })
        .put("required", JSONArray(required)).put("additionalProperties", false)
    internal fun str(d: String) = JSONObject().put("type", "string").put("description", d)
    internal fun int(d: String) = JSONObject().put("type", "integer").put("description", d)
    internal fun strings(d: String) = JSONObject().put("type", "array").put("items", JSONObject().put("type", "string")).put("description", d)

    internal val PATH = "path" to str("Path relative to the storage root, e.g. 'Download/a.pdf'. '' is the root.")
    internal val LIMIT = "limit" to int("How many, 1–200 (default 50).")
    internal val OFFSET = "offset" to int("Skip this many (default 0), to page.")
    private val CATEGORY = "category" to str("One of: " + Category.entries.joinToString { it.key } + ".")

    /** Lazy: [MoreTools] reads this object's helpers while it is built, so neither may need the other's list first. */
    val tools: List<Tool> by lazy { listOf(
        Tool("files_list", "List a folder: folders first, then files. sort: name, date, size or type; descending true/false.", false,
            schema(PATH, "sort" to str("name, date, size or type (default name)."),
                "descending" to JSONObject().put("type", "boolean").put("description", "Reverse the order."), LIMIT, OFFSET)),
        Tool("files_search", "Find files whose name has every word of the query (no case, no accents), newest first. When nothing has them, " +
            "names one typing mistake away, with approximate: true. " +
            "Optional category and folder to search under; with category «received», «source» keeps only whatsapp, telegram, " +
            "bluetooth or downloads.", false,
            schema("query" to str("Words of the name; may be empty when a category is given."), CATEGORY,
                "under" to str("Only inside this folder (default: everywhere)."), LIMIT,
                "source" to str("Only with category received: " + FileRules.RECEIVED_SOURCES.joinToString() + "."))),
        Tool("files_info", "Describe one file or folder: name, kind, size, items inside, date and category.", false, schema(PATH, required = listOf("path"))),
        Tool("files_recent", "The newest files of the phone.", false, schema(LIMIT)),
        Tool("files_storage", "Free, used and total space; the size and count of each category; «otherBytes» (apps, system " +
            "and files of no known type: used minus the typed categories) and the trash.", false, schema()),
        Tool("files_read_text", "Read a text file of up to 256 KB (UTF-8). Codes, passwords, cards and accounts in it come as •••••• and then «hidden» is true.", false, schema(PATH, required = listOf("path"))),
        Tool("files_create_folder", "Create a folder named «name» inside «path».", true,
            schema(PATH, "name" to str("New folder name."), required = listOf("path", "name"))),
        Tool("files_rename", "Ask the person to rename a file or folder (same place). " + ONLY_ASKS, true,
            schema(PATH, "new_name" to str("The new name."), required = listOf("path", "new_name"))),
        Tool("files_copy", "Ask the person to copy files or folders into folder «to» (a taken name gets ' (1)'). " + ONLY_ASKS, true,
            schema("paths" to strings("What to copy (up to 50)."), "to" to str("Destination folder."), required = listOf("paths", "to"))),
        Tool("files_move", "Ask the person to move files or folders into folder «to» (a taken name gets ' (1)'). " + ONLY_ASKS, true,
            schema("paths" to strings("What to move (up to 50)."), "to" to str("Destination folder."), required = listOf("paths", "to"))),
        Tool("files_trash", "Ask the person to send one file or folder («path») or several («paths», up to 50) to Filem's trash " +
            "(restorable for 30 days). " + ONLY_ASKS, true,
            schema(PATH, "paths" to strings("Several paths at once (up to 50)."))),
    ) + MoreTools.tools }

    internal const val ONLY_ASKS = "Nothing changes until they read it in Filem and tap «Confirmar» there (needs_confirmation). A few at a time (TOO_MANY)."

    /** Tools that only ask: the person confirms in Filem and [AskLook.run] then does it. */
    val ASKING = setOf("files_trash", "files_move", "files_trash_empty", "files_rename", "files_copy", "files_compress", "files_extract", "files_trash_restore")
    /** The ones that take something away from where it is. */
    val DESTRUCTIVE = setOf("files_trash", "files_move", "files_trash_empty")

    fun available(access: Access) = tools.filter { access == Access.WRITE || !it.write }

    fun call(name: String, args: JSONObject, access: Access, store: FileStore, phone: Phone = Phone.None): JSONObject {
        val tool = tools.firstOrNull { it.name == name } ?: throw FileFailure("UNKNOWN_TOOL", "No tool called «$name».")
        if (tool.write && access != Access.WRITE) throw FileFailure("READ_ONLY", "This token is read-only.")
        val allowed = tool.schema.getJSONObject("properties").keys().asSequence().toSet()
        args.keys().forEach { if (it !in allowed) throw FileFailure("BAD_ARGUMENT", "Unknown argument «$it».") }
        return when (name) {
            "files_list" -> {
                val by = text(args, "sort", 10)?.let { key -> SortBy.entries.firstOrNull { it.key == key }
                    ?: throw FileFailure("BAD_ARGUMENT", "«sort» must be name, date, size or type.") } ?: SortBy.NAME
                val desc = if (args.has("descending")) args.opt("descending") as? Boolean
                    ?: throw FileFailure("BAD_ARGUMENT", "«descending» must be true or false.") else false
                page(store.list(text(args, "path", PATH_MAX).orEmpty(), Sort(by, desc)), args)
            }
            "files_search" -> {
                val query = text(args, "query", QUERY_MAX).orEmpty()
                val category = text(args, "category", 20)?.let { Category.from(it) ?: throw FileFailure("BAD_ARGUMENT", "Unknown category «$it».") }
                if (query.isBlank() && category == null) throw FileFailure("BAD_ARGUMENT", "Give a query or a category.")
                val limit = limit(args)
                val source = text(args, "source", 20)?.also {
                    if (category != Category.RECEIVED || it !in FileRules.RECEIVED_SOURCES)
                        throw FileFailure("BAD_ARGUMENT", "«source» goes with category received: " + FileRules.RECEIVED_SOURCES.joinToString() + ".")
                }
                val (found, near) = store.find(query, category, text(args, "under", PATH_MAX).orEmpty(), if (source == null) limit else 2000)
                JSONObject().put("files", JSONArray(found.filter { source == null || FileRules.receivedSource(it.path) == source }.take(limit).map(::json)))
                    .apply { if (near) put("approximate", true) }
            }
            "files_info" -> json(store.info(text(args, "path", PATH_MAX, required = true)!!))
            "files_recent" -> JSONObject().put("files", JSONArray(store.recent(limit(args)).map(::json)))
            "files_storage" -> {
                val (free, total) = store.space()
                val cats = store.categories()
                val typed = cats.filterKeys { !it.isPlace }.values.sumOf { it.first }
                JSONObject().put("freeBytes", free).put("totalBytes", total).put("usedBytes", total - free)
                    .put("otherBytes", maxOf(0, total - free - typed)).put("trashBytes", store.trashSize())
                    .put("categories", JSONObject().apply {
                        cats.forEach { (c, v) -> put(c.key, JSONObject().put("bytes", v.first).put("files", v.second)) }
                    })
            }
            "files_read_text" -> {
                val path = text(args, "path", PATH_MAX, required = true)!!
                val text = store.readText(path, TEXT_MAX)
                // «claves.txt»: the name says what its lines are.
                val out = Secrets.mask(text, Secrets.level(path.substringAfterLast('/')))
                JSONObject().put("path", path).put("text", out).put("hidden", out != text)
            }
            "files_create_folder" -> {
                val name = newName(args, "name")!!
                // A folder called «.nomedia» would hide the photos next to it.
                if (FileRules.hiddenName(name)) throw FileFailure("BAD_NAME", "A new folder can't be hidden.")
                json(store.createFolder(text(args, "path", PATH_MAX, required = true)!!, name))
            }
            else -> MoreTools.call(name, args, store, phone)
        }
    }

    /** A name for something new: valid, and without characters that would hide what it says. */
    internal fun newName(args: JSONObject, key: String, required: Boolean = true): String? = text(args, key, 255, required)?.also { name ->
        val why = FileRules.nameProblem(name) ?: if (FileRules.hides(name)) "HIDDEN_CHARACTERS" else return@also
        throw FileFailure("BAD_NAME", "The name «${FileRules.plain(name).take(40)}» is not valid ($why).")
    }

    fun json(item: FileItem): JSONObject = JSONObject().put("path", item.path).put("name", item.name)
        .put("kind", if (item.isDir) "folder" else "file").put("modified", Instant.ofEpochMilli(item.modified).toString()).apply {
            if (item.isDir) put("items", item.children) else { put("size", item.size); item.category?.let { put("category", it.key) } }
        }

    private fun page(items: List<FileItem>, args: JSONObject): JSONObject {
        val offset = offset(args)
        val limit = limit(args)
        return JSONObject().put("total", items.size).put("items", JSONArray(items.drop(offset).take(limit).map(::json)))
    }

    internal fun offset(args: JSONObject): Int = if (args.has("offset")) (args.opt("offset") as? Int)?.takeIf { it >= 0 }
        ?: throw FileFailure("BAD_ARGUMENT", "«offset» must be 0 or more.") else 0

    internal fun limit(args: JSONObject): Int = if (args.has("limit")) (args.opt("limit") as? Int)?.takeIf { it in 1..200 }
        ?: throw FileFailure("BAD_ARGUMENT", "«limit» must be 1–200.") else 50

    internal fun paths(args: JSONObject): List<String> {
        val array = args.opt("paths") as? JSONArray ?: throw FileFailure("BAD_ARGUMENT", "«paths» must be a list of paths.")
        if (array.length() !in 1..BATCH_MAX) throw FileFailure("BAD_ARGUMENT", "«paths» needs 1–$BATCH_MAX paths.")
        return (0 until array.length()).map { (array.opt(it) as? String)?.takeIf { p -> p.length <= PATH_MAX }
            ?: throw FileFailure("BAD_ARGUMENT", "Every path must be text.") }
    }

    internal fun text(args: JSONObject, key: String, max: Int, required: Boolean = false): String? {
        if (!args.has(key) || args.isNull(key)) { if (required) throw FileFailure("BAD_ARGUMENT", "«$key» is required."); return null }
        val v = args.get(key) as? String ?: throw FileFailure("BAD_ARGUMENT", "«$key» must be text.")
        if (v.length > max) throw FileFailure("TOO_LONG", "«$key» passes $max characters.")
        return v
    }
}
