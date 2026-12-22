package com.zirakusa.filem.mcp

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom

/**
 * Something an AI asked that changes files for good or takes them away (send to the trash, move, empty the trash).
 * Nothing happens until the person taps «Confirmar» in the notification on the phone ([ConfirmAsk]).
 * [names] are what the person reads; [target] the destination folder of a move.
 */
data class Confirm(val id: String, val tool: String, val args: JSONObject, val names: List<String>, val target: String?, val at: Long) {
    fun json(): JSONObject = JSONObject().put("id", id).put("tool", tool).put("args", args).put("names", JSONArray(names))
        .put("target", target ?: JSONObject.NULL).put("at", at)

    companion object {
        fun id(): String = ByteArray(12).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
        fun from(o: JSONObject) = Confirm(o.getString("id"), o.getString("tool"), o.getJSONObject("args"),
            o.getJSONArray("names").let { a -> (0 until a.length()).map { a.getString(it) } },
            o.optString("target").takeIf { !o.isNull("target") && it.isNotEmpty() }, o.getLong("at"))
    }
}

/** What the tools need from the phone besides the files: «Favoritos» and asking the person. Tests give a fake. */
interface Phone {
    fun favorites(): Set<String>
    fun setFavorite(path: String, on: Boolean)
    /** Saves [confirm] and posts the question on the phone; false when it cannot (notifications off or not allowed). */
    fun ask(confirm: Confirm): Boolean

    /** No phone (some tests): no favourites and nobody to ask, so nothing that needs the person ever runs. */
    object None : Phone {
        override fun favorites() = emptySet<String>()
        override fun setFavorite(path: String, on: Boolean) = Unit
        override fun ask(confirm: Confirm) = false
    }
}

/**
 * The questions waiting for the person, in the app's private folder (never on the shared storage, so no other app can
 * add one). Each one is used once and expires after [TTL_MS].
 */
class PendingAsks(private val file: File, private val now: () -> Long = System::currentTimeMillis) {
    fun add(confirm: Confirm) = synchronized(LOCK) { save(alive() + confirm) }

    /** The question [id], removed so it can never run twice; null when unknown or expired. */
    fun take(id: String): Confirm? = synchronized(LOCK) {
        val all = alive()
        val found = all.firstOrNull { it.id == id } ?: return null
        save(all - found)
        found
    }

    private fun alive(): List<Confirm> = runCatching {
        val a = JSONArray(file.readText())
        (0 until a.length()).map { Confirm.from(a.getJSONObject(it)) }
    }.getOrDefault(emptyList()).filter { now() - it.at in 0..TTL_MS }

    private fun save(list: List<Confirm>) {
        file.parentFile?.mkdirs()
        file.writeText(JSONArray(list.map { it.json() }).toString())
    }

    companion object {
        const val TTL_MS = 15 * 60_000L
        /** One lock for every instance: [ConfirmAsk.pending] makes a new one each time, on the same file. */
        private val LOCK = Any()
    }
}
