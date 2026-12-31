package com.zirakusa.filem.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zirakusa.filem.R
import com.zirakusa.filem.data.ArchiveEntry
import com.zirakusa.filem.data.Archives
import com.zirakusa.filem.data.Category
import com.zirakusa.filem.data.CleanKind
import com.zirakusa.filem.data.Cleanup
import com.zirakusa.filem.data.CleanupRules
import com.zirakusa.filem.data.DuplicateGroup
import com.zirakusa.filem.data.FileFailure
import com.zirakusa.filem.data.Progress
import com.zirakusa.filem.data.FileItem
import com.zirakusa.filem.data.FileRules
import com.zirakusa.filem.data.FileStore
import com.zirakusa.filem.data.Prefs
import com.zirakusa.filem.data.RecentGroup
import com.zirakusa.filem.data.RecentRules
import com.zirakusa.filem.data.Sort
import com.zirakusa.filem.data.TrashEntry
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where the user is. Browse and the lists keep their own place in the back stack; the two tabs are its bottom. */
sealed interface Screen {
    data object Navigator : Screen
    data object Recent : Screen
    data class Browse(val path: String) : Screen
    data class CategoryList(val category: Category) : Screen
    data object Starred : Screen
    /** «Buscar»: everywhere, or only inside the folder [under] when it was opened from one. */
    data class Search(val under: String = "") : Screen
    data object Trash : Screen
    data object Settings : Screen
    /** «Almacenamiento»: what takes the space and the «Liberar espacio» lists. */
    data object Storage : Screen
    data class Clean(val kind: CleanKind) : Screen
    /** Inside a ZIP, at folder [inside] ("" = its top). */
    data class Archive(val path: String, val inside: String = "") : Screen
}

/** A short note for the person, in their language (the screen turns [res] into text with [arg]). */
data class Notice(val res: Int, val arg: String = "")

/** Copy or move waiting for «Pegar aquí». */
data class Clip(val paths: List<String>, val move: Boolean)

/** The only owner of Filem's screen state. Screens only draw it and call these functions. */
class FilesState(val store: FileStore, private val prefs: Prefs?, private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO, private val now: () -> Long = System::currentTimeMillis) {
    private val stack = ArrayDeque<Screen>()
    var screen by mutableStateOf<Screen>(Screen.Navigator); private set
    /** «Buscar» found nothing with the words as typed, and these are alike. */
    var similar by mutableStateOf(false); private set
    var items by mutableStateOf(emptyList<FileItem>()); private set
    var loading by mutableStateOf(false); private set
    var grid by mutableStateOf(prefs?.grid ?: false); private set
    var sort by mutableStateOf(prefs?.sort ?: Sort()); private set
    var selection by mutableStateOf(emptySet<String>())
    var clip by mutableStateOf<Clip?>(null)
    var message by mutableStateOf<String?>(null)
    /** The screen could not be read (a folder moved or deleted, no access): it shows what happened, Volver and Reintentar. */
    var loadFailed by mutableStateOf(false); private set
    /** «Reciente»: the files of the last 30 days, the type filter and the open groups. */
    var recents by mutableStateOf(emptyList<FileItem>()); private set
    var recentFilter by mutableStateOf<Category?>(null); private set
    var expanded by mutableStateOf(setOf(RecentGroup.TODAY)); private set
    var history by mutableStateOf(prefs?.history ?: emptyList()); private set
    var space by mutableStateOf(0L to 0L); private set
    var trash by mutableStateOf(emptyList<TrashEntry>()); private set
    var starred by mutableStateOf(prefs?.starred() ?: emptySet()); private set
    var showHidden by mutableStateOf(prefs?.showHidden ?: false); private set
    var notice by mutableStateOf<Notice?>(null)
    /** «Almacenamiento»: size and count per category, and the totals of «Archivos grandes» and «Archivos antiguos». */
    var breakdown by mutableStateOf(emptyMap<Category, Pair<Long, Int>>()); private set
    var cleanTotals by mutableStateOf(emptyMap<CleanKind, Pair<Long, Int>>()); private set
    var largeMb by mutableIntStateOf(prefs?.largeMb ?: CleanupRules.LARGE_DEFAULT_MB); private set
    var oldDays by mutableIntStateOf(prefs?.oldDays ?: CleanupRules.OLD_DEFAULT_DAYS); private set
    var dupes by mutableStateOf(emptyList<DuplicateGroup>()); private set
    var archive by mutableStateOf(emptyList<ArchiveEntry>()); private set
    /** «Recibido»: only what came from WhatsApp, Telegram, Bluetooth or Descargas (null: everything). */
    var receivedSource by mutableStateOf<String?>(null); private set
    /** A copy, move, compress or extract running: its progress and «Cancelar». */
    var job by mutableStateOf<Progress?>(null); private set
    private val cleanup = Cleanup(store, now)

    /** What the open list shows: «Recibido» filtered by [receivedSource]. */
    val shown: List<FileItem> get() = receivedSource?.takeIf { (screen as? Screen.CategoryList)?.category == Category.RECEIVED }
        ?.let { src -> items.filter { FileRules.receivedSource(it.path) == src } } ?: items

    /** What an AI asked, to read and decide: on a store as closed as the AI's. */
    val asks = AskDesk(this, FileStore(store.root, guarded = true, now))
    /** Ajustes opens on «Conexión IPC con Gateway Hub» (from the notification Arka's request leaves). */
    var openHub by mutableStateOf(false)

    init { store.showHidden = showHidden }

    /** The names in the open folder, so «Carpeta nueva» and «Cambiar nombre» can say «ya existe» under the field. */
    val names: List<String> get() = if (screen is Screen.Browse) items.map { it.name } else emptyList()

    val title: String get() = (screen as? Screen.Browse)?.path?.substringAfterLast('/').orEmpty()

    val recentGroups: Map<RecentGroup, List<FileItem>>
        get() = RecentRules.group(recents.filter { recentFilter == null || it.category == recentFilter }, now())

    /** The bottom bar: «Reciente» or «Navegador», with an empty back stack. */
    fun tab(next: Screen) {
        if (screen == next) return
        stack.clear(); screen = next; selection = emptySet(); refresh()
    }

    fun go(next: Screen) {
        stack.addLast(screen); screen = next; selection = emptySet(); items = emptyList(); receivedSource = null; refresh()
    }
    fun open(item: FileItem) = go(Screen.Browse(item.path))

    /** Back: leaves selection first, then the previous screen, then «Reciente» goes to «Navegador». False at the end. */
    fun back(): Boolean {
        if (selection.isNotEmpty()) { selection = emptySet(); return true }
        screen = stack.removeLastOrNull() ?: if (screen == Screen.Recent) Screen.Navigator else return false
        refresh(); return true
    }

    fun refresh() = run(reload = false) { loadScreen() }

    /** The same, without the loading bar and keeping the selection: after Android said files changed. */
    fun refreshQuietly() = run(reload = false, quiet = true) { loadScreen() }

    private fun loadScreen() {
        when (val s = screen) {
            Screen.Navigator -> { space = store.space(); trash = store.trashed() }
            Screen.Recent -> recents = store.recent(RECENT_MAX, RecentRules.since(now()))
            is Screen.Browse -> items = store.list(s.path, sort)
            is Screen.CategoryList -> items = store.search("", s.category, limit = 500)
            Screen.Starred -> items = FileRules.sorted(starred.mapNotNull { runCatching { store.info(it) }.getOrNull() }, sort)
            Screen.Trash, Screen.Settings -> trash = store.trashed()
            is Screen.Search -> Unit
            Screen.Storage -> {
                space = store.space(); trash = store.trashed(); breakdown = store.categories()
                val large = cleanup.large(CleanupRules.mb(largeMb), Int.MAX_VALUE); val old = cleanup.old(oldDays, Int.MAX_VALUE)
                cleanTotals = mapOf(CleanKind.LARGE to (CleanupRules.total(large) to large.size), CleanKind.OLD to (CleanupRules.total(old) to old.size))
            }
            is Screen.Clean -> when (s.kind) {
                CleanKind.LARGE -> items = cleanup.large(CleanupRules.mb(largeMb))
                CleanKind.OLD -> items = cleanup.old(oldDays)
                CleanKind.DUPLICATES -> { dupes = cleanup.duplicates(); items = dupes.flatMap { it.files } }
            }
            is Screen.Archive -> archive = Archives(store).list(s.path)
        }
    }

    fun search(query: String, category: Category?, sinceMs: Long, newestFirst: Boolean, under: String = "") = run(reload = false) {
        val (found, near) = store.find(query, category, under, limit = 500, sinceMs = sinceMs)
        similar = near
        items = if (newestFirst) found else found.reversed()
    }

    fun toggleGroup(group: RecentGroup) { expanded = if (group in expanded) expanded - group else expanded + group }
    fun filterRecent(category: Category?) { recentFilter = category }

    /** «Buscar historial»: a search the user went through with (pressed search or opened a result). */
    fun rememberSearch(query: String) {
        val next = FileRules.addToHistory(history, query)
        if (next != history) { history = next; prefs?.history = next }
    }
    fun clearHistory() { history = emptyList(); prefs?.history = emptyList() }

    fun toggleGrid() { grid = !grid; prefs?.grid = grid }
    fun sortBy(next: Sort) { sort = next; prefs?.sort = next; refresh() }
    fun setHidden(on: Boolean) { showHidden = on; store.showHidden = on; prefs?.showHidden = on }

    /** In «Duplicados» the last unmarked copy of a group can't be marked: one always stays. */
    fun toggle(item: FileItem) {
        val next = if (item.path in selection) selection - item.path else selection + item.path
        selection = if (screen == Screen.Clean(CleanKind.DUPLICATES)) CleanupRules.keepOne(dupes, next) else next
    }
    fun selectAll() {
        selection = if (screen == Screen.Clean(CleanKind.DUPLICATES)) dupes.flatMap { CleanupRules.extras(it) }.toSet()
            else shown.map { it.path }.toSet()
    }

    fun chooseLargeMb(mb: Int) { largeMb = mb; prefs?.largeMb = mb; selection = emptySet(); refresh() }
    fun chooseOldDays(days: Int) { oldDays = days; prefs?.oldDays = days; selection = emptySet(); refresh() }
    fun filterReceived(source: String?) { receivedSource = source; selection = emptySet() }

    /** «Comprimir»: the selected items into a new ZIP next to the first one. */
    fun compress(paths: Collection<String>, name: String) = work { p -> Archives(store).compress(paths.toList(), name, progress = p) }
    /** «Extraer aquí»: a new folder next to the ZIP; then it opens. */
    fun extract(path: String) = work { p -> val made = Archives(store).extract(path, progress = p); notice = Notice(R.string.extracted_to, made.name) }
    fun cancelJob() { job?.cancelled = true }

    fun createFolder(name: String) = act { store.createFolder((screen as? Screen.Browse)?.path.orEmpty(), name.trim()) }
    fun rename(item: FileItem, name: String) = act { store.rename(item.path, name.trim()) }
    fun trashSelected(paths: Collection<String> = selection) = act { paths.forEach { store.trash(it) }; setStars(paths, false) }
    fun copy(paths: Collection<String> = selection, move: Boolean) { clip = Clip(paths.toList(), move); selection = emptySet() }
    fun paste() {
        val c = clip ?: return
        val to = (screen as? Screen.Browse)?.path ?: return
        work { p -> store.transfer(c.paths, to, c.move, p); if (c.move) setStars(c.paths, false); clip = null }
    }
    fun star(item: FileItem) = setStars(listOf(item.path), item.path !in starred)
    private fun setStars(paths: Collection<String>, on: Boolean) {
        paths.forEach { prefs?.setStarred(it, on) }
        starred = if (on) starred + paths else starred - paths.toSet()
    }

    /** Back where it was; if that name is taken now it comes back as «name (1)» and the person is told. */
    fun restore(entry: TrashEntry) = act {
        val back = store.restore(entry.id)
        if (back.name != entry.name) notice = Notice(R.string.restored_as, back.name)
    }
    fun deleteForever(entry: TrashEntry) = act { store.deleteForever(entry.id) }
    fun emptyTrash() = act { store.emptyTrash() }

    private fun act(block: () -> Unit) = run(reload = true, block = block)

    /** Reads something apart from the screen, off the main thread. */
    internal fun read(block: () -> Unit) { scope.launch { withContext(io) { block() } } }
    /** [paths] are no longer there: no longer «Favoritos» either. */
    internal fun forget(paths: Collection<String>) = setStars(paths, false)

    /** A long change with [job]'s progress dialog; «Cancelar» keeps what is done. */
    internal fun work(block: (Progress) -> Unit) {
        val p = Progress(); job = p
        run(reload = true, done = { if (job === p) job = null }) { block(p) }
    }

    /**
     * Runs [block] off the main thread. A change ([reload]) then reloads the screen and clears the selection, even when
     * it failed half way (some files may have moved). A failed change becomes [message]; a failed read, [loadFailed].
     */
    private fun run(reload: Boolean, quiet: Boolean = false, done: () -> Unit = {}, block: () -> Unit) {
        if (!quiet) loading = true
        if (!reload && !quiet) loadFailed = false
        scope.launch {
            val error = withContext(io) {
                val failure = runCatching(block).exceptionOrNull()
                if (reload) runCatching { loadScreen() }
                failure
            }
            if (!quiet) loading = false
            if (reload) selection = emptySet()
            done()
            if (!reload) loadFailed = error != null
            else if (error != null && (error as? FileFailure)?.code != "CANCELLED") message = error.message ?: error.toString()
        }
    }

    companion object { const val RECENT_MAX = 2000 }
}
