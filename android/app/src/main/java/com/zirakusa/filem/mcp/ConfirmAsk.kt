package com.zirakusa.filem.mcp

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.Handler
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.zirakusa.filem.R
import com.zirakusa.filem.data.FileStore
import java.io.File

/**
 * files_trash, files_move and files_trash_empty never act on their own: they post «Arka quiere…» on the phone with a
 * «Confirmar» button, and only that tap (the person's) does it ([ConfirmReceiver]: not exported, reached only through
 * this immutable PendingIntent). The question waits in the app's private folder ([PendingAsks]) for 15 minutes. Without
 * notifications Filem cannot ask, and the tool answers CANNOT_ASK.
 */
object ConfirmAsk {
    const val ACTION = "com.zirakusa.filem.action.CONFIRM"
    const val EXTRA_ID = "com.zirakusa.filem.CONFIRM_ID"
    const val CHANNEL = "arka_requests"
    private const val TAG = "confirm"
    private const val SHOWN = 5

    fun pending(context: Context) = PendingAsks(File(context.applicationContext.filesDir, "mcp_pending.json"))

    fun allowed(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        val granted = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return granted && manager.areNotificationsEnabled()
    }

    /** Saves [c] and posts the question; false (nothing saved) when Filem cannot show notifications. */
    fun post(context: Context, c: Confirm): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        if (!allowed(context)) return false
        manager.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.channel_arka), NotificationManager.IMPORTANCE_HIGH))
        pending(context).add(c)
        val confirm = PendingIntent.getBroadcast(context, c.id.hashCode(),
            Intent(context, ConfirmReceiver::class.java).setAction(ACTION).putExtra(EXTRA_ID, c.id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val res = context.resources
        val title = when (c.tool) {
            "files_move" -> res.getQuantityString(R.plurals.confirm_move_title, c.names.size, c.names.size)
            "files_trash_empty" -> context.getString(R.string.confirm_empty_title)
            else -> res.getQuantityString(R.plurals.confirm_trash_title, c.names.size, c.names.size)
        }
        val list = c.names.take(SHOWN).joinToString("\n") { shortPath(it) } + if (c.names.size > SHOWN) "\n…" else ""
        val text = listOfNotNull(list, c.target?.let { context.getString(R.string.confirm_move_to, it) },
            context.getString(if (c.tool == "files_trash_empty") R.string.confirm_forever else R.string.confirm_note)).joinToString("\n")
        @Suppress("MissingPermission") // checked in allowed()
        manager.notify(TAG, c.id.hashCode(), NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_stat_filem)
            .setContentTitle(title).setContentText(list.substringBefore('\n')).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .addAction(0, context.getString(R.string.confirm), confirm).setAutoCancel(true).build())
        return true
    }

    /** "/Download/…/viaje/foto.jpg": the whole relative path (two files with one name can be told apart), at most [PATH_SHOWN] characters, the end kept. */
    internal fun shortPath(path: String): String = "/" + if (path.length <= PATH_SHOWN) path else "…" + path.takeLast(PATH_SHOWN - 1)
    private const val PATH_SHOWN = 80

    internal fun cancel(context: Context, id: String) = context.getSystemService(NotificationManager::class.java)?.cancel(TAG, id.hashCode())

    /** The storage the confirmed action runs on; tests give a temporary folder. */
    internal var store: (Context) -> FileStore = { FileStore(Environment.getExternalStorageDirectory()) }
}

/** «Confirmar» in [ConfirmAsk]'s notification: the person agreed, so the asked action runs once (off the main thread). */
class ConfirmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ConfirmAsk.ACTION) return
        val id = intent.getStringExtra(ConfirmAsk.EXTRA_ID) ?: return
        val c = ConfirmAsk.pending(context).take(id) ?: run { ConfirmAsk.cancel(context, id); return }
        ConfirmAsk.cancel(context, id)
        val done: PendingResult? = goAsync() // null only when called directly (tests)
        val app = context.applicationContext
        Thread {
            try { runCatching { MoreTools.confirmed(c, ConfirmAsk.store(app)) }; Handler(app.mainLooper).post { McpMode.onChanged() } }
            finally { done?.finish() }
        }.start()
    }

    /** The same, waiting for it (tests). */
    internal fun runNow(context: Context, id: String) = ConfirmAsk.pending(context).take(id)?.let {
        ConfirmAsk.cancel(context, id); MoreTools.confirmed(it, ConfirmAsk.store(context.applicationContext))
    }
}
