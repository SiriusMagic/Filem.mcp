package com.zirakusa.filem.data

import java.io.File
import java.security.MessageDigest

/** The three lists of «Liberar espacio». */
enum class CleanKind(val key: String) { LARGE("large"), OLD("old"), DUPLICATES("duplicates") }

/** «Duplicados»: files with exactly the same content (same size and same SHA-256). The newest is listed first. */
data class DuplicateGroup(val hash: String, val size: Long, val files: List<FileItem>) {
    /** What the extra copies take (all but one). */
    val wasted: Long get() = size * (files.size - 1)
}

/**
 * Pure rules of «Liberar espacio», no Android: the default thresholds, which files count as «antiguos», and the one rule
 * that keeps the person safe with duplicates: a group can never be marked whole, one copy always stays. Unit tested.
 */
object CleanupRules {
    /** «Archivos grandes»: 50 MB by default (decimal, as the phone shows sizes). */
    const val LARGE_DEFAULT_MB = 50
    /** «Archivos antiguos»: not changed for 45 days by default. */
    const val OLD_DEFAULT_DAYS = 45
    val LARGE_CHOICES = listOf(10, 50, 100, 500)
    val OLD_CHOICES = listOf(30, 45, 90, 180, 365)
    /** The kinds of file «Archivos antiguos» looks at (not ZIPs nor unknown types). */
    val OLD_CATEGORIES = setOf(Category.IMAGES, Category.VIDEOS, Category.AUDIO, Category.DOCUMENTS, Category.APPS)

    fun mb(value: Int) = value * 1000L * 1000L

    fun isOld(item: FileItem, days: Int, now: Long) =
        !item.isDir && item.category in OLD_CATEGORIES && item.modified <= now - days * 86_400_000L

    /** Preselection of a group: every copy except the newest (the first). Never all of them. */
    fun extras(group: DuplicateGroup): Set<String> = group.files.drop(1).map { it.path }.toSet()

    /**
     * [selection] (paths to send to the trash) with every group kept safe: if all copies of a group were marked, the
     * first one (newest) is unmarked again. Returns the safe selection.
     */
    fun keepOne(groups: List<DuplicateGroup>, selection: Set<String>): Set<String> {
        var safe = selection
        groups.forEach { g -> if (g.files.isNotEmpty() && g.files.all { it.path in safe }) safe = safe - g.files.first().path }
        return safe
    }

    fun total(items: Collection<FileItem>) = items.sumOf { it.size }
}

/**
 * The lists of «Liberar espacio» over the real files of [store]. They only read: what the person (or, after asking on
 * the phone, an AI) chooses goes to Filem's trash with [FileStore.trash], never deleted for good from here.
 */
class Cleanup(private val store: FileStore, private val now: () -> Long = System::currentTimeMillis) {

    /** Files of [minBytes] or more, biggest first. */
    fun large(minBytes: Long, limit: Int = 500): List<FileItem> =
        store.allFiles().filter { it.size >= minBytes }.sortedByDescending { it.size }.take(limit)

    /** Photos, videos, audio, documents and APKs not changed in [days] days, oldest first. */
    fun old(days: Int, limit: Int = 500): List<FileItem> =
        store.allFiles().filter { CleanupRules.isOld(it, days, now()) }.sortedBy { it.modified }.take(limit)

    /**
     * Files with the same content: first grouped by size (empty files skipped), then by SHA-256 of the whole file, so
     * two different files are never called copies. Biggest waste first.
     */
    fun duplicates(limit: Int = 200, progress: Progress = Progress()): List<DuplicateGroup> {
        val bySize = store.allFiles().filter { it.size > 0 }.groupBy { it.size }.filterValues { it.size > 1 }
        progress.totalItems = bySize.values.sumOf { it.size }
        val groups = ArrayList<DuplicateGroup>()
        for ((size, sameSize) in bySize) {
            val byHash = sameSize.groupBy { item -> progress.check(); hash(store.file(item.path)).also { progress.items++ } }
            byHash.forEach { (h, files) ->
                if (h.isNotEmpty() && files.size > 1) groups += DuplicateGroup(h, size, files.sortedByDescending { it.modified })
            }
        }
        return groups.sortedByDescending { it.wasted }.take(limit)
    }

    /** SHA-256 in hex; empty when the file cannot be read (it then matches nothing). */
    private fun hash(f: File): String = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) { val n = input.read(buf); if (n < 0) break; digest.update(buf, 0, n) }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }.getOrDefault("")
}
