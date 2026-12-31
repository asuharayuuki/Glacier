package app.glacier.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class FreezeTab(
    val id: String,
    val name: String,
    val packages: List<String>,
)

enum class FreezeMode { DISABLE, SUSPEND }

/** Sort order of the add-apps screen. */
enum class AppSort { NAME, INSTALL_TIME }

/** Where the home grid shows the frozen (snowflake) mark. */
enum class BadgePosition { ICON, LABEL }

data class Settings(
    val freezeMode: FreezeMode = FreezeMode.DISABLE,
    val iconPack: String? = null,
    val dynamicColor: Boolean = true,
    val exitInBackground: Boolean = true,
    val addSort: AppSort = AppSort.NAME,
    /** Icon size on the home grid, in dp. */
    val iconSize: Int = DEFAULT_ICON_SIZE,
    /** Number of columns on the home grid. */
    val gridColumns: Int = DEFAULT_GRID_COLUMNS,
    val badgePosition: BadgePosition = BadgePosition.ICON,
    /** Show app names on up to two lines instead of one. */
    val twoLineLabels: Boolean = false,
    /** Space above each section divider on the home grid, in dp. */
    val sectionSpacing: Int = DEFAULT_SECTION_SPACING,
    /** Vertical gap between rows of apps on the home grid, in dp. */
    val rowSpacing: Int = DEFAULT_ROW_SPACING,
) {
    companion object {
        const val DEFAULT_ICON_SIZE = 52
        val ICON_SIZE_RANGE = 36..72
        const val ICON_SIZE_STEP = 4
        const val DEFAULT_GRID_COLUMNS = 4
        val GRID_COLUMNS_RANGE = 3..6
        /** The spacing before it was made larger (and then adjustable). */
        const val DEFAULT_SECTION_SPACING = 8
        val SECTION_SPACING_RANGE = 0..64
        const val SECTION_SPACING_STEP = 4
        const val DEFAULT_ROW_SPACING = 20
        val ROW_SPACING_RANGE = 0..48
        const val ROW_SPACING_STEP = 4
    }
}

/** Contents of a backup file: everything [FreezeStore.restore] replaces. */
data class Backup(
    val settings: Settings,
    val tabs: List<FreezeTab>,
    val shortcuts: List<GlacierShortcut>,
    /** PNGs of icons picked from files ([IconSpec.File]), by stored name. */
    val icons: Map<String, ByteArray> = emptyMap(),
    /** Null in backups made before there were tiles: restoring one keeps the current tiles. */
    val tiles: List<QuickTile>? = null,
) {
    /** Every shell command the shortcuts bring along, to be shown before restoring. */
    val commands: List<BackupCommand>
        get() = shortcuts.flatMap { s ->
            listOfNotNull(
                s.labelCommand?.let { BackupCommand(s.name, BackupCommand.Kind.LABEL, it.command, it.root) },
                s.disabledWhen?.let { BackupCommand(s.name, BackupCommand.Kind.DISABLED, it.command, it.root) },
                (s.action as? ShortcutAction.Shell)
                    ?.let { BackupCommand(s.name, BackupCommand.Kind.RUN, it.command, it.root) },
            ).filter { it.command.isNotBlank() }
        }
}

data class BackupCommand(val shortcutName: String, val kind: Kind, val command: String, val root: Boolean) {
    /** [LABEL] and [DISABLED] run on their own (see ShortcutLabels), [RUN] only when the shortcut is run. */
    enum class Kind { LABEL, DISABLED, RUN }
}

/** Persists the freeze tabs and settings in SharedPreferences and exposes them as flows. */
class FreezeStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("glacier", Context.MODE_PRIVATE)

    private val _tabs = MutableStateFlow(readTabs().also { if (!prefs.contains(KEY_TABS)) writeTabs(it) })
    val tabs: StateFlow<List<FreezeTab>> = _tabs.asStateFlow()

    private val _settings = MutableStateFlow(readSettings())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    private val _selectedTab = MutableStateFlow(prefs.getString(KEY_SELECTED, null) ?: _tabs.value.first().id)
    val selectedTab: StateFlow<String> = _selectedTab.asStateFlow()

    private val _shortcuts = MutableStateFlow(ShortcutJson.read(prefs.getString(KEY_SHORTCUTS, null)))
    val shortcuts: StateFlow<List<GlacierShortcut>> = _shortcuts.asStateFlow()

    /**
     * All packages Glacier manages, without duplicates: every tab (in tab order), then the apps
     * shortcuts unfreeze, so "freeze all" and the notification cover those too.
     */
    fun allListedPackages(): List<String> =
        (_tabs.value.flatMap { it.packages } + _shortcuts.value.flatMap { it.unfreeze }).distinct()

    // ---- tabs ----

    fun selectTab(id: String) {
        _selectedTab.value = id
        prefs.edit { putString(KEY_SELECTED, id) }
    }

    fun addTab(name: String): FreezeTab {
        val tab = FreezeTab(UUID.randomUUID().toString(), name, emptyList())
        updateTabs { it + tab }
        selectTab(tab.id)
        return tab
    }

    fun renameTab(id: String, name: String) = updateTabs { list ->
        list.map { if (it.id == id) it.copy(name = name) else it }
    }

    fun deleteTab(id: String) {
        updateTabs { list ->
            val remaining = list.filterNot { it.id == id }
            remaining.ifEmpty { listOf(defaultTab()) }
        }
        if (_tabs.value.none { it.id == _selectedTab.value }) selectTab(_tabs.value.first().id)
    }

    /**
     * Reorders the packages of tab [id] to follow [order]. Ones not in it (apps not installed now,
     * which the home grid does not show) keep their place.
     */
    fun reorderTab(id: String, order: List<String>) = updateTabs { list ->
        list.map { tab ->
            if (tab.id != id) return@map tab
            val moved = order.filter { it in tab.packages }.distinct()
            val next = moved.iterator()
            tab.copy(packages = tab.packages.map { if (it in moved) next.next() else it })
        }
    }

    /**
     * Sets the packages of tab [id]. An app belongs to one tab only, so the packages
     * are removed from every other tab.
     */
    fun assignToTab(id: String, packages: List<String>) = updateTabs { list ->
        val set = packages.toSet()
        list.map {
            if (it.id == id) it.copy(packages = packages.distinct())
            else it.copy(packages = it.packages.filterNot { p -> p in set })
        }
    }

    /** Moves tab [id] by [delta] positions (negative = up). */
    fun moveTab(id: String, delta: Int) = updateTabs { list ->
        val from = list.indexOfFirst { it.id == id }
        if (from < 0) return@updateTabs list
        val to = (from + delta).coerceIn(0, list.size - 1)
        list.toMutableList().apply { add(to, removeAt(from)) }
    }

    fun removeFromTab(id: String, pkg: String) = updateTabs { list ->
        list.map { if (it.id == id) it.copy(packages = it.packages - pkg) else it }
    }

    fun moveToTab(fromId: String, toId: String, pkg: String) = updateTabs { list ->
        list.map {
            when (it.id) {
                fromId -> it.copy(packages = it.packages - pkg)
                toId -> if (pkg in it.packages) it else it.copy(packages = it.packages + pkg)
                else -> it
            }
        }
    }

    private fun updateTabs(transform: (List<FreezeTab>) -> List<FreezeTab>) {
        _tabs.update(transform)
        writeTabs(_tabs.value)
    }

    // ---- shortcuts ----

    fun shortcut(id: String): GlacierShortcut? = _shortcuts.value.firstOrNull { it.id == id }

    /** Adds [shortcut], or replaces the one with the same id. */
    fun saveShortcut(shortcut: GlacierShortcut) = updateShortcuts { list ->
        if (list.any { it.id == shortcut.id }) list.map { if (it.id == shortcut.id) shortcut else it }
        else list + shortcut
    }

    fun deleteShortcut(id: String) = updateShortcuts { list -> list.filterNot { it.id == id } }

    /** Reorders shortcuts to follow [ids]; ones not listed keep their place at the end. */
    fun setShortcutOrder(ids: List<String>) = updateShortcuts { list ->
        val byId = list.associateBy { it.id }
        ids.mapNotNull { byId[it] } + list.filterNot { it.id in ids }
    }

    private fun updateShortcuts(transform: (List<GlacierShortcut>) -> List<GlacierShortcut>) {
        _shortcuts.update(transform)
        prefs.edit { putString(KEY_SHORTCUTS, ShortcutJson.write(_shortcuts.value)) }
    }

    // ---- quick settings tiles ----

    private val _tiles = MutableStateFlow(TileJson.read(prefs.getString(KEY_TILES, null)))
    val tiles: StateFlow<List<QuickTile>> = _tiles.asStateFlow()

    fun tile(slot: Int): QuickTile? = _tiles.value.firstOrNull { it.slot == slot }

    /** Adds [tile], or replaces the one in its slot. */
    fun saveTile(tile: QuickTile) =
        updateTiles { list -> (list.filterNot { it.slot == tile.slot } + tile).sortedBy { it.slot } }

    fun deleteTile(slot: Int) = updateTiles { list -> list.filterNot { it.slot == slot } }

    private fun updateTiles(transform: (List<QuickTile>) -> List<QuickTile>) {
        _tiles.update(transform)
        prefs.edit { putString(KEY_TILES, TileJson.toArray(_tiles.value).toString()) }
    }

    /** Names of the stored icon files that shortcuts and tiles use. */
    fun usedIconFiles(): Set<String> = (_shortcuts.value.map { it.icon } + _tiles.value.map { it.icon })
        .mapNotNull { (it as? IconSpec.File)?.name }
        .toSet()

    // ---- settings ----

    fun updateSettings(transform: (Settings) -> Settings) {
        _settings.update(transform)
        val s = _settings.value
        prefs.edit {
            putString(KEY_MODE, s.freezeMode.name)
            putString(KEY_ICON_PACK, s.iconPack)
            putBoolean(KEY_DYNAMIC, s.dynamicColor)
            putBoolean(KEY_EXIT_BG, s.exitInBackground)
            putString(KEY_ADD_SORT, s.addSort.name)
            putInt(KEY_ICON_SIZE, s.iconSize)
            putInt(KEY_GRID_COLUMNS, s.gridColumns)
            putString(KEY_BADGE_POSITION, s.badgePosition.name)
            putBoolean(KEY_TWO_LINE_LABELS, s.twoLineLabels)
            putInt(KEY_SECTION_SPACING, s.sectionSpacing)
            putInt(KEY_ROW_SPACING, s.rowSpacing)
        }
    }

    // ---- bookkeeping for the notification / unfreeze-all ----

    /** Packages this app has frozen (kept even if removed from every tab, so "unfreeze all" can restore them). */
    val frozenByApp: Set<String>
        get() = prefs.getStringSet(KEY_FROZEN_BY_APP, emptySet())!!.toSet()

    /** Updated atomically: the UI and notification actions can freeze at the same time. */
    @Synchronized
    fun updateFrozenByApp(add: Collection<String> = emptyList(), remove: Collection<String> = emptyList()) {
        prefs.edit { putStringSet(KEY_FROZEN_BY_APP, frozenByApp + add - remove.toSet()) }
    }

    // ---- serialization ----

    private fun readTabs(): List<FreezeTab> {
        val raw = prefs.getString(KEY_TABS, null) ?: return listOf(defaultTab())
        return runCatching { tabsFrom(JSONArray(raw)) }.getOrNull()?.ifEmpty { null }?.let(::dedupe)
            ?: listOf(defaultTab())
    }

    private fun tabsFrom(arr: JSONArray): List<FreezeTab> = (0 until arr.length()).map { i ->
        val o = arr.getJSONObject(i)
        val pk = o.getJSONArray("packages")
        FreezeTab(
            id = o.getString("id"),
            name = o.getString("name"),
            packages = (0 until pk.length()).map { pk.getString(it) },
        )
    }

    private fun tabsToJson(tabs: List<FreezeTab>): JSONArray = JSONArray().apply {
        tabs.forEach { t ->
            put(JSONObject().put("id", t.id).put("name", t.name).put("packages", JSONArray(t.packages)))
        }
    }

    /** Keeps each package only in the first tab that lists it. */
    private fun dedupe(tabs: List<FreezeTab>): List<FreezeTab> {
        val seen = HashSet<String>()
        return tabs.map { t -> t.copy(packages = t.packages.filter { seen.add(it) }) }
    }

    private fun writeTabs(tabs: List<FreezeTab>) {
        prefs.edit { putString(KEY_TABS, tabsToJson(tabs).toString()) }
    }

    private fun settingsToJson(s: Settings) = JSONObject()
        .put(KEY_MODE, s.freezeMode.name)
        .put(KEY_ICON_PACK, s.iconPack ?: JSONObject.NULL)
        .put(KEY_DYNAMIC, s.dynamicColor)
        .put(KEY_EXIT_BG, s.exitInBackground)
        .put(KEY_ADD_SORT, s.addSort.name)
        .put(KEY_ICON_SIZE, s.iconSize)
        .put(KEY_GRID_COLUMNS, s.gridColumns)
        .put(KEY_BADGE_POSITION, s.badgePosition.name)
        .put(KEY_TWO_LINE_LABELS, s.twoLineLabels)
        .put(KEY_SECTION_SPACING, s.sectionSpacing)
        .put(KEY_ROW_SPACING, s.rowSpacing)

    /** Settings from a backup; anything missing or unknown keeps its default. */
    private fun settingsFrom(o: JSONObject): Settings {
        val d = Settings()
        return Settings(
            freezeMode = runCatching { FreezeMode.valueOf(o.getString(KEY_MODE)) }.getOrDefault(d.freezeMode),
            iconPack = if (o.isNull(KEY_ICON_PACK)) null else o.optString(KEY_ICON_PACK).ifEmpty { null },
            dynamicColor = o.optBoolean(KEY_DYNAMIC, d.dynamicColor),
            exitInBackground = o.optBoolean(KEY_EXIT_BG, d.exitInBackground),
            addSort = runCatching { AppSort.valueOf(o.getString(KEY_ADD_SORT)) }.getOrDefault(d.addSort),
            iconSize = o.optInt(KEY_ICON_SIZE, d.iconSize).coerceIn(Settings.ICON_SIZE_RANGE),
            gridColumns = o.optInt(KEY_GRID_COLUMNS, d.gridColumns).coerceIn(Settings.GRID_COLUMNS_RANGE),
            badgePosition = runCatching { BadgePosition.valueOf(o.getString(KEY_BADGE_POSITION)) }
                .getOrDefault(d.badgePosition),
            twoLineLabels = o.optBoolean(KEY_TWO_LINE_LABELS, d.twoLineLabels),
            sectionSpacing = o.optInt(KEY_SECTION_SPACING, d.sectionSpacing).coerceIn(Settings.SECTION_SPACING_RANGE),
            rowSpacing = o.optInt(KEY_ROW_SPACING, d.rowSpacing).coerceIn(Settings.ROW_SPACING_RANGE),
        )
    }

    // ---- backup ----

    /** Tabs, shortcuts, tiles and settings as a JSON document. */
    /** [iconData] gives the PNG of an icon picked from a file, so the backup carries it. */
    fun exportBackup(iconData: (String) -> ByteArray?): String = JSONObject()
        .put("format", BACKUP_FORMAT)
        .put("version", BACKUP_VERSION)
        .put("settings", settingsToJson(_settings.value))
        .put("tabs", tabsToJson(_tabs.value))
        .put("shortcuts", ShortcutJson.toArray(_shortcuts.value))
        .put("tiles", TileJson.toArray(_tiles.value))
        .put("icons", JSONObject().apply {
            usedIconFiles().forEach { name ->
                iconData(name)?.let { put(name, Base64.encodeToString(it, Base64.NO_WRAP)) }
            }
        })
        .toString(2)

    /** Parses a backup made by [exportBackup]. Throws [IllegalArgumentException] if it is not one. */
    fun parseBackup(raw: String): Backup {
        val o = runCatching { JSONObject(raw) }.getOrNull()
            ?: throw IllegalArgumentException("JSON として読み込めません")
        if (o.optString("format") != BACKUP_FORMAT) throw IllegalArgumentException("Glacier のバックアップではありません")
        if (o.optInt("version") > BACKUP_VERSION) {
            throw IllegalArgumentException("新しいバージョンの Glacier で作られたバックアップです")
        }
        val tabs = runCatching { tabsFrom(o.getJSONArray("tabs")) }.getOrNull()?.ifEmpty { null }?.let(::dedupe)
            ?: throw IllegalArgumentException("タブを読み込めません")
        return Backup(
            settings = o.optJSONObject("settings")?.let(::settingsFrom) ?: Settings(),
            tabs = tabs,
            shortcuts = o.optJSONArray("shortcuts")?.let(ShortcutJson::fromArray) ?: emptyList(),
            icons = o.optJSONObject("icons")?.let { icons ->
                icons.keys().asSequence().mapNotNull { name ->
                    runCatching { name to Base64.decode(icons.getString(name), Base64.DEFAULT) }.getOrNull()
                }.toMap()
            } ?: emptyMap(),
            tiles = o.optJSONArray("tiles")?.let(TileJson::fromArray),
        )
    }

    /** Replaces every tab, shortcut, tile and setting with the backup's. */
    fun restore(backup: Backup) {
        updateTabs { backup.tabs }
        selectTab(backup.tabs.first().id)
        updateShortcuts { backup.shortcuts }
        backup.tiles?.let { tiles -> updateTiles { tiles } }
        updateSettings { backup.settings }
    }

    private fun readSettings() = Settings(
        freezeMode = runCatching { FreezeMode.valueOf(prefs.getString(KEY_MODE, null)!!) }
            .getOrDefault(FreezeMode.DISABLE),
        iconPack = prefs.getString(KEY_ICON_PACK, null),
        dynamicColor = prefs.getBoolean(KEY_DYNAMIC, true),
        exitInBackground = prefs.getBoolean(KEY_EXIT_BG, true),
        addSort = runCatching { AppSort.valueOf(prefs.getString(KEY_ADD_SORT, null)!!) }
            .getOrDefault(AppSort.NAME),
        iconSize = prefs.getInt(KEY_ICON_SIZE, Settings.DEFAULT_ICON_SIZE)
            .coerceIn(Settings.ICON_SIZE_RANGE),
        gridColumns = prefs.getInt(KEY_GRID_COLUMNS, Settings.DEFAULT_GRID_COLUMNS)
            .coerceIn(Settings.GRID_COLUMNS_RANGE),
        badgePosition = runCatching { BadgePosition.valueOf(prefs.getString(KEY_BADGE_POSITION, null)!!) }
            .getOrDefault(BadgePosition.ICON),
        twoLineLabels = prefs.getBoolean(KEY_TWO_LINE_LABELS, false),
        sectionSpacing = prefs.getInt(KEY_SECTION_SPACING, Settings.DEFAULT_SECTION_SPACING)
            .coerceIn(Settings.SECTION_SPACING_RANGE),
        rowSpacing = prefs.getInt(KEY_ROW_SPACING, Settings.DEFAULT_ROW_SPACING)
            .coerceIn(Settings.ROW_SPACING_RANGE),
    )

    private fun defaultTab() = FreezeTab(UUID.randomUUID().toString(), "デフォルト", emptyList())

    private companion object {
        const val BACKUP_FORMAT = "glacier-backup"
        const val BACKUP_VERSION = 1
        const val KEY_TABS = "tabs"
        const val KEY_SHORTCUTS = "shortcuts"
        const val KEY_TILES = "tiles"
        const val KEY_SELECTED = "selected_tab"
        const val KEY_MODE = "freeze_mode"
        const val KEY_ICON_PACK = "icon_pack"
        const val KEY_DYNAMIC = "dynamic_color"
        const val KEY_EXIT_BG = "exit_in_background"
        const val KEY_ADD_SORT = "add_sort"
        const val KEY_ICON_SIZE = "icon_size"
        const val KEY_GRID_COLUMNS = "grid_columns"
        const val KEY_BADGE_POSITION = "badge_position"
        const val KEY_TWO_LINE_LABELS = "two_line_labels"
        const val KEY_SECTION_SPACING = "section_spacing"
        const val KEY_ROW_SPACING = "row_spacing"
        const val KEY_FROZEN_BY_APP = "frozen_by_app"
    }
}
