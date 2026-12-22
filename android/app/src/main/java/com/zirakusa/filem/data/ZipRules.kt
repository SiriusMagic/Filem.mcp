package com.zirakusa.filem.data

/**
 * Pure rules for ZIP files, no Android: which entry names are safe to write (no zip-slip), how each part is cleaned,
 * the limits against ZIP bombs and the names Filem proposes. Unit tested.
 */
object ZipRules {
    /** At most this many entries in one archive (listing or extracting). */
    const val MAX_ENTRIES = 10_000
    /** At most this many bytes written by one extraction (4 GB). */
    const val MAX_TOTAL = 4L * 1000 * 1000 * 1000
    /** An entry may grow at most this many times its compressed size (past [RATIO_FREE] bytes). */
    const val MAX_RATIO = 200
    /** Small entries may compress as much as they like (a file of zeros, a tiny text). */
    const val RATIO_FREE = 1L shl 20
    /** «Comprimir»: a low level (3 of 9), quick on a phone, as the reference does. */
    const val LEVEL = 3
    private val BAD = Regex("[:*?\"<>|;\\t]")

    /**
     * The relative path an entry may be written to, cleaned ("a//b/./c" → "a/b/c", bad characters → "_"), or null when
     * it must be refused: absolute ("/x", "C:\x"), going up (".."), a NUL, or empty. Backslashes count as separators.
     */
    fun safeEntry(name: String): String? {
        if ('\u0000' in name) return null
        val unified = name.replace('\\', '/')
        if (unified.startsWith("/") || Regex("^[A-Za-z]:").containsMatchIn(unified)) return null
        val parts = unified.split('/').filter { it.isNotEmpty() && it != "." }
        if (parts.isEmpty() || parts.any { it == ".." }) return null
        val clean = parts.map { part -> BAD.replace(part, "_").trim().ifEmpty { "_" }.take(FileRules.NAME_MAX) }
        if (clean.any { it == ".." || it == "." }) return null
        return clean.joinToString("/")
    }

    /** True when an entry that is [compressed] bytes in the archive has grown past what an honest file would. */
    fun tooInflated(written: Long, compressed: Long): Boolean =
        written > RATIO_FREE && (compressed <= 0 || written / maxOf(compressed, 1) > MAX_RATIO)

    /** «Comprimir»: the one item's name ("Fotos" → "Fotos.zip", "a.pdf" → "a.zip"), or [many] for several. */
    fun proposedName(names: List<String>, many: String = "Archivos"): String {
        val single = names.singleOrNull() ?: return "$many.zip"
        val base = single.substringBeforeLast('.').takeIf { it.isNotEmpty() && '.' in single && !single.startsWith(".") } ?: single
        return "$base.zip"
    }

    /** «Extraer»: the folder named after the archive ("viaje.zip" → "viaje"). */
    fun folderFor(archive: String): String = archive.substringBeforeLast('.').ifEmpty { archive }.ifEmpty { "zip" }

    /** One row of «Ver contenido»: a folder or a file at the level being looked at. */
    data class Node(val name: String, val path: String, val isDir: Boolean, val size: Long)

    /** What is directly inside folder [inside] ("" = the top) of an archive: folders first, natural order. */
    fun level(entries: List<ArchiveEntry>, inside: String): List<Node> {
        val prefix = if (inside.isEmpty()) "" else "$inside/"
        val nodes = LinkedHashMap<String, Node>()
        for (e in entries) {
            val name = e.name.replace('\\', '/').trimStart('/')
            if (!name.startsWith(prefix)) continue
            val rest = name.removePrefix(prefix).trimEnd('/')
            if (rest.isEmpty()) continue
            val first = rest.substringBefore('/')
            val dir = '/' in rest || e.isDir
            if (nodes[first]?.isDir == true) continue
            nodes[first] = Node(first, prefix + first, dir, if (dir) 0 else e.size)
        }
        return nodes.values.sortedWith(compareByDescending<Node> { it.isDir }.then(Comparator { a, b -> FileRules.natural(a.name, b.name) }))
    }

    fun isZip(name: String) = name.substringAfterLast('.', "").lowercase() == "zip"
}
