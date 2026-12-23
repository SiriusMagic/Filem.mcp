package com.zirakusa.filem.mcp

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.zirakusa.filem.MainActivity
import com.zirakusa.filem.R
import com.zirakusa.filem.data.FileFailure
import java.io.File

/**
 * What an AI asks waits in the app's private folder ([PendingAsks]) and the phone shows a notification that only opens it
 * in Filem, where the person reads the paths whole and decides. It has no button that acts and carries only a number that
 * means nothing outside, so an app that reads or presses notifications gets nowhere. Without notifications Filem cannot
 * ask, and the tool answers CANNOT_ASK.
 */
object AskNotes {
    const val CHANNEL = "arka_requests"

    fun pending(context: Context) = PendingAsks(File(context.applicationContext.filesDir, "asks.json"))

    fun allowed(context: Context) = NotificationManagerCompat.from(context).areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    /** Saves [c] and posts the question; false (nothing saved) when Filem cannot show notifications. */
    fun post(context: Context, c: Confirm): Boolean {
        val app = context.applicationContext
        if (!allowed(app)) return false
        val asks = pending(app)
        if (!asks.add(c)) throw FileFailure("TOO_MANY", "Too many requests: ${PendingAsks.PENDING} may wait at once and ${PendingAsks.RECENT} be made every ten minutes. Ask the person to answer the ones on the phone.")
        app.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CHANNEL, app.getString(R.string.channel_arka), NotificationManager.IMPORTANCE_HIGH))
        val code = c.id.hashCode()
        val review = PendingIntent.getActivity(app, code, Intent(app, MainActivity::class.java).putExtra(MainActivity.ASK, c.id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val hint = app.getString(R.string.ask_hint)
        val n = NotificationCompat.Builder(app, CHANNEL).setSmallIcon(R.drawable.ic_stat_filem).setContentTitle(title(app, c))
            .setContentText(hint).setStyle(NotificationCompat.BigTextStyle().bigText(hint)).setOnlyAlertOnce(true).setAutoCancel(false)
            .setTimeoutAfter(PendingAsks.TTL_MS).setContentIntent(review).build()
        return try { NotificationManagerCompat.from(app).notify(code, n); true } catch (_: SecurityException) { asks.take(c.id); false }
    }

    /** «Arka quiere mover 3 elementos»: what and how many, never which. */
    fun title(context: Context, c: Confirm): String {
        val n = c.names.size
        fun many(res: Int) = context.resources.getQuantityString(res, n, n)
        return when (c.tool) {
            "files_move" -> many(R.plurals.confirm_move_title)
            "files_copy" -> many(R.plurals.ask_copy_title)
            "files_compress" -> many(R.plurals.ask_compress_title)
            "files_rename" -> context.getString(R.string.ask_rename_title)
            "files_extract" -> context.getString(R.string.ask_extract_title)
            "files_trash_restore" -> context.getString(R.string.ask_restore_title)
            "files_trash_empty" -> context.getString(R.string.confirm_empty_title)
            else -> many(R.plurals.confirm_trash_title)
        }
    }

    fun cancel(context: Context, id: String) = NotificationManagerCompat.from(context).cancel(id.hashCode())
}
