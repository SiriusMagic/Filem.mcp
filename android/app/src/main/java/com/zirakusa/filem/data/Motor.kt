package com.zirakusa.filem.data

import java.io.File
import java.nio.ByteBuffer

/**
 * The Rust engine (`android/motor`): reading folders, searching, copies, compressing and extracting, on every core. It
 * has no rules of its own about where one may go: every path given to it already passed [FileStore.file]. Kotlin asks
 * and waits; the engine tells [Progress] how it goes and stops when it is cancelled.
 */
internal object Motor {
    init { System.loadLibrary("filem_motor") }

    @JvmStatic private external fun lista(raiz: ByteArray, modo: Int, ruta: ByteArray): ByteArray?
    @JvmStatic private external fun busca(raiz: ByteArray, modo: Int, bajo: ByteArray, palabras: ByteArray, extensiones: ByteArray, conExt: Boolean,
        bytes: Long, desde: Long, hasta: Long, orden: Int, cuantos: Int, tope: Int, progreso: Progress?): ByteArray?
    @JvmStatic private external fun suma(raiz: ByteArray, modo: Int, bajo: ByteArray, grupos: ByteArray): ByteArray?
    @JvmStatic private external fun repetidos(raiz: ByteArray, modo: Int, cuantos: Int, tope: Int, progreso: Progress?): ByteArray?
    @JvmStatic private external fun comprime(de: ByteArray, nombres: ByteArray, a: ByteArray, nivel: Int, progreso: Progress?): ByteArray?
    @JvmStatic private external fun mira(de: ByteArray, cosas: Long, bytes: Long, veces: Long): ByteArray?
    @JvmStatic private external fun extrae(de: ByteArray, a: ByteArray, cosas: Long, bytes: Long, veces: Long, libres: Long, progreso: Progress?): ByteArray?
    @JvmStatic private external fun segura(nombre: ByteArray): ByteArray?

    /** Where to look and what may be seen; the same rules as [FileStore]. */
    class Place(root: File, hidden: Boolean, guarded: Boolean) {
        val root = root.canonicalPath.utf8()
        val mode = (if (hidden) 1 else 0) or (if (guarded) 2 else 0)
    }
    enum class Order { NEWEST, OLDEST, BIGGEST }

    fun list(at: Place, dir: String): List<FileItem> = items(ok(lista(at.root, at.mode, dir.utf8())))

    /** Files under [under]; [extensions] null: any. [near] forgives one mistake in each long word. */
    fun search(at: Place, under: List<String>, words: String = "", extensions: Set<String>? = null, minBytes: Long = 0, since: Long = 0,
        until: Long = Long.MAX_VALUE, order: Order = Order.NEWEST, limit: Int, maxVisited: Int, progress: Progress? = null, near: Boolean = false): List<FileItem> =
        if (under.isEmpty()) emptyList() else items(ok(busca(at.root, at.mode or (if (near) 4 else 0), under.joined(), words.utf8(), extensions.orEmpty().joinToString(" ").utf8(),
            extensions != null, minBytes, since, until, order.ordinal, limit, maxVisited, progress)))

    /** Bytes and files of each group of extensions and, last, of everything. */
    fun totals(at: Place, under: List<String>, groups: List<Set<String>>): List<Pair<Long, Int>> {
        if (under.isEmpty()) return List(groups.size + 1) { 0L to 0 }
        val b = ok(suma(at.root, at.mode, under.joined(), groups.map { it.joinToString(" ") }.joined()))
        return List(groups.size + 1) { b.long to b.long.toInt() }
    }

    fun duplicates(at: Place, limit: Int, maxVisited: Int, progress: Progress): List<DuplicateGroup> {
        val b = ok(repetidos(at.root, at.mode, limit, maxVisited, progress)); val out = ArrayList<DuplicateGroup>()
        while (b.hasRemaining()) {
            val hash = ByteArray(32).also { b.get(it) }.joinToString("") { "%02x".format(it) }
            val files = List(b.int) { item(b) }
            out += DuplicateGroup(hash, files[0].size, files)
        }
        return out
    }

    /** [sources]: what goes in and the name it takes. [target] must not exist; on failure it is not left behind. */
    fun compress(sources: List<Pair<File, String>>, target: File, level: Int, progress: Progress) {
        ok(comprime(sources.map { it.first.canonicalPath }.joined(), sources.map { it.second }.joined(), target.canonicalPath.utf8(), level, progress))
    }

    fun look(archive: File): List<ArchiveEntry> {
        val b = ok(mira(archive.canonicalPath.utf8(), ZipRules.MAX_ENTRIES.toLong(), ZipRules.MAX_TOTAL, ZipRules.MAX_RATIO.toLong()))
        val out = ArrayList<ArchiveEntry>()
        while (b.hasRemaining()) {
            val dir = b.get() == 1.toByte(); val size = b.long; val packed = b.long; val time = b.long; val name = text(b)
            out += ArchiveEntry(name, dir, size, packed, time, ZipRules.safeEntry(name) != null)
        }
        return out
    }

    /** Into [folder], just made by the caller, who removes it if this fails. */
    fun extract(archive: File, folder: File, progress: Progress) {
        ok(extrae(archive.canonicalPath.utf8(), folder.canonicalPath.utf8(), ZipRules.MAX_ENTRIES.toLong(), ZipRules.MAX_TOTAL, ZipRules.MAX_RATIO.toLong(), folder.freeSpace, progress))
    }

    /** What the engine makes of an entry's name; the same as [ZipRules.safeEntry] (a test compares them). */
    fun safeEntry(name: String): String? = segura(name.utf8())!!.let { if (it[0] == 0.toByte()) String(it, 1, it.size - 1, Charsets.UTF_8) else null }

    private fun String.utf8() = toByteArray(Charsets.UTF_8)
    private fun List<String>.joined() = joinToString("\u0000").utf8()

    private fun ok(answer: ByteArray?): ByteBuffer {
        val b = ByteBuffer.wrap(answer ?: throw FileFailure("IO_ERROR", "Out of memory."))
        if (b.get() == 0.toByte()) return b
        val (code, message) = String(b.array(), 1, b.array().size - 1, Charsets.UTF_8).split('\u0000', limit = 2)
        throw FileFailure(code, message)
    }
    private fun text(b: ByteBuffer): String { val n = b.int; return String(b.array(), b.position(), n, Charsets.UTF_8).also { b.position(b.position() + n) } }
    private fun item(b: ByteBuffer): FileItem {
        val dir = b.get() == 1.toByte(); val size = b.long; val time = b.long; val inside = b.int; val path = text(b)
        return FileItem(path, path.substringAfterLast('/'), dir, size, time, inside)
    }
    private fun items(b: ByteBuffer): List<FileItem> { val out = ArrayList<FileItem>(); while (b.hasRemaining()) out += item(b); return out }
}
