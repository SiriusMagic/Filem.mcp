package com.zirakusa.filem.data

import java.text.Normalizer
import java.util.Locale

/** Pure rules, no Android: names, safe paths, order, search and sizes. Unit tested. */
object FileRules {
    const val NAME_MAX = 255
    /** Filem's own hidden folder on the storage (the trash lives here); never listed, never reachable by MCP. */
    const val APP_DIR = ".filem"
    const val HISTORY_MAX = 20

    /** Where the phone keeps what it receives (WhatsApp, Bluetooth, Telegram…), besides Download. */
    val RECEIVED_FOLDERS = listOf("Download", "Android/media/com.whatsapp/WhatsApp/Media",
        "Android/media/com.whatsapp.w4b/WhatsApp Business/Media", "WhatsApp/Media", "Bluetooth", "Download/Bluetooth",
        "Telegram", "Download/Telegram", "Pictures/Telegram", "Movies/Telegram", "Documents/Telegram")

    /** [name] cut to at most [NAME_MAX] bytes of UTF-8 (the storage's limit), never in the middle of a character. */
    fun fitName(name: String): String {
        if (name.toByteArray(Charsets.UTF_8).size <= NAME_MAX) return name
        val out = StringBuilder(); var bytes = 0; var i = 0
        while (i < name.length) {
            val cp = name.codePointAt(i); val ch = String(Character.toChars(cp))
            val n = ch.toByteArray(Charsets.UTF_8).size
            if (bytes + n > NAME_MAX) break
            out.append(ch); bytes += n; i += Character.charCount(cp)
        }
        return out.toString()
    }

    /** Where something in «Recibido» came from, by its folder: whatsapp, telegram, bluetooth or downloads (the rest). */
    fun receivedSource(path: String): String {
        val p = path.lowercase()
        return when {
            "whatsapp" in p -> "whatsapp"
            "telegram" in p -> "telegram"
            "bluetooth" in p -> "bluetooth"
            else -> "downloads"
        }
    }
    val RECEIVED_SOURCES = listOf("whatsapp", "telegram", "bluetooth", "downloads")

    /** «Cambiar nombre» asks first when the extension changes ("a.pdf" → "a.txt" or "a"): the file may stop opening. */
    fun extensionChanged(old: String, new: String): Boolean {
        fun ext(n: String) = n.trim().substringAfterLast('.', "").takeIf { n.trim().lastIndexOf('.') > 0 }.orEmpty().lowercase()
        return ext(old) != ext(new)
    }

    /** A name that starts with a dot is hidden (Filem and most apps don't show it unless asked). */
    fun hiddenName(name: String) = name.trim().startsWith(".") && name.trim() != "." && name.trim() != ".."

    /** Why a new name is refused, or null when it is fine. */
    fun nameProblem(name: String): String? = when {
        name.isBlank() -> "EMPTY"
        name.toByteArray(Charsets.UTF_8).size > NAME_MAX -> "TOO_LONG"
        name == "." || name == ".." -> "RESERVED"
        name.any { it == '/' || it == '\\' || it == '\u0000' || it.code < 32 } -> "BAD_CHARACTER"
        name.trim() != name -> "SPACES"
        else -> null
    }

    /**
     * Why [typed] can't name a new folder or a renamed item (trimmed first, as Filem saves it), or null if it can: one
     * of [nameProblem]'s codes, or "TAKEN" when the folder already has it ([taken], Android's storage ignores case).
     * [initial] is the item's own name (renaming to itself is not «taken»).
     */
    fun nameIssue(typed: String, initial: String = "", taken: Collection<String> = emptyList()): String? {
        val name = typed.trim()
        return nameProblem(name) ?: "TAKEN".takeIf { taken.any { it != initial && it.equals(name, ignoreCase = true) } }
    }

    /**
     * A relative path asked by the user or an AI, cleaned ("a//b/" → "a/b"), or null when it would leave the root
     * ("..", absolute tricks) or touch Filem's own folder.
     */
    fun cleanPath(path: String): String? {
        if ('\u0000' in path || '\\' in path) return null
        val parts = path.split('/').filter { it.isNotEmpty() && it != "." }
        if (parts.any { it == ".." }) return null
        if (parts.firstOrNull()?.let { same(it, APP_DIR) } == true) return null
        return parts.joinToString("/")
    }

    /**
     * Folders that belong to one app each (Android gives them on some versions): an AI never gets in, whatever the case or
     * the invisible characters in the path, which the phone's storage takes as the same folder.
     */
    fun isPrivate(path: String): Boolean = path.split('/').let { p -> p.size >= 2 && same(p[0], "Android") && (same(p[1], "data") || same(p[1], "obb")) }

    /** The storage ignores case and invisible characters: «.FILEM» and «.fi\u200Blem» are Filem's own folder too. */
    private fun same(name: String, own: String) = Normalizer.normalize(name, Normalizer.Form.NFKC).filterNot(::unseen).equals(own, ignoreCase = true)
    private fun unseen(c: Char) = Character.getType(c).toByte() in UNSEEN || c in "\u034F\u115F\u1160\u17B4\u17B5\u180B\u180C\u180D\u3164\uFFA0\u2800" || c in '\uFE00'..'\uFE0F'
    private val UNSEEN = setOf(Character.CONTROL, Character.FORMAT, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR, Character.PRIVATE_USE)

    /** Characters that hide what a name says or turn its order around («foto\u202Egpj.apk»). */
    fun hides(name: String) = name.any(::unseen)
    /** [name] as it is written, with those characters in sight. */
    fun plain(name: String) = name.map { if (unseen(it)) '\uFFFD' else it }.joinToString("")

    fun parent(path: String) = path.substringBeforeLast('/', "")
    fun join(dir: String, name: String) = if (dir.isEmpty()) name else "$dir/$name"

    fun category(name: String): Category? {
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext.isEmpty() || ext == name.lowercase()) return null
        return Category.byExtension(ext)
    }
    /** The extensions that [category] gives to [of]. */
    fun extensions(of: Category): Set<String> = of.extensions.filterTo(HashSet()) { Category.byExtension(it) == of }

    /** Folders first, then the chosen order; names compare naturally ("2" before "10") and without case. */
    fun sorted(items: List<FileItem>, sort: Sort): List<FileItem> {
        val byName = Comparator<FileItem> { a, b -> natural(a.name, b.name) }
        val chosen: Comparator<FileItem> = when (sort.by) {
            SortBy.NAME -> byName
            SortBy.DATE -> compareBy<FileItem> { it.modified }.then(byName)
            SortBy.SIZE -> compareBy<FileItem> { if (it.isDir) it.children.toLong() else it.size }.then(byName)
            SortBy.TYPE -> compareBy<FileItem> { it.extension }.then(byName)
        }
        val directed = if (sort.descending) chosen.reversed() else chosen
        return items.sortedWith(compareByDescending<FileItem> { it.isDir }.then(directed))
    }

    /** "2" before "10", without case. Runs of digits compare as numbers, whatever their length; it makes no garbage, as it runs for every pair of a long folder. */
    fun natural(a: String, b: String): Int {
        var i = 0; var j = 0
        while (i < a.length && j < b.length) {
            val x = low(a[i]); val y = low(b[j])
            if (x in '0'..'9' && y in '0'..'9') {
                while (i < a.length && a[i] == '0') i++
                while (j < b.length && b[j] == '0') j++
                val si = i; val sj = j
                while (i < a.length && a[i] in '0'..'9') i++
                while (j < b.length && b[j] in '0'..'9') j++
                if (i - si != j - sj) return (i - si).compareTo(j - sj)
                for (k in 0 until i - si) if (a[si + k] != b[sj + k]) return a[si + k].compareTo(b[sj + k])
            } else { if (x != y) return x.compareTo(y); i++; j++ }
        }
        return (a.length - i).compareTo(b.length - j)
    }
    private fun low(c: Char) = if (c < '\u0080') { if (c in 'A'..'Z') c + 32 else c } else c.lowercaseChar()

    /** Lower case and without accents, so «cancion» finds «Canción». */
    fun fold(text: String): String = Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "")

    /** Every word of the query is in the name. */
    fun matches(name: String, query: String): Boolean {
        val words = fold(query).split(' ').filter { it.isNotBlank() }
        val target = fold(name)
        return words.isNotEmpty() && words.all { it in target }
    }

    /** "foto.jpg" taken → "foto (1).jpg", then "foto (2).jpg"… */
    fun uniqueName(name: String, taken: (String) -> Boolean): String {
        if (!taken(name)) return name
        val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
        val base = name.substring(0, dot); val ext = name.substring(dot)
        return generateSequence(1) { it + 1 }.map { "$base ($it)$ext" }.first { !taken(it) }
    }

    /** "1,2 GB", "641 kB", "30 B": the same style as the phone's Files (decimal units, comma in Spanish). */
    fun size(bytes: Long, locale: Locale = Locale.forLanguageTag("es")): String {
        if (bytes < 1000) return "$bytes B"
        val units = listOf("kB", "MB", "GB", "TB")
        var value = bytes / 1000.0; var unit = 0
        while (value >= 1000 && unit < units.lastIndex) { value /= 1000; unit++ }
        val text = if (value >= 100) "%.0f".format(locale, value) else "%.1f".format(locale, value).removeSuffix(",0").removeSuffix(".0")
        return "$text ${units[unit]}"
    }

    /** True when [child] is the same as, or inside, [folder] (both relative): a folder cannot go into itself. */
    fun isInside(child: String, folder: String) = child == folder || child.startsWith("$folder/")

    /** The folders that are not inside another one of the list (so nothing is walked twice), in their order. */
    fun outermost(folders: List<String>): List<String> = folders.distinct().filter { f ->
        folders.none { other -> other != f && isInside(f, other) }
    }

    /** «Buscar historial»: [query] goes first (once, whatever its case), at most [max] kept. Blank queries are ignored. */
    fun addToHistory(history: List<String>, query: String, max: Int = HISTORY_MAX): List<String> {
        val q = query.trim().take(100)
        if (q.isEmpty()) return history
        return (listOf(q) + history.filterNot { it.equals(q, ignoreCase = true) }).take(max)
    }
}
