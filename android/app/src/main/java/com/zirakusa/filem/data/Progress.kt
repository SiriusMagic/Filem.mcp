package com.zirakusa.filem.data

/**
 * How far a long job (copy, move, compress, extract) has gone, read by the screen while it runs, and its «Cancelar».
 * Cancelling stops what is left; what is already done stays.
 */
class Progress {
    @Volatile var bytes = 0L
    @Volatile var totalBytes = 0L
    @Volatile var items = 0
    @Volatile var totalItems = 0
    @Volatile var cancelled = false

    /** The engine ([Motor]) tells how it goes, about 16 times a second; false: stop. Called by its name from Rust. */
    @JvmName("avance") internal fun avance(bytes: Long, totalBytes: Long, items: Long, totalItems: Long): Boolean {
        this.bytes = bytes; this.totalBytes = totalBytes; this.items = items.toInt(); this.totalItems = totalItems.toInt()
        return !cancelled
    }

    fun check() { if (cancelled) throw FileFailure("CANCELLED", "Cancelled.") }

    /** 0–1, or null while the total is not known. */
    val fraction: Float? get() = if (totalBytes > 0) (bytes.toFloat() / totalBytes).coerceIn(0f, 1f) else null
}
