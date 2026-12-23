package com.zirakusa.filem.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest

/** An expected failure the screens and the AI can read (code + message), never a crash. */
class FileFailure(val code: String, message: String) : Exception(message)

/** What there is at a path: how many files and bytes, and a [stamp] of all their names, sizes and dates that changes with any of them. */
data class Measure(val isDir: Boolean, val files: Int, val bytes: Long, val stamp: String)

/** A file in the trash: where it came from and when it was removed (kept 30 days). */
data class TrashEntry(val id: String, val name: String, val original: String, val deletedAt: Long, val isDir: Boolean, val size: Long)

/**
 * Every file operation of Filem, on real files under [root] (the internal storage). Paths are relative and pass
 * [FileRules.cleanPath], so nothing outside [root] and nothing of Filem's own folder can be touched. Deleting moves to
 * `.filem/trash` on the same storage (a rename, instant); the trash is emptied after 30 days. Links are never followed:
 * they could lead out. [guarded]: the store an AI gets, which also refuses absolute paths, addresses (content://…) and
 * the folders of other apps ([FileRules.isPrivate]).
 */
class FileStore(val root: File, private val guarded: Boolean = false, private val now: () -> Long = System::currentTimeMillis) {
    companion object { const val TRASH_DAYS = 30; private val ID = Regex("""\d+-\d{4}""") }
    private val trashDir get() = File(root, "${FileRules.APP_DIR}/trash")
    private val trashIndex get() = File(root, "${FileRules.APP_DIR}/trash.json")
    var showHidden = false

    fun file(path: String): File {
        fun refused() = FileFailure("BAD_PATH", "The path «$path» is not allowed.")
        val clean = FileRules.cleanPath(path) ?: throw refused()
        if (guarded && (path.startsWith("/") || "://" in path || FileRules.isPrivate(clean))) throw refused()
        val f = if (clean.isEmpty()) root else File(root, clean)
        val base = root.canonicalPath
        if (f.canonicalPath != base && !f.canonicalPath.startsWith("$base/")) throw refused()
        // A link inside the storage that leads to Filem's own folder or another app's.
        val real = f.canonicalPath.removePrefix(base).trimStart('/')
        if (real != clean && (FileRules.cleanPath(real) == null || (guarded && FileRules.isPrivate(real)))) throw refused()
        return f
    }

    internal fun relative(f: File) = f.canonicalPath.removePrefix(root.canonicalPath).trimStart('/')
    fun item(f: File) = FileItem(relative(f), f.name, f.isDirectory, if (f.isDirectory) 0 else f.length(), f.lastModified(),
        if (f.isDirectory) visibleChildren(f).size else 0)
    private fun visibleChildren(dir: File): List<File> {
        val here = if (guarded) relative(dir) else ""
        return dir.listFiles().orEmpty().filter {
            !(dir == root && it.name == FileRules.APP_DIR) && (showHidden || !it.name.startsWith(".")) && !isLink(it) &&
                !(guarded && FileRules.isPrivate("$here/${it.name}"))
        }
    }
    private fun isLink(f: File) = Files.isSymbolicLink(f.toPath())
    /** Everything under [f] but links, folders before what they hold. */
    internal fun tree(f: File): Sequence<File> = f.walkTopDown().onEnter { it == f || !isLink(it) }.filter { it == f || !isLink(it) }

    fun info(path: String): FileItem = file(path).let { if (it.exists()) item(it) else throw notFound(path) }

    fun exists(path: String) = file(path).exists()
    fun measure(path: String) = measure(existing(path))
    fun measure(entry: TrashEntry) = measure(File(trashDir, entry.id))
    private fun measure(f: File): Measure {
        val digest = MessageDigest.getInstance("SHA-256"); var files = 0; var bytes = 0L
        tree(f).sortedBy { it.path }.forEach {
            val size = if (it.isFile) it.length() else 0
            if (it.isFile) { files++; bytes += size }
            digest.update("${it.path.removePrefix(f.path)}\u0000$size\u0000${if (it.isFile) it.lastModified() else 0}\u0000".toByteArray())
        }
        return Measure(f.isDirectory, files, bytes, digest.digest().joinToString("") { "%02x".format(it) })
    }

    fun list(path: String, sort: Sort = Sort()): List<FileItem> {
        val dir = file(path)
        if (!dir.isDirectory) throw if (dir.exists()) FileFailure("NOT_A_FOLDER", "«$path» is a file.") else notFound(path)
        return FileRules.sorted(visibleChildren(dir).map(::item), sort)
    }

    /**
     * Files (not folders) whose name has every word of [query], newest first; walks at most [maxVisited] entries. A
     * place [category] («Descargas», «Recibido») searches its folders; the others match by extension. Only files
     * modified at [sinceMs] or later.
     */
    fun search(query: String, category: Category? = null, under: String = "", limit: Int = 200, sinceMs: Long = 0,
        maxVisited: Int = 200_000): List<FileItem> {
        val base = file(under)
        if (!base.isDirectory) throw if (base.exists()) FileFailure("NOT_A_FOLDER", "«$under» is a file.") else notFound(under)
        val starts = if (category?.isPlace != true) listOf(base) else {
            val at = relative(base)
            placeFolders(category).mapNotNull { p ->
                when { at.isEmpty() || FileRules.isInside(p, at) -> file(p); FileRules.isInside(at, p) -> base; else -> null }
            }.distinct()
        }
        val found = LinkedHashMap<String, FileItem>(); var visited = 0
        for (start in starts) walk(start) { f ->
            visited++
            if (!f.isDirectory && (query.isBlank() || FileRules.matches(f.name, query)) &&
                (category == null || category.isPlace || FileRules.category(f.name) == category) &&
                (sinceMs == 0L || f.lastModified() >= sinceMs)) item(f).let { found[it.path] = it }
            visited < maxVisited
        }
        return found.values.sortedByDescending { it.modified }.take(limit)
    }

    /** Newest files anywhere (for «Reciente»), optionally only since [sinceMs]. */
    fun recent(limit: Int = 20, sinceMs: Long = 0) = search("", limit = limit, sinceMs = sinceMs)

    /** The folders of a place category that exist and can be read, without one inside another. */
    fun placeFolders(category: Category): List<String> =
        FileRules.outermost(category.folders.filter { runCatching { file(it) }.getOrNull()?.let { f -> f.isDirectory && f.canRead() } == true })

    /** Size and count of each category: extensions over the whole storage, places over their folders. */
    fun categories(): Map<Category, Pair<Long, Int>> {
        val totals = Category.entries.associateWith { longArrayOf(0, 0) }
        fun add(c: Category, f: File) { totals.getValue(c)[0] += f.length(); totals.getValue(c)[1]++ }
        walk(root) { f -> if (!f.isDirectory) FileRules.category(f.name)?.let { add(it, f) }; true }
        Category.entries.filter { it.isPlace }.forEach { c ->
            placeFolders(c).forEach { p -> walk(file(p)) { f -> if (!f.isDirectory) add(c, f); true } }
        }
        return totals.mapValues { it.value[0] to it.value[1].toInt() }
    }

    /** Depth first, skipping Filem's folder, hidden entries (unless shown) and Android/data-like protected folders. */
    private fun walk(start: File, visit: (File) -> Boolean) {
        val stack = ArrayDeque(listOf(start))
        while (stack.isNotEmpty()) {
            val dir = stack.removeLast()
            for (child in visibleChildren(dir)) {
                if (!visit(child)) return
                if (child.isDirectory && !(dir == root && child.name == "Android")) stack.addLast(child)
            }
        }
    }

    fun createFolder(parent: String, name: String): FileItem {
        checkName(name)
        val dir = file(parent)
        if (!dir.isDirectory) throw notFound(parent)
        val target = File(dir, name)
        if (target.exists()) throw FileFailure("ALREADY_EXISTS", "«$name» already exists here.")
        if (!target.mkdir()) throw FileFailure("IO_ERROR", "Could not create «$name».")
        return item(target)
    }

    fun rename(path: String, newName: String): FileItem {
        checkName(newName)
        val f = existing(path)
        if (f == root) throw FileFailure("BAD_PATH", "The storage itself cannot be renamed.")
        val target = File(f.parentFile, newName)
        if (target.exists()) throw FileFailure("ALREADY_EXISTS", "«$newName» already exists here.")
        if (!f.renameTo(target)) throw FileFailure("IO_ERROR", "Could not rename «${f.name}».")
        return item(target)
    }

    /**
     * Copies or moves into folder [to]; a taken name gets " (1)", nothing is overwritten. Before starting, the free space
     * of [to] must hold what has to be copied. A move on the same storage is a rename; otherwise each file is copied
     * (keeping its date) and its original removed only after that copy worked. [progress] counts the bytes and can
     * cancel: what is done stays. Returns the new items.
     */
    fun transfer(paths: List<String>, to: String, move: Boolean, progress: Progress = Progress()): List<FileItem> {
        val dest = file(to)
        if (!dest.isDirectory) throw notFound(to)
        val sources = paths.map { path ->
            val source = existing(path)
            if (source == root) throw FileFailure("BAD_PATH", "The storage itself cannot be copied or moved.")
            if (source.isDirectory && FileRules.isInside(relative(dest).lowercase(), relative(source).lowercase()))
                throw FileFailure("INTO_ITSELF", "A folder cannot go inside itself.")
            source
        }
        val needed = if (move) 0L else sources.sumOf { s -> tree(s).filter { it.isFile }.sumOf { it.length() } }
        if (needed > dest.freeSpace) throw FileFailure("NO_SPACE", "Not enough free space in «$to».")
        progress.totalItems = sources.size; progress.totalBytes = needed
        return sources.map { source ->
            progress.check()
            if (move && source.parentFile?.canonicalPath == dest.canonicalPath) return@map item(source).also { progress.items++ }
            val target = File(dest, FileRules.uniqueName(source.name) { File(dest, it).exists() })
            try {
                if (!move || !source.renameTo(target)) {
                    if (move) {
                        val size = tree(source).filter { it.isFile }.sumOf { it.length() }
                        if (size > dest.freeSpace) throw FileFailure("NO_SPACE", "Not enough free space in «$to».")
                        progress.totalBytes += size
                    }
                    copyTree(source, target, progress, move)
                }
            } catch (e: IOException) { throw FileFailure("IO_ERROR", e.message ?: "Could not copy «${source.name}».") }
            progress.items++
            item(target)
        }
    }

    /** Copies one file or folder; with [removeAfter], each original file goes once its copy is complete. */
    private fun copyTree(source: File, target: File, progress: Progress, removeAfter: Boolean) {
        if (source.isDirectory) {
            if (!target.isDirectory && !target.mkdirs()) throw IOException("Could not create «${target.name}».")
            source.listFiles().orEmpty().filterNot(::isLink).forEach { copyTree(it, File(target, it.name), progress, removeAfter) }
            if (removeAfter && source.listFiles().isNullOrEmpty()) source.delete()
            return
        }
        progress.check()
        try {
            source.inputStream().use { input -> target.outputStream().use { output ->
                val buf = ByteArray(64 * 1024)
                while (true) { val n = input.read(buf); if (n < 0) break; output.write(buf, 0, n); progress.bytes += n; progress.check() }
            } }
        } catch (e: Exception) { target.delete(); throw e } // the half copy only; the original stays
        target.setLastModified(source.lastModified())
        if (removeAfter && target.length() == source.length()) source.delete()
    }

    /** Every file (not folder) under [under], as [walk] sees it; at most [maxVisited] entries are looked at. */
    fun allFiles(under: String = "", maxVisited: Int = 200_000): List<FileItem> {
        val out = ArrayList<FileItem>(); var visited = 0
        walk(file(under)) { f -> visited++; if (f.isFile) out += item(f); visited < maxVisited }
        return out
    }

    // ---- Trash ----

    fun trash(path: String): TrashEntry {
        val f = existing(path)
        if (f == root) throw FileFailure("BAD_PATH", "The storage itself cannot be deleted.")
        trashDir.mkdirs()
        val id = generateSequence { "${now()}-${(1000..9999).random()}" }.first { !File(trashDir, it).exists() }
        val entry = TrashEntry(id, f.name, relative(f), now(), f.isDirectory, if (f.isDirectory) 0 else f.length())
        if (!f.renameTo(File(trashDir, id))) throw FileFailure("IO_ERROR", "Could not move «${f.name}» to the trash.")
        saveTrash(trashed() + entry)
        return entry
    }

    /** Several at once (each its own entry); stops at the first that cannot go, the ones before stay in the trash. */
    fun trashAll(paths: List<String>): List<TrashEntry> = paths.map { trash(it) }

    fun trashed(): List<TrashEntry> = runCatching {
        val array = JSONArray(trashIndex.readText())
        (0 until array.length()).map { array.getJSONObject(it) }.map {
            TrashEntry(it.getString("id"), it.getString("name"), it.getString("original"), it.getLong("deletedAt"),
                it.optBoolean("isDir"), it.optLong("size"))
        }.filter { ID.matches(it.id) && File(trashDir, it.id).exists() }   // the list is on the shared storage: anyone may have written it
    }.getOrDefault(emptyList())

    fun restore(id: String): FileItem {
        val entry = trashed().firstOrNull { it.id == id } ?: throw FileFailure("NOT_FOUND", "Nothing in the trash with id $id.")
        val parent = file(FileRules.parent(entry.original)).also { it.mkdirs() }
        val target = File(parent, FileRules.uniqueName(entry.name) { File(parent, it).exists() })
        if (!File(trashDir, id).renameTo(target)) throw FileFailure("IO_ERROR", "Could not restore «${entry.name}».")
        saveTrash(trashed().filterNot { it.id == id })
        return item(target)
    }

    /** Deletes [f] and what it holds; a link goes, never what it leads to. */
    private fun wipe(f: File) { if (f.isDirectory && !isLink(f)) f.listFiles().orEmpty().forEach(::wipe); f.delete() }

    fun deleteForever(id: String) {
        if (!ID.matches(id)) return
        wipe(File(trashDir, id))
        saveTrash(trashed().filterNot { it.id == id })
    }

    /** Empties everything, or only what is older than [olderThanDays]. Returns how many were removed. */
    fun emptyTrash(olderThanDays: Int = 0): Int {
        val limit = now() - olderThanDays * 86_400_000L
        val gone = trashed().filter { olderThanDays == 0 || it.deletedAt < limit }
        gone.forEach { wipe(File(trashDir, it.id)) }
        saveTrash(trashed().filterNot { e -> gone.any { it.id == e.id } })
        return gone.size
    }

    /** Days until [entry] leaves the trash by itself (30 after it was deleted), never below 0. */
    fun daysLeft(entry: TrashEntry): Int = maxOf(0, TRASH_DAYS - ((now() - entry.deletedAt) / 86_400_000L).toInt())

    fun trashSize() = trashed().sumOf { if (it.isDir) tree(File(trashDir, it.id)).sumOf { f -> f.length() } else it.size }

    private fun saveTrash(list: List<TrashEntry>) {
        trashIndex.parentFile?.mkdirs()
        trashIndex.writeText(JSONArray(list.map {
            JSONObject().put("id", it.id).put("name", it.name).put("original", it.original).put("deletedAt", it.deletedAt)
                .put("isDir", it.isDir).put("size", it.size)
        }).toString())
    }

    // ---- Helpers ----

    fun readText(path: String, max: Int): String {
        val f = existing(path)
        if (f.isDirectory) throw FileFailure("NOT_A_FILE", "«$path» is a folder.")
        if (f.length() > max) throw FileFailure("TOO_LARGE", "«${f.name}» passes $max bytes.")
        val bytes = f.readBytes()
        if (bytes.any { it == 0.toByte() }) throw FileFailure("NOT_TEXT", "«${f.name}» is not a text file.")
        return String(bytes, Charsets.UTF_8)
    }

    fun space() = root.freeSpace to root.totalSpace

    internal fun existing(path: String) = file(path).also { if (!it.exists()) throw notFound(path) }
    private fun notFound(path: String) = FileFailure("NOT_FOUND", "Nothing at «$path».")
    private fun checkName(name: String) = FileRules.nameProblem(name)?.let {
        throw FileFailure("BAD_NAME", "The name «${name.take(40)}» is not valid ($it).")
    }
}
