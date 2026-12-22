package com.zirakusa.filem.data

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** One entry inside a ZIP, as «Ver contenido» and `files_archive_list` show it. [safe] false: it would never be extracted. */
data class ArchiveEntry(val name: String, val isDir: Boolean, val size: Long, val compressed: Long, val modified: Long, val safe: Boolean)

/**
 * «Comprimir», «Extraer» and «Ver contenido» for ZIP (java.util.zip, nothing added). Nothing is ever overwritten: a new
 * ZIP or a new folder gets " (1)"; inside the new folder, a repeated entry is numbered too. Extracting refuses entries
 * that would leave the folder (zip-slip: "..", absolute paths, and a canonical path check), and stops at
 * [ZipRules.MAX_ENTRIES], [ZipRules.MAX_TOTAL], the free space or an entry that inflates past [ZipRules.MAX_RATIO].
 */
class Archives(private val store: FileStore) {

    fun list(path: String): List<ArchiveEntry> = open(path) { zip ->
        val out = ArrayList<ArchiveEntry>()
        for (e in zip.entries()) {
            if (out.size >= ZipRules.MAX_ENTRIES) throw FileFailure("TOO_MANY_ENTRIES", "More than ${ZipRules.MAX_ENTRIES} entries.")
            out += ArchiveEntry(e.name, e.isDirectory, e.size, e.compressedSize, e.time, ZipRules.safeEntry(e.name) != null)
        }
        out
    }

    /** Compresses [paths] into a new ZIP in [to] (default: next to the first one). Returns the new ZIP. */
    fun compress(paths: List<String>, name: String? = null, to: String? = null, progress: Progress = Progress()): FileItem {
        if (paths.isEmpty()) throw FileFailure("BAD_ARGUMENT", "Nothing to compress.")
        val sources = paths.map { store.existing(it) }
        if (sources.any { it == store.root }) throw FileFailure("BAD_PATH", "The whole storage cannot be compressed.")
        val dir = to?.let { store.file(it) } ?: sources.first().parentFile!!
        if (!dir.isDirectory) throw FileFailure("NOT_FOUND", "Nothing at «$to».")
        val wanted = (name?.trim()?.takeIf { it.isNotEmpty() } ?: ZipRules.proposedName(sources.map { it.name }))
            .let { if (ZipRules.isZip(it)) it else "$it.zip" }
        FileRules.nameProblem(wanted)?.let { throw FileFailure("BAD_NAME", "The name «${wanted.take(40)}» is not valid ($it).") }
        val target = File(dir, FileRules.uniqueName(wanted) { File(dir, it).exists() })
        // Two «a.txt» from different folders become «a.txt» and «a (1).txt» inside the ZIP.
        val tops = HashSet<String>()
        val files = sources.flatMap { s ->
            val top = FileRules.uniqueName(s.name) { it.lowercase() in tops }.also { tops += it.lowercase() }
            s.walkTopDown().filter { it.canonicalPath != target.canonicalPath }.map { Triple(s, top, it) }.toList()
        }
        progress.totalItems = files.size; progress.totalBytes = files.sumOf { (_, _, f) -> if (f.isFile) f.length() else 0 }
        try {
            ZipOutputStream(FileOutputStream(target)).use { zip ->
                zip.setLevel(ZipRules.LEVEL)
                for ((source, top, f) in files) {
                    progress.check()
                    val rel = (top + f.canonicalPath.removePrefix(source.canonicalPath)).replace('\\', '/')
                    zip.putNextEntry(ZipEntry(if (f.isDirectory) "$rel/" else rel).apply { time = f.lastModified() })
                    if (f.isFile) f.inputStream().use { input -> copy(input, zip, progress) }
                    zip.closeEntry(); progress.items++
                }
            }
        } catch (e: Exception) {
            target.delete() // only the half-made ZIP this call created
            throw e as? FileFailure ?: FileFailure("IO_ERROR", e.message ?: "Could not compress.")
        }
        return store.item(target)
    }

    /**
     * Extracts the ZIP at [path] into a new folder named after it, inside [to] (default: next to the ZIP). Returns the
     * new folder. Encrypted ZIPs are refused (ENCRYPTED): java.util.zip cannot read them.
     */
    fun extract(path: String, to: String? = null, progress: Progress = Progress()): FileItem {
        val archive = store.existing(path)
        if (archive.isDirectory) throw FileFailure("NOT_A_FILE", "«$path» is a folder.")
        val parent = to?.let { store.file(it) } ?: archive.parentFile!!
        if (!parent.isDirectory) throw FileFailure("NOT_FOUND", "Nothing at «$to».")
        return open(path) { zip ->
            val entries = zip.entries().toList()
            if (entries.size > ZipRules.MAX_ENTRIES) throw FileFailure("TOO_MANY_ENTRIES", "More than ${ZipRules.MAX_ENTRIES} entries.")
            val declared = entries.sumOf { maxOf(it.size, 0) }
            if (declared > ZipRules.MAX_TOTAL) throw FileFailure("TOO_LARGE", "It would unpack to more than 4 GB.")
            if (declared > parent.freeSpace) throw FileFailure("NO_SPACE", "Not enough free space.")
            val dest = File(parent, FileRules.uniqueName(ZipRules.folderFor(archive.name)) { File(parent, it).exists() })
            if (!dest.mkdirs()) throw FileFailure("IO_ERROR", "Could not create «${dest.name}».")
            val base = dest.canonicalPath + File.separator
            progress.totalItems = entries.size; progress.totalBytes = declared
            try {
                for (e in entries) {
                    progress.check()
                    val rel = ZipRules.safeEntry(e.name) ?: throw FileFailure("UNSAFE_ENTRY", "«${e.name.take(80)}» would leave the folder.")
                    var out = File(dest, rel)
                    if (!out.canonicalPath.startsWith(base)) throw FileFailure("UNSAFE_ENTRY", "«${e.name.take(80)}» would leave the folder.")
                    if (e.isDirectory) { out.mkdirs(); progress.items++; continue }
                    out.parentFile!!.mkdirs()
                    if (out.exists()) out = File(out.parentFile, FileRules.uniqueName(out.name) { File(out.parentFile, it).exists() })
                    zip.getInputStream(e).use { input -> FileOutputStream(out).use { output ->
                        val buf = ByteArray(64 * 1024); var written = 0L
                        while (true) {
                            val n = input.read(buf); if (n < 0) break
                            written += n; progress.bytes += n
                            if (ZipRules.tooInflated(written, e.compressedSize)) throw FileFailure("ZIP_BOMB", "«${e.name.take(80)}» grows too much.")
                            if (progress.bytes > ZipRules.MAX_TOTAL) throw FileFailure("TOO_LARGE", "It would unpack to more than 4 GB.")
                            output.write(buf, 0, n); progress.check()
                        }
                    } }
                    if (e.time > 0) out.setLastModified(e.time)
                    progress.items++
                }
            } catch (failure: Exception) {
                dest.deleteRecursively() // only the new folder this call created, never anything that was there
                throw failure as? FileFailure ?: FileFailure(if (failure.isEncrypted()) "ENCRYPTED" else "IO_ERROR",
                    failure.message ?: "Could not extract.")
            }
            store.item(dest)
        }
    }

    private fun <T> open(path: String, block: (ZipFile) -> T): T {
        val f = store.existing(path)
        if (f.isDirectory) throw FileFailure("NOT_A_FILE", "«$path» is a folder.")
        if (!ZipRules.isZip(f.name)) throw FileFailure("NOT_A_ZIP", "Only .zip files can be opened.")
        val zip = try { ZipFile(f) } catch (e: IOException) { throw FileFailure("NOT_A_ZIP", "«${f.name}» is not a readable ZIP.") }
        return zip.use(block)
    }

    private fun Throwable.isEncrypted() = this is ZipException && message.orEmpty().contains("encrypt", ignoreCase = true)

    private fun copy(input: java.io.InputStream, output: java.io.OutputStream, progress: Progress) {
        val buf = ByteArray(64 * 1024)
        while (true) { val n = input.read(buf); if (n < 0) break; output.write(buf, 0, n); progress.bytes += n; progress.check() }
    }
}
