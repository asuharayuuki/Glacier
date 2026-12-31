package app.glacier.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.glacier.GlacierApp
import app.glacier.R
import app.glacier.data.ActivityItem
import app.glacier.data.AppEntry
import app.glacier.data.Backup
import app.glacier.data.LabelCommand
import app.glacier.data.GlacierShortcut
import app.glacier.data.IconSpec
import app.glacier.data.ShortcutJson
import app.glacier.data.AppSort
import app.glacier.data.BadgePosition
import app.glacier.data.FreezeMode
import app.glacier.data.FreezeTab
import app.glacier.data.QuickTile
import app.glacier.data.Settings
import app.glacier.freeze.OpResult
import app.glacier.iconpack.IconLoader
import app.glacier.iconpack.IconPackInfo
import app.glacier.iconpack.IconPackManager
import app.glacier.notify.FreezeNotifier
import app.glacier.root.RootShell
import app.glacier.shortcut.CustomIcons
import app.glacier.shortcut.LauncherShortcuts
import app.glacier.shortcut.ShortcutIcons
import app.glacier.shortcut.ShortcutRunner
import app.glacier.tile.QuickTiles
import app.glacier.tile.TileIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val KEY_DRAFT = "draft"
private const val KEY_DRAFT_ORIGINAL = "draft_original"
private const val PIN_UNSUPPORTED = "このランチャーはホーム画面へのショートカット追加に対応していません"
private const val PIN_FAILED = "ホーム画面に追加できませんでした"

class MainViewModel(
    application: Application,
    /** Survives the process ending in the background, unlike the fields of this class. */
    private val savedState: SavedStateHandle,
) : AndroidViewModel(application) {

    private val app = application as GlacierApp
    private val store = app.store
    private val freezer = app.freezer

    val tabs: StateFlow<List<FreezeTab>> = store.tabs
    val selectedTab: StateFlow<String> = store.selectedTab
    val settings: StateFlow<Settings> = store.settings
    val shortcuts: StateFlow<List<GlacierShortcut>> = store.shortcuts
    /** Outputs of shortcuts' label commands; see [shortcutName]. */
    val labels: StateFlow<Map<String, String>> = app.labels.labels
    /** Ids of shortcuts whose disable condition last exited with 0. */
    val disabledShortcuts: StateFlow<Set<String>> = app.labels.disabled

    private val _apps = MutableStateFlow<Map<String, AppEntry>>(emptyMap())
    val apps: StateFlow<Map<String, AppEntry>> = _apps.asStateFlow()

    private val _loading = MutableStateFlow(true)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    /** True once the full app list (cached or freshly loaded) is available, for the add-apps screen. */
    private val _catalogReady = MutableStateFlow(false)
    val catalogReady: StateFlow<Boolean> = _catalogReady.asStateFlow()

    private var cacheApplied = false
    private var fullLoad: Job? = null

    /**
     * The full list of installed apps is only needed by screens that list them (adding apps, the
     * pickers, the shortcut editor). It is not reloaded on every return to the home screen, whose
     * apps are refreshed on their own; it is marked stale and reloaded when such a screen is open.
     */
    private var catalogStale = true
    private var catalogUsers = 0

    /** A screen that lists every installed app opened ([releaseCatalog] when it closes). */
    fun useCatalog() {
        catalogUsers++
        if (catalogStale) loadCatalog()
    }

    fun releaseCatalog() {
        catalogUsers--
    }

    /** Reloads the full app list, or joins the load already running. */
    private fun loadCatalog(): Job {
        fullLoad?.takeIf { it.isActive }?.let { return it }
        catalogStale = false
        return viewModelScope.launch {
            val all = withContext(Dispatchers.IO) { app.apps.loadAll() }
            _apps.value = all
            _catalogReady.value = true
            // Rewritten only when something changed.
            withContext(Dispatchers.IO) { app.apps.saveCacheIfChanged(all) }
        }.also { fullLoad = it }
    }

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    /** null = not checked yet. */
    private val _root = MutableStateFlow<Boolean?>(null)
    val root: StateFlow<Boolean?> = _root.asStateFlow()

    private val _iconPacks = MutableStateFlow<List<IconPackInfo>>(emptyList())
    val iconPacks: StateFlow<List<IconPackInfo>> = _iconPacks.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    /** Emitted when the app should close itself (after "freeze all" on the home screen). */
    private val _exit = Channel<Unit>(Channel.CONFLATED)
    val exitRequests = _exit.receiveAsFlow()

    init {
        checkRoot()
        // Normally in step already; not after Android restored Glacier's data on a new device.
        viewModelScope.launch(Dispatchers.IO) { QuickTiles.sync(app) }
        // Freezes done outside this screen (e.g. from the notification) update the list too.
        viewModelScope.launch {
            freezer.changes.collect { refreshPackages(it) }
        }
    }

    fun checkRoot() = viewModelScope.launch {
        _root.value = withContext(Dispatchers.IO) { RootShell.isRootAvailable() }
    }

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    /** Pull-to-refresh: reloads every app's state (and re-checks root). */
    fun pullRefresh() = viewModelScope.launch {
        _refreshing.value = true
        try {
            refresh(full = true).join()
            if (_root.value != true) checkRoot().join()
        } finally {
            _refreshing.value = false
        }
    }

    /**
     * Shows something immediately and refines it in steps:
     * 1. the snapshot saved last time (instant, no PackageManager work),
     * 2. the current state of the apps in the freeze lists (a few calls),
     * 3. the full list of installed apps (slow: every installed package), only when [full] or
     *    while a screen that lists every app is open; otherwise it waits until one opens.
     */
    fun refresh(full: Boolean = false) = viewModelScope.launch {
        // Shortcut names from commands update on their own; the list does not wait for them.
        refreshLabels()
        if (!cacheApplied) {
            cacheApplied = true
            val cached = withContext(Dispatchers.IO) { app.apps.loadCached() }
            if (cached.isNotEmpty() && _apps.value.isEmpty()) {
                _apps.value = cached
                _catalogReady.value = true
                _loading.value = false
            }
        }

        val listed = store.allListedPackages()
        val current = withContext(Dispatchers.IO) { listed.associateWith { app.apps.load(it) } }
        _apps.value = _apps.value.toMutableMap().apply {
            current.forEach { (pkg, entry) -> if (entry == null) remove(pkg) else put(pkg, entry) }
        }
        _loading.value = false
        // Icons of the listed apps go into memory now, not one by one as the grid scrolls to them.
        val iconPack = settings.value.iconPack
        viewModelScope.launch(Dispatchers.IO) { IconLoader.preload(app, listed, iconPack) }
        // Opening the app also shows the status notification when listed apps are still unfrozen
        // (and removes it when everything is frozen). It reuses the states just read.
        withContext(Dispatchers.IO) { FreezeNotifier.update(app, createIfMissing = true, known = current) }

        catalogStale = true
        if (full || catalogUsers > 0) loadCatalog().join()
    }

    private fun refreshPackages(packages: Collection<String>) = viewModelScope.launch {
        val updated = withContext(Dispatchers.IO) { packages.associateWith { app.apps.load(it) } }
        _apps.value = _apps.value.toMutableMap().apply {
            updated.forEach { (pkg, entry) -> if (entry == null) remove(pkg) else put(pkg, entry) }
        }
    }

    // ---- freeze operations ----

    fun launch(pkg: String) = runOp(listOf(pkg), showSuccess = false) { freezer.launch(pkg) }

    fun toggleFreeze(pkg: String) {
        val frozen = _apps.value[pkg]?.frozen ?: return
        runOp(listOf(pkg), verb = if (frozen) "解凍" else "凍結") {
            if (frozen) freezer.unfreeze(listOf(pkg)) else freezer.freeze(listOf(pkg))
        }
    }

    /** Freezes every listed app, then closes the app (unless any of them failed, so the error stays visible). */
    fun freezeAllAndExit() = viewModelScope.launch {
        _busy.value = true
        app.beginWork()
        val result = try {
            freezer.freezeAllListed()
        } finally {
            _busy.value = false
            app.endWork()
        }
        refreshPackages(store.allListedPackages())
        when (result) {
            is OpResult.Failure -> {
                _messages.send(result.message)
                checkRoot()
            }
            is OpResult.Success -> {
                val text = "${result.count} 件のアプリを凍結しました"
                if (result.failure != null) _messages.send("$text。${result.failure}") else exitWith(text)
            }
            OpResult.NothingToDo -> exitWith("凍結するアプリがありません")
        }
    }

    private suspend fun exitWith(text: String) {
        Toast.makeText(app, text, Toast.LENGTH_SHORT).show()
        _exit.send(Unit)
    }

    // ---- shortcuts ----

    fun runShortcut(id: String) {
        val shortcut = store.shortcut(id) ?: return
        // Its disable condition held at the last check: it cannot be run from the app.
        if (app.labels.isDisabled(shortcut)) return
        val run = runOp(shortcut.unfreeze, showSuccess = false) { ShortcutRunner.run(app, shortcut) }
        // Its name or disable condition may depend on what the run just changed.
        if (shortcut.hasChecks) viewModelScope.launch { run.join(); app.labels.refresh(listOf(id)) }
    }

    /** Re-runs the label commands of [ids] (all when null) in the background. */
    private fun refreshLabels(ids: Collection<String>? = null) {
        viewModelScope.launch { app.labels.refresh(ids) }
    }

    /** The name shown for [shortcut]: its label command's output when it has one. */
    fun shortcutName(shortcut: GlacierShortcut, labels: Map<String, String>): String =
        app.labels.displayName(shortcut, labels)

    /** Runs a label command once, for the editor's preview. */
    suspend fun testLabelCommand(command: LabelCommand): String = app.labels.test(command)

    /** True when [shortcut]'s disable condition held at the last check. */
    fun isShortcutDisabled(shortcut: GlacierShortcut, disabled: Set<String>): Boolean =
        app.labels.isDisabled(shortcut, disabled)

    /** Runs a disable condition once, for the editor's preview. */
    suspend fun testDisableCommand(command: LabelCommand): String = app.labels.testDisabled(command)

    /**
     * The shortcut being edited (a copy; saved with [saveDraft]). Also kept in [savedState], so the
     * editor comes back as it was when Glacier returns after its process ended in the background.
     */
    private val _draft = MutableStateFlow(readDraft(KEY_DRAFT))
    val draft: StateFlow<GlacierShortcut?> = _draft.asStateFlow()

    /** The draft as the editor opened it, to tell whether anything changed. */
    var draftOriginal: GlacierShortcut? = readDraft(KEY_DRAFT_ORIGINAL)
        private set

    /** Whether [draft] is a new shortcut, not yet saved. */
    val draftIsNew: Boolean get() = _draft.value?.let { store.shortcut(it.id) == null } ?: true

    fun startNewShortcut() = startDraft(GlacierShortcut())
    fun startEditShortcut(id: String) = startDraft(store.shortcut(id))
    fun updateDraft(transform: (GlacierShortcut) -> GlacierShortcut) {
        setDraft(_draft.value?.let(transform))
    }

    private fun startDraft(d: GlacierShortcut?) {
        draftOriginal = d
        savedState[KEY_DRAFT_ORIGINAL] = d?.let { ShortcutJson.toArray(listOf(it)).toString() }
        setDraft(d)
    }

    private fun setDraft(d: GlacierShortcut?) {
        _draft.value = d
        savedState[KEY_DRAFT] = d?.let { ShortcutJson.toArray(listOf(it)).toString() }
        if (d == null) {
            draftOriginal = null
            savedState[KEY_DRAFT_ORIGINAL] = null
        }
    }

    private fun readDraft(key: String): GlacierShortcut? =
        savedState.get<String>(key)?.let { ShortcutJson.read(it).firstOrNull() }

    /** Copies an image file as an icon; null if it cannot be read as an image (the caller says so). */
    suspend fun importIcon(uri: Uri): IconSpec.File? {
        val name = withContext(Dispatchers.IO) { CustomIcons.import(app, uri) }
        return name?.let { IconSpec.File(it) }
    }

    /** Deletes icon files no shortcut or tile (nor the open shortcut editor) uses any more. */
    private fun cleanupIcons() {
        val keep = store.usedIconFiles() +
            listOfNotNull(_draft.value, draftOriginal).mapNotNull { (it.icon as? IconSpec.File)?.name }
        viewModelScope.launch(Dispatchers.IO) { CustomIcons.cleanup(app, keep) }
    }

    /** Saves the draft. Returns why it cannot be saved, or null when saved. */
    fun saveDraft(): String? {
        val d = _draft.value ?: return null
        d.error()?.let { return it }
        val saved = d.copy(
            name = d.name.trim().ifEmpty { defaultName(d) },
            labelCommand = d.labelCommand?.takeIf { it.command.isNotBlank() },
            disabledWhen = d.disabledWhen?.takeIf { it.command.isNotBlank() },
        )
        store.saveShortcut(saved)
        setDraft(null)
        cleanupIcons()
        refreshPackages(saved.unfreeze)
        viewModelScope.launch {
            val icon = withContext(Dispatchers.IO) { shortcutIcon(saved) }
            LauncherShortcuts.update(app, saved, icon, app.labels.displayName(saved))
            QuickTiles.refresh(app)
            if (saved.hasChecks) app.labels.refresh(listOf(saved.id))
        }
        return null
    }

    fun discardDraft() {
        setDraft(null)
        cleanupIcons()
    }

    fun deleteShortcut(id: String) {
        store.deleteShortcut(id)
        LauncherShortcuts.remove(app, id)
        app.labels.forget(id)
        if (_draft.value?.id == id) setDraft(null)
        cleanupIcons()
        QuickTiles.refresh(app)
    }

    fun reorderShortcuts(ids: List<String>) = store.setShortcutOrder(ids)

    /** A name for a shortcut saved without one. */
    private fun defaultName(s: GlacierShortcut): String =
        s.iconPackage?.let { _apps.value[it]?.label } ?: "ショートカット"

    private fun shortcutIcon(s: GlacierShortcut) =
        ShortcutIcons.load(app, s.icon, s.iconPackage, settings.value.iconPack)

    fun pinShortcut(id: String) = viewModelScope.launch {
        val s = store.shortcut(id) ?: return@launch
        val icon = withContext(Dispatchers.IO) { shortcutIcon(s) }
        reportPin(LauncherShortcuts.pinShortcut(app, s, icon, app.labels.displayName(s)))
    }

    private suspend fun reportPin(result: LauncherShortcuts.PinResult) = when (result) {
        LauncherShortcuts.PinResult.REQUESTED -> Unit
        LauncherShortcuts.PinResult.UNSUPPORTED -> _messages.send(PIN_UNSUPPORTED)
        LauncherShortcuts.PinResult.FAILED -> _messages.send(PIN_FAILED)
    }

    /** Pins a shortcut that opens [pkg] (unfreezing it first), with a custom name and icon. */
    fun pinApp(pkg: String, name: String, icon: IconSpec) = viewModelScope.launch {
        val label = name.trim().ifEmpty { _apps.value[pkg]?.label ?: pkg }
        val bmp = withContext(Dispatchers.IO) { ShortcutIcons.load(app, icon, pkg, settings.value.iconPack) }
        reportPin(LauncherShortcuts.pinApp(app, pkg, label, bmp))
    }

    // ---- quick settings tiles ----

    val tiles: StateFlow<List<QuickTile>> = store.tiles

    /** A tile in the first free slot, or null when all are taken. */
    fun newTile(): QuickTile? =
        (1..QuickTile.MAX_TILES).firstOrNull { store.tile(it) == null }?.let { QuickTile(slot = it) }

    /** The name and icon [tile] shows in the panel. */
    suspend fun tileLook(tile: QuickTile): Pair<String, Bitmap> =
        withContext(Dispatchers.IO) { QuickTiles.label(app, tile) to TileIcons.load(app, tile) }

    /** The name of an app that [apps] may lack, as the full list is loaded only when needed. */
    suspend fun appLabel(pkg: String): String =
        apps.value[pkg]?.label ?: withContext(Dispatchers.IO) { app.apps.load(pkg)?.label } ?: pkg

    /** Saves [tile]; a new one is offered to be put into the panel right away. */
    fun saveTile(tile: QuickTile) {
        val isNew = store.tile(tile.slot) == null
        store.saveTile(tile)
        cleanupIcons()
        viewModelScope.launch {
            withContext(Dispatchers.IO) { QuickTiles.sync(app) }
            if (isNew && QuickTiles.canRequestAdd) addTileToPanel(tile) else QuickTiles.refresh(app, listOf(tile))
        }
    }

    fun deleteTile(slot: Int) {
        store.deleteTile(slot)
        cleanupIcons()
        viewModelScope.launch(Dispatchers.IO) { QuickTiles.sync(app) }
    }

    /** The tile editor closed without saving: an image picked in it is not needed. */
    fun discardTile() = cleanupIcons()

    /** Asks to put [tile] (null: the one that opens Glacier) into the panel. From Android 13. */
    fun addTileToPanel(tile: QuickTile?) = viewModelScope.launch {
        if (Build.VERSION.SDK_INT < 33) return@launch
        val (label, icon) = tileLook(tile ?: QuickTile(slot = 0))
        QuickTiles.requestAdd(
            app,
            if (tile != null) QuickTiles.component(app, tile.slot) else QuickTiles.openGlacier(app),
            if (tile != null) label else app.getString(R.string.tile_open),
            icon,
        ) { _messages.trySend(it) }
    }

    suspend fun activities(pkg: String): List<ActivityItem> =
        withContext(Dispatchers.IO) { app.apps.activities(pkg) }

    suspend fun iconPackDrawables(pack: String): List<String> =
        withContext(Dispatchers.IO) { IconPackManager.drawableNames(app, pack) }

    // ---- backup ----

    fun exportBackup(uri: Uri) = viewModelScope.launch {
        val result = runCatching {
            withContext(Dispatchers.IO) {
                app.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(store.exportBackup { name -> CustomIcons.bytes(app, name) }.toByteArray()) }
            }
        }
        _messages.send(
            result.fold({ "バックアップを保存しました" }, { "バックアップに失敗しました（${it.message}）" }),
        )
    }

    /** Reads a backup file; the caller confirms before [restoreBackup]. */
    suspend fun readBackup(uri: Uri): Result<Backup> = runCatching {
        withContext(Dispatchers.IO) {
            val raw = app.contentResolver.openInputStream(uri)!!.use { String(it.readBytes(), Charsets.UTF_8) }
            store.parseBackup(raw)
        }
    }

    fun restoreBackup(backup: Backup) = viewModelScope.launch {
        val oldIds = store.shortcuts.value.map { it.id }.toSet()
        val packChanged = backup.settings.iconPack != settings.value.iconPack
        if (packChanged) withContext(Dispatchers.IO) { IconLoader.clear(app) }
        // Icons picked from files come with the backup; write them before anything shows them.
        withContext(Dispatchers.IO) { backup.icons.forEach { (name, bytes) -> CustomIcons.write(app, name, bytes) } }
        store.restore(backup)
        cleanupIcons()
        // Pinned copies: removed shortcuts stop working, the others take the restored name and icon.
        (oldIds - backup.shortcuts.map { it.id }.toSet()).forEach {
            LauncherShortcuts.remove(app, it)
            app.labels.forget(it)
        }
        withContext(Dispatchers.IO) {
            backup.shortcuts.forEach { s -> LauncherShortcuts.update(app, s, shortcutIcon(s), app.labels.displayName(s)) }
            QuickTiles.sync(app)
            QuickTiles.refresh(app)
        }
        refresh()
        _messages.send("バックアップから復元しました")
    }

    fun unfreezeAll() = runOp(store.allListedPackages() + store.frozenByApp, verb = "解凍") { freezer.unfreezeAll() }

    private fun runOp(
        affected: Collection<String>,
        verb: String = "",
        showSuccess: Boolean = true,
        block: suspend () -> OpResult,
    ) = viewModelScope.launch {
        _busy.value = true
        // Keeps the process from ending itself if the user leaves the screen mid-operation.
        app.beginWork()
        val result = try {
            block()
        } finally {
            _busy.value = false
            app.endWork()
        }
        refreshPackages(affected)
        when (result) {
            is OpResult.Success -> if (result.toast != null) {
                Toast.makeText(app, result.toast, Toast.LENGTH_LONG).show()
            } else if (showSuccess) {
                val label = result.packages.singleOrNull()?.let { _apps.value[it]?.label }
                val done = if (label != null) "$label を${verb}しました" else "${result.count} 件のアプリを${verb}しました"
                _messages.send(listOfNotNull(done, result.failure).joinToString("。"))
            }
            OpResult.NothingToDo -> if (verb.isNotEmpty()) _messages.send("${verb}するアプリがありません")
            is OpResult.Failure -> {
                if (result.asToast) Toast.makeText(app, result.message, Toast.LENGTH_LONG).show()
                else _messages.send(result.message)
                checkRoot()
            }
        }
    }

    // ---- tabs ----

    fun selectTab(id: String) = store.selectTab(id)
    fun addTab(name: String) = store.addTab(name.ifBlank { "新しいタブ" })
    fun renameTab(id: String, name: String) { if (name.isNotBlank()) store.renameTab(id, name) }
    fun deleteTab(id: String) = store.deleteTab(id)
    fun moveTab(id: String, delta: Int) = store.moveTab(id, delta)
    fun reorder(tabId: String, packages: List<String>) = store.reorderTab(tabId, packages)
    fun removeFromTab(tabId: String, pkg: String) = store.removeFromTab(tabId, pkg)
    fun moveToTab(fromId: String, toId: String, pkg: String) = store.moveToTab(fromId, toId, pkg)

    /** Applies the selection made on the add-apps screen to [tabId], keeping the existing order. */
    fun applySelection(tabId: String, selected: Set<String>) {
        val current = tabs.value.firstOrNull { it.id == tabId }?.packages ?: return
        val kept = current.filter { it in selected }
        val added = selected.filterNot { it in current }
            .sortedBy { _apps.value[it]?.label?.lowercase() ?: it }
        store.assignToTab(tabId, kept + added)
    }

    // ---- settings ----

    fun setFreezeMode(mode: FreezeMode) = store.updateSettings { it.copy(freezeMode = mode) }
    fun setDynamicColor(on: Boolean) = store.updateSettings { it.copy(dynamicColor = on) }
    fun setExitInBackground(on: Boolean) = store.updateSettings { it.copy(exitInBackground = on) }
    fun setAddSort(sort: AppSort) = store.updateSettings { it.copy(addSort = sort) }
    fun setIconSize(dp: Int) =
        store.updateSettings { it.copy(iconSize = dp.coerceIn(Settings.ICON_SIZE_RANGE)) }
    fun setGridColumns(n: Int) =
        store.updateSettings { it.copy(gridColumns = n.coerceIn(Settings.GRID_COLUMNS_RANGE)) }
    fun setBadgePosition(pos: BadgePosition) = store.updateSettings { it.copy(badgePosition = pos) }
    fun setTwoLineLabels(on: Boolean) = store.updateSettings { it.copy(twoLineLabels = on) }
    fun setRowSpacing(dp: Int) =
        store.updateSettings { it.copy(rowSpacing = dp.coerceIn(Settings.ROW_SPACING_RANGE)) }
    fun setSectionSpacing(dp: Int) =
        store.updateSettings { it.copy(sectionSpacing = dp.coerceIn(Settings.SECTION_SPACING_RANGE)) }

    fun setIconPack(pkg: String?) = viewModelScope.launch {
        withContext(Dispatchers.IO) { IconLoader.clear(app) }
        store.updateSettings { it.copy(iconPack = pkg) }
        QuickTiles.refresh(app)
    }

    fun loadIconPacks() = viewModelScope.launch {
        _iconPacks.value = withContext(Dispatchers.IO) { IconPackManager.installedPacks(app) }
    }
}
