package com.zirakusa.filem

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.Settings
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.zirakusa.filem.data.FileItem
import com.zirakusa.filem.data.FileStore
import com.zirakusa.filem.data.Freshness
import com.zirakusa.filem.data.NearbyList
import com.zirakusa.filem.data.Opener
import com.zirakusa.filem.data.Openers
import com.zirakusa.filem.data.Prefs
import com.zirakusa.filem.data.ZipRules
import com.zirakusa.familia.hub.HubAsk
import com.zirakusa.familia.hub.HubIpc
import com.zirakusa.filem.mcp.AskNotes
import com.zirakusa.filem.mcp.McpMode
import com.zirakusa.filem.ui.Actions
import com.zirakusa.filem.ui.FilemApp
import com.zirakusa.filem.ui.FilesState
import com.zirakusa.filem.ui.Screen
import com.zirakusa.filem.ui.screens.DropNeeded
import com.zirakusa.filem.ui.screens.OpenWithDialog
import com.zirakusa.filem.ui.screens.PermissionScreen
import com.zirakusa.filem.ui.theme.FilemTheme
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import android.content.Context
import com.zirakusa.familia.Languages

/** Asks for «Acceso a todos los archivos», then shows Filem; opens and shares files with other apps; starts Modo MCP. */
open class MainActivity : ComponentActivity(), Actions {
    /** Ajustes › Idioma (family module, as in Stone). */
    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(Languages.wrap(newBase))

    /** «Elegir archivo» for another app (see [PickActivity]): the type asked for, or null when Filem is just open. */
    protected open val pickType: String? = null
    private var granted by mutableStateOf(false)
    private lateinit var state: FilesState
    /** An APK tapped while Filem could not install apps yet: it opens when the user comes back from the setting. */
    private var pendingApk: FileItem? = null
    /** «Abrir con…» on screen: the file, its type and the apps that can open it. */
    private var opening by mutableStateOf<Triple<FileItem, String, List<Opener>>?>(null)
    /** «Enviar a otro teléfono» without Stone Drop: what is wrong. */
    private var dropNeeded by mutableStateOf<Nearby.Drop?>(null)
    private val root: File get() = Environment.getExternalStorageDirectory()
    /** Android 8–10: the classic storage permissions. */
    private val legacy = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = hasPermission(); if (granted) state.refresh()
    }
    /** Android 13+: notifications, asked once, so Arka's questions (trash, move, empty the trash) can reach the person. */
    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    private lateinit var prefs: Prefs

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppIcon.load(this)
        enableEdgeToEdge()
        val store = FileStore(root)
        prefs = Prefs(this)
        state = FilesState(store, prefs, lifecycleScope)
        if (intent?.action == ACTION_SEARCH) state.go(Screen.Search())
        McpMode.onChanged = { state.refresh() }
        // Listens for the whole life of the screen, but only reads files when it is visible (see schedule).
        contentResolver.registerContentObserver(MediaStore.Files.getContentUri("external"), true, watcher)
        McpMode.load(this)
        if (pickType == null) {
            state.asks.pending = AskNotes.pending(this)
            state.asks.onDecided = { id -> AskNotes.cancel(this, id) }
            asked(intent)
        }
        pickType?.let { state.message = getString(R.string.pick_hint) }
        lifecycleScope.launch(Dispatchers.IO) { runCatching { store.emptyTrash(olderThanDays = 30) } }
        setContent {
            FilemTheme {
                if (granted) FilemApp(state, this, ::finish) else PermissionScreen(::askPermission)
                opening?.let { (item, type, apps) ->
                    OpenWithDialog(item.name, apps, Openers.ours(type), onPick = { app ->
                        opening = null
                        try { startActivity(view(item, type).setClassName(app.packageName, app.activity)) } catch (_: Exception) { chooser(item, type) }
                    }, onOthers = { opening = null; chooser(item, type) }, onDismiss = { opening = null })
                }
                dropNeeded?.let { why ->
                    DropNeeded(why == Nearby.Drop.FOREIGN, onDismiss = { dropNeeded = null }, onStore = {
                        dropNeeded = null
                        if (!Nearby.openStore(this)) Toast.makeText(this, R.string.nearby_no_store, Toast.LENGTH_LONG).show()
                    })
                }
            }
        }
    }

    /**
     * From Filem's own notifications: an AI's question, or Arka's wish to connect. Any app can open this activity: what it
     * brings only opens a page, never answers a question or turns anything on.
     */
    private fun asked(intent: Intent?) {
        intent?.getStringExtra(ASK)?.let { id -> intent.removeExtra(ASK); state.asks.review(id); return }
        if (HubAsk.opens(intent)) { intent?.removeExtra(HubAsk.OPEN); state.openHub = true; if (state.screen != Screen.Settings) state.go(Screen.Settings) }
    }

    private val freshness = Freshness()
    private var waiting: Job? = null
    /** Android's note that files changed (MediaStore): free while nothing is written. */
    private val watcher = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) { freshness.changed(); schedule() }
    }

    /** Reads again when something changed and Filem is on screen; one read for many changes in a row. */
    private fun schedule() {
        if (!granted || waiting?.isActive == true) return
        val wait = freshness.next(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED), SystemClock.elapsedRealtime()) ?: return
        waiting = lifecycleScope.launch {
            delay(wait)
            freshness.refreshed(SystemClock.elapsedRealtime())
            state.refreshQuietly()
        }
    }

    override fun onStart() { super.onStart(); schedule() }

    /** «Buscar archivos» (the icon's shortcut) while Filem is already open. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (pickType == null) asked(intent)
        if (intent.action == ACTION_SEARCH && state.screen != Screen.Search()) state.go(Screen.Search())
    }

    override fun onDestroy() { contentResolver.unregisterContentObserver(watcher); super.onDestroy() }

    override fun onResume() {
        super.onResume()
        HubIpc.refresh()
        val now = hasPermission()
        if (now && !granted) state.refresh()
        granted = now
        pendingApk?.let { apk -> pendingApk = null; if (packageManager.canRequestPackageInstalls()) install(apk) }
        if (now && pickType == null && Build.VERSION.SDK_INT >= 33 && !prefs.askedNotifications &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            prefs.askedNotifications = true
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun hasPermission() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager()
        else checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    private fun askPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val app = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, "package:$packageName".toUri())
            try { startActivity(app) } catch (_: ActivityNotFoundException) { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
        } else legacy.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE))
    }

    private fun uri(path: String) = FileProvider.getUriForFile(this, "$packageName.files", File(root, path))
    private fun mime(name: String) = name.substringAfterLast('.', "").lowercase().let {
        Openers.mime(it, MimeTypeMap.getSingleton().getMimeTypeFromExtension(it))
    }
    private fun view(item: FileItem, type: String) = Intent(Intent.ACTION_VIEW).setDataAndType(uri(item.path), type)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

    /** Apps that open this type (visible through the manifest's <queries>), ours first. */
    private fun openers(intent: Intent, type: String): List<Opener> {
        val found = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            packageManager.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
            else @Suppress("DEPRECATION") packageManager.queryIntentActivities(intent, 0)
        return Openers.order(found.map {
            Opener(it.activityInfo.packageName, it.activityInfo.name, it.loadLabel(packageManager).toString(),
                runCatching { it.loadIcon(packageManager) }.getOrNull())
        }, type, packageName)
    }

    /** Android's own chooser («Otras apps»). */
    private fun chooser(item: FileItem, type: String) {
        try { startActivity(Intent.createChooser(view(item, type), item.name)) }
        catch (_: ActivityNotFoundException) { Toast.makeText(this, R.string.no_app, Toast.LENGTH_SHORT).show() }
    }

    /** «Abrir con…»: our apps for that type first (Stone Video, Stone, Luma, Notas), then the rest; APKs install; ZIPs open inside. */
    override fun open(item: FileItem) {
        pickType?.let { wanted -> deliver(item, wanted); return }
        if (item.extension == "apk") { install(item); return }
        if (ZipRules.opens(item.name)) { state.go(Screen.Archive(item.path)); return } // «Ver contenido», «Extraer»
        val type = mime(item.name)
        val apps = runCatching { openers(view(item, type), type) }.getOrDefault(emptyList())
        if (apps.isEmpty()) chooser(item, type) else opening = Triple(item, type, apps)
    }

    /** «Elegir archivo»: hands the tapped file back to the app that asked (read once), if it is of the type it wants. */
    private fun deliver(item: FileItem, wanted: String) {
        val type = mime(item.name)
        if (!Openers.matches(type, wanted)) { Toast.makeText(this, R.string.pick_wrong_type, Toast.LENGTH_SHORT).show(); return }
        val uri = uri(item.path)
        setResult(RESULT_OK, Intent().setDataAndType(uri, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .apply { clipData = ClipData.newRawUri(item.name, uri) })
        finish()
    }

    /** «Elegir» with several marked: the files of the type asked go back together (read once); folders are skipped. */
    override fun pick(paths: List<String>) {
        val wanted = pickType ?: return
        val files = paths.filter { File(root, it).isFile && Openers.matches(mime(it.substringAfterLast('/')), wanted) }
        if (files.isEmpty()) { Toast.makeText(this, R.string.pick_wrong_type, Toast.LENGTH_SHORT).show(); return }
        val uris = files.map(::uri)
        val clip = ClipData.newRawUri(files[0].substringAfterLast('/'), uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        setResult(RESULT_OK, Intent().setDataAndType(uris[0], if (files.size == 1) mime(files[0]) else wanted)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = clip })
        finish()
    }

    /** Tapping an APK installs it with the phone's installer; the first time Android asks to allow Filem. */
    private fun install(item: FileItem) {
        if (!packageManager.canRequestPackageInstalls()) {
            pendingApk = item
            Toast.makeText(this, R.string.install_allow, Toast.LENGTH_LONG).show()
            try { startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:$packageName".toUri())) }
            catch (_: ActivityNotFoundException) { pendingApk = null }
            return
        }
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri(item.path), Openers.APK_MIME)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try { startActivity(intent) } catch (_: ActivityNotFoundException) { Toast.makeText(this, R.string.no_app, Toast.LENGTH_SHORT).show() }
    }

    override fun share(paths: List<String>) {
        val files = paths.filter { File(root, it).isFile }
        if (files.isEmpty()) { Toast.makeText(this, R.string.share_folders, Toast.LENGTH_SHORT).show(); return }
        val uris = ArrayList(files.map(::uri))
        val intent = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0]).setType(mime(files[0]))
            else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris).setType("*/*")
        intent.clipData = ClipData.newRawUri("", uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        startActivity(Intent.createChooser(intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
    }

    override val canSend get() = pickType == null

    /** Files and whole folders to another phone: the list is made off the main thread, then Stone Drop opens with it. */
    override fun send(paths: List<String>) {
        val drop = Nearby.drop(this)
        if (drop != Nearby.Drop.READY) { dropNeeded = drop; return }
        state.work { progress ->
            try {
                val chosen = NearbyList.write(FileStore(root), paths, Nearby.list(this), progress) { Nearby.uri(this, it) }
                progress.check()
                runOnUiThread { hand(chosen) }
            } catch (e: Exception) { Nearby.problem(e)?.let { runOnUiThread { state.message = getString(it) } } }
        }
    }

    private fun hand(chosen: List<File>) {
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return // the person left: nothing opens on its own
        try { startActivity(Nearby.intent(this, chosen)) }
        catch (_: RuntimeException) { state.message = getString(R.string.nearby_failed) } // gone meanwhile, or too much for an Intent
    }

    /** «Modo MCP» in Ajustes: it is turned on, allowed on the phone and given tokens in Arka, so this opens Arka. */
    override fun openArka() {
        val open = packageManager.getLaunchIntentForPackage("com.zirakusa.gatewayhub")
        if (open != null) startActivity(open) else Toast.makeText(this, R.string.mcp_no_arka, Toast.LENGTH_LONG).show()
    }

    companion object {
        /** What an AI asked, to read and decide ([com.zirakusa.filem.mcp.PendingAsks]). */
        const val ASK = "ask"
    }
}

/**
 * «Elegir archivo» (ACTION_GET_CONTENT): Reloj's «Añadir nuevo», or any app, opens Filem to pick a file. Same
 * screens; tapping a file of the type asked returns it and closes. With EXTRA_ALLOW_MULTIPLE, a long press marks several
 * and «Elegir» returns them all. A separate activity, so the answer reaches the app.
 */
class PickActivity : MainActivity() {
    override val pickType: String get() = intent?.type ?: "*/*"
    override val pickMany: Boolean get() = intent?.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false) == true
}

/** The «Buscar archivos» shortcut (res/xml/shortcuts.xml). */
const val ACTION_SEARCH = "com.zirakusa.filem.action.SEARCH"
