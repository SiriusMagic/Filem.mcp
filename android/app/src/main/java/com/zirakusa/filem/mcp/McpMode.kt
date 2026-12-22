package com.zirakusa.filem.mcp

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.core.content.edit
import com.zirakusa.filem.BuildConfig
import android.os.Environment
import com.zirakusa.filem.data.FileStore
import com.zirakusa.filem.data.Prefs

/**
 * This app's tools for Arka (Gateway Hub), answered on the phone over Android IPC only (FAMILIA.md §3): no server, port,
 * relay or stored token. [HubLinkProvider] (module `familia` › hub) checks it is Arka, the switch and the signature.
 */
object McpMode {
    /** Called on the main thread after an AI changed files (the open folder reloads). */
    var onChanged: () -> Unit = {}

    private var prefs: android.content.SharedPreferences? = null
    /** The handler's key, made fresh in memory each start: it never leaves the app (Arka is checked by `familia` › hub). */
    private val token = Token(Token.secret())

    fun load(context: Context) {
        if (prefs != null) return
        val app = context.applicationContext
        val p = app.getSharedPreferences("mcp", Context.MODE_PRIVATE)
        prefs = p
        // The old Modo MCP kept a hub token, the relay key and the device id here: gone with it.
        p.edit { listOf("arka", "relay", "device", "redirect", "tokens", "enabled").forEach(::remove) }
        if (store == null) store = { FileStore(Environment.getExternalStorageDirectory()) }
        val favorites = Prefs(app)
        phone = object : Phone {
            override fun favorites() = favorites.starred()
            override fun setFavorite(path: String, on: Boolean) = favorites.setStarred(path, on)
            override fun ask(confirm: Confirm) = ConfirmAsk.post(app, confirm)
        }
    }

    /** Favourites and asking the person on this phone (notifications). */
    private var phone: Phone = Phone.None

    /** The storage the tools see; tests give a temporary folder. */
    internal var store: (() -> FileStore)? = null
    /** Tools call it after a change, on any thread. */
    fun changed() = Handler(Looper.getMainLooper()).post { onChanged() }

    /** One JSON-RPC request from Arka (through [HubLinkProvider]). Null before [load]. */
    fun local(body: String): String? {
        val d = store ?: return null
        return kotlinx.coroutines.runBlocking {
            McpHandler({ listOf(token) }, d, BuildConfig.VERSION_NAME, onChanged = { changed() }, phone = { phone }).handle("POST", "/mcp", mapOf("Authorization" to "Bearer ${token.secret}"), emptyMap(), body).body
        }
    }

}
