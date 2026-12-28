package com.zirakusa.filem

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.FileProvider
import com.zirakusa.filem.data.FileFailure
import java.io.File

/**
 * «Enviar a otro teléfono»: Filem has no internet permission, and Android asks for it even to talk to the phone next to
 * this one, so Stone Drop sends. It gets to read only what was chosen, only while it is open, and only if it is ours.
 */
object Nearby {
    const val DROP = "com.zirakusa.stone.drop"
    const val STORE = "com.zirakusa.tienda"
    const val ACTION = "com.zirakusa.stone.drop.action.ENVIAR"

    /** Stone Drop on this phone: ready, not there, or an app with its name that we did not sign. */
    enum class Drop { READY, MISSING, FOREIGN }

    fun drop(context: Context): Drop {
        val pm = context.packageManager
        return when (pm.checkSignatures(context.packageName, DROP)) {
            PackageManager.SIGNATURE_MATCH -> if (Intent(ACTION).setPackage(DROP).resolveActivity(pm) != null) Drop.READY else Drop.MISSING
            PackageManager.SIGNATURE_UNKNOWN_PACKAGE -> Drop.MISSING
            else -> Drop.FOREIGN
        }
    }

    /** Opens the Tienda, if it is ours. */
    fun openStore(context: Context): Boolean {
        val pm = context.packageManager
        if (pm.checkSignatures(context.packageName, STORE) != PackageManager.SIGNATURE_MATCH) return false
        return pm.getLaunchIntentForPackage(STORE)?.let { runCatching { context.startActivity(it) }.isSuccess } == true
    }

    fun list(context: Context) = File(context.cacheDir, "nearby/list.txt")
    fun uri(context: Context, f: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.files", f)

    /** The prefix flag makes a folder's grant hold for all it has inside: thousands of grants don't fit in an Intent. */
    fun intent(context: Context, chosen: List<File>): Intent {
        val list = uri(context, list(context))
        return Intent(ACTION).setPackage(DROP).putExtra(Intent.EXTRA_STREAM, list)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)
            .apply { clipData = ClipData.newRawUri("", list).apply { chosen.forEach { addItem(ClipData.Item(uri(context, it))) } } }
    }

    /** What to tell the person when the list could not be made; null when they cancelled it. */
    fun problem(e: Throwable): Int? = when ((e as? FileFailure)?.code) {
        "CANCELLED" -> null
        "TOO_MANY" -> R.string.nearby_too_many
        "NO_ACCESS" -> R.string.nearby_no_access
        else -> R.string.nearby_failed
    }
}
