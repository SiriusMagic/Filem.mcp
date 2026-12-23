package com.zirakusa.filem.mcp

import com.zirakusa.filem.data.Archives
import com.zirakusa.filem.data.FileFailure
import com.zirakusa.filem.data.FileRules
import com.zirakusa.filem.data.FileStore
import com.zirakusa.filem.data.Measure
import com.zirakusa.filem.data.Progress
import com.zirakusa.filem.data.ZipRules
import org.json.JSONObject

/**
 * What an AI's question would do to the files as they are now, read whole when the person opens it. [paths]: what it
 * touches (for the trash, where each thing was); [to]: the destination folder, the new name or the new ZIP; [clashes]:
 * taken names and the ones the new items get, since nothing is overwritten; [entries]: the trash items it is about.
 * Two looks are equal only if nothing of it changed, so what runs is what was on the screen.
 */
data class AskLook(val paths: List<String>, val measures: List<Measure>, val to: String? = null, val clashes: List<Pair<String, String>> = emptyList(),
    val entries: List<String> = emptyList()) {
    val files get() = measures.sumOf { it.files }
    val bytes get() = measures.sumOf { it.bytes }
    val folders get() = measures.count { it.isDir }

    companion object {
        /** Every check of the tool again, and what it would do. */
        fun of(c: Confirm, store: FileStore): AskLook {
            val list = c.paths
            fun measured() = list.map { store.measure(it) }
            fun clashes(dir: String, names: List<String>): List<Pair<String, String>> {
                val made = HashSet<String>()
                return names.map { n -> n to FileRules.uniqueName(n) { it.lowercase() in made || store.exists(FileRules.join(dir, it)) }.also { made += it.lowercase() } }.filter { it.first != it.second }
            }
            return when (c.tool) {
                "files_trash" -> AskLook(list, measured())
                "files_move", "files_copy" -> {
                    val to = c.args.getString("to")
                    if (!store.info(to).isDir) throw FileFailure("NOT_A_FOLDER", "«$to» is a file.")
                    // What already lives there stays as it is when moved.
                    val coming = if (c.tool == "files_move") list.filter { FileRules.parent(it) != to } else list
                    AskLook(list, measured(), "/$to", clashes(to, coming.map { it.substringAfterLast('/') }))
                }
                "files_rename" -> {
                    val name = c.args.getString("new_name")
                    val target = FileRules.join(FileRules.parent(list.single()), name)
                    if (store.exists(target)) throw FileFailure("ALREADY_EXISTS", "«$name» already exists here.")
                    AskLook(list, measured(), "/$target")
                }
                "files_compress" -> {
                    val dir = c.args.getString("to"); val name = c.args.getString("name")
                    if (!store.info(dir).isDir) throw FileFailure("NOT_A_FOLDER", "«$dir» is a file.")
                    AskLook(list, measured(), "/" + FileRules.join(dir, name), clashes(dir, listOf(name)))
                }
                "files_extract" -> {
                    val dir = c.args.getString("to"); val zip = list.single()
                    val inside = Archives(store).list(zip)
                    if (!store.info(dir).isDir) throw FileFailure("NOT_A_FOLDER", "«$dir» is a file.")
                    val folder = ZipRules.folderFor(zip.substringAfterLast('/'))
                    val packed = store.measure(zip)
                    AskLook(list, listOf(packed.copy(files = inside.count { !it.isDir }, bytes = inside.sumOf { maxOf(it.size, 0) })),
                        "/" + FileRules.join(dir, folder), clashes(dir, listOf(folder)))
                }
                "files_trash_restore", "files_trash_empty" -> {
                    val all = store.trashed().filter { c.tool == "files_trash_empty" || it.id == c.args.getString("id") }
                    if (all.isEmpty()) throw FileFailure("NOT_FOUND", "It is not in the trash any more.")
                    val back = if (c.tool == "files_trash_empty") emptyList() else all.single().let { clashes(FileRules.parent(it.original), listOf(it.name)) }
                    AskLook(all.map { it.original }, all.map { store.measure(it) }, clashes = back, entries = all.map { it.id })
                }
                else -> throw FileFailure("UNKNOWN_TOOL", "No tool called «${c.tool}».")
            }
        }

        /** After the person accepted [seen] in Filem: does what [c] asked, only if the files are still as they were shown. */
        fun run(c: Confirm, seen: AskLook, store: FileStore, progress: Progress = Progress()) {
            if (of(c, store) != seen) throw FileFailure("CHANGED", "The files changed after they were shown.")
            when (c.tool) {
                "files_trash" -> store.trashAll(c.paths)
                "files_move", "files_copy" -> store.transfer(c.paths, c.args.getString("to"), move = c.tool == "files_move", progress)
                "files_rename" -> store.rename(c.paths.single(), c.args.getString("new_name"))
                "files_compress" -> Archives(store).compress(c.paths, c.args.getString("name"), c.args.getString("to"), progress)
                "files_extract" -> Archives(store).extract(c.paths.single(), c.args.getString("to"), progress)
                "files_trash_restore" -> store.restore(seen.entries.single())
                "files_trash_empty" -> seen.entries.forEach(store::deleteForever)     // what came later stays
                else -> throw FileFailure("UNKNOWN_TOOL", "No tool called «${c.tool}».")
            }
        }
    }
}

/** The paths a question is about, in the order the AI gave them. */
val Confirm.paths: List<String> get() = args.optJSONArray("paths")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()

/** A question about [paths] with the rest of its arguments ([more]). */
fun askAbout(paths: List<String>, vararg more: Pair<String, String>): JSONObject =
    JSONObject().put("paths", org.json.JSONArray(paths)).apply { more.forEach { (k, v) -> put(k, v) } }
