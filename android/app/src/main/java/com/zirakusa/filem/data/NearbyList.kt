package com.zirakusa.filem.data

import android.net.Uri
import java.io.File
import java.io.IOException
import java.net.URLEncoder

/**
 * The list «Enviar a otro teléfono» hands to Stone Drop, which has the network permission Filem does without. One line for
 * each thing, separated with tabs, folders before what they hold:
 *
 *     D <modified> 0      <path>
 *     F <modified> <size> <path> <uri>
 *
 * Paths start at what was chosen («Viaje/día 1/foto.jpg») and are written as in a URL. Links are left out. A folder that
 * can't be read stops everything: better nothing than half a folder without saying so.
 */
object NearbyList {
    /** What Stone Drop takes in one go. */
    const val MAX_ITEMS = 100_000
    /** Each thing chosen travels in the Intent, which holds little; what is inside a folder does not count. */
    const val MAX_CHOSEN = 500

    /** Writes the list of [paths] to [out] and gives back the chosen files, to grant them. [uri]: the FileProvider's. */
    fun write(store: FileStore, paths: Collection<String>, out: File, progress: Progress = Progress(), uri: (File) -> Uri): List<File> {
        val chosen = FileRules.outermost(paths.map { FileRules.cleanPath(it) ?: throw FileFailure("BAD_PATH", "The path «$it» is not allowed.") })
        if (chosen.isEmpty()) throw FileFailure("BAD_ARGUMENT", "Nothing was chosen.")
        if (chosen.size > MAX_CHOSEN) throw FileFailure("TOO_MANY", "More than $MAX_CHOSEN things chosen.")
        val names = HashSet<String>()
        val roots = chosen.map { path ->
            val f = store.file(path)
            if (path.isEmpty() || !f.exists()) throw FileFailure("NOT_FOUND", "«$path» does not exist.")
            // Two albums can each have their «IMG_1.jpg»: the second goes as «IMG_1 (1).jpg».
            f to FileRules.uniqueName(f.name) { it.lowercase() in names }.also { names += it.lowercase() }
        }
        out.parentFile?.mkdirs()
        try {
            out.bufferedWriter().use { w ->
                roots.forEach { (root, name) ->
                    val base = uri(root).toString()
                    store.tree(root) { throw FileFailure("NO_ACCESS", "«${it.name}» can't be read.") }.forEach { f ->
                        progress.check()
                        if (++progress.items > MAX_ITEMS) throw FileFailure("TOO_MANY", "More than $MAX_ITEMS things inside.")
                        progress.totalItems = progress.items
                        val inside = if (f == root) "" else "/" + f.path.substring(root.path.length + 1)
                        val path = (name + inside).split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8") }
                        if (f.isDirectory) w.write("D\t${f.lastModified()}\t0\t$path\n")
                        else {
                            val size = f.length(); progress.bytes += size
                            w.write("F\t${f.lastModified()}\t$size\t$path\t$base${Uri.encode(inside, "/")}\n")
                        }
                    }
                }
            }
        } catch (e: Exception) {
            out.delete()
            throw if (e is IOException) FileFailure("IO_ERROR", e.message ?: "The list could not be written.") else e
        }
        return roots.map { it.first }
    }
}
