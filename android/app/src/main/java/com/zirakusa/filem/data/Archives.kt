package com.zirakusa.filem.data

import java.io.File

/**
 * One entry inside an archive, as «Ver contenido» and `files_archive_list` show it. [size] and [compressed] are -1 when
 * the archive does not say. [safe] false: it would never be extracted.
 */
data class ArchiveEntry(val name: String, val isDir: Boolean, val size: Long, val compressed: Long, val modified: Long, val safe: Boolean)

/**
 * «Comprimir» (ZIP), «Extraer» and «Ver contenido» (ZIP, 7z, TAR and what [ZipRules.opens] says), done by [Motor].
 * Nothing is ever overwritten: a new ZIP or a new folder gets " (1)"; inside the new folder, a repeated entry is
 * numbered too. Extracting refuses entries that would leave the folder (zip-slip), makes no links, and stops at
 * [ZipRules.MAX_ENTRIES], [ZipRules.MAX_TOTAL], the free space or what inflates past [ZipRules.MAX_RATIO].
 */
class Archives(private val store: FileStore) {

    fun list(path: String): List<ArchiveEntry> = Motor.look(archive(path))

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
        Motor.compress(sources.map { s -> s to FileRules.uniqueName(s.name) { it.lowercase() in tops }.also { tops += it.lowercase() } },
            target, ZipRules.LEVEL, progress)
        return store.item(target)
    }

    /**
     * Extracts the archive at [path] into a new folder named after it, inside [to] (default: next to it). Returns the
     * new folder. Those with a password are refused (ENCRYPTED).
     */
    fun extract(path: String, to: String? = null, progress: Progress = Progress()): FileItem {
        val archive = archive(path)
        val parent = to?.let { store.file(it) } ?: archive.parentFile!!
        if (!parent.isDirectory) throw FileFailure("NOT_FOUND", "Nothing at «$to».")
        val dest = File(parent, FileRules.uniqueName(ZipRules.folderFor(archive.name)) { File(parent, it).exists() })
        if (!dest.mkdirs()) throw FileFailure("IO_ERROR", "Could not create «${dest.name}».")
        try { Motor.extract(archive, dest, progress) } catch (e: FileFailure) {
            dest.deleteRecursively() // only the new folder this call created, never anything that was there
            throw e
        }
        return store.item(dest)
    }

    private fun archive(path: String): File {
        val f = store.existing(path)
        if (f.isDirectory) throw FileFailure("NOT_A_FILE", "«$path» is a folder.")
        if (!ZipRules.opens(f.name)) throw FileFailure("NOT_A_ZIP", "Only ZIP, 7z and TAR files can be opened (not RAR).")
        return f
    }
}
