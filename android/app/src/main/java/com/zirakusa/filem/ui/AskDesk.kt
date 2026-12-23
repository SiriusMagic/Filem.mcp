package com.zirakusa.filem.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zirakusa.filem.R
import com.zirakusa.filem.data.FileFailure
import com.zirakusa.filem.data.FileStore
import com.zirakusa.filem.data.Progress
import com.zirakusa.filem.mcp.AskLook
import com.zirakusa.filem.mcp.Confirm
import com.zirakusa.filem.mcp.PendingAsks
import com.zirakusa.filem.mcp.paths

/** A question on the screen: what the AI asked and what it would do, both as they were read when it opened. */
class Asked(val confirm: Confirm, val look: AskLook)

/** The AI's questions in the app: open one, and do exactly what was on the screen, once, or nothing. */
class AskDesk(private val state: FilesState, private val store: FileStore) {
    /** Where they wait; null when this screen answers none («Elegir archivo» for another app). */
    var pending: PendingAsks? = null
    var shown by mutableStateOf<Asked?>(null); private set
    /** A question got its answer: its notification goes. */
    var onDecided: (String) -> Unit = {}

    /** Opens the question [id]; one that isn't there never closes the one being read. */
    fun review(id: String) {
        val asks = pending ?: return
        val c = asks.get(id)
        if (c == null) { onDecided(id); if (shown == null) state.notice = Notice(R.string.ask_gone); return }
        state.read {
            val look = runCatching { AskLook.of(c, store) }.getOrNull()
            if (look == null) { asks.take(id); onDecided(id); state.notice = Notice(R.string.ask_gone) }
            else if (shown == null || shown?.confirm?.id == id) shown = Asked(c, look)
        }
    }
    /** Not now: it stays in its notification. */
    fun close() { shown = null }

    /** The person's answer to [shown]. */
    fun decide(yes: Boolean) {
        val seen = shown ?: return
        shown = null; onDecided(seen.confirm.id)
        val c = pending?.take(seen.confirm.id)
        if (!yes) return
        if (c == null || !c.same(seen.confirm)) { state.notice = Notice(R.string.ask_gone); return }
        state.work { p: Progress ->
            try { AskLook.run(c, seen.look, store, p) }
            catch (e: FileFailure) { if (e.code != "CHANGED") throw e; state.notice = Notice(R.string.ask_changed); return@work }
            if (c.tool in GONE) state.forget(c.paths)
            state.notice = Notice(R.string.ask_done)
        }
    }

    private companion object { val GONE = setOf("files_trash", "files_move", "files_rename") }
}
