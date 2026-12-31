package app.glacier.tile

import androidx.annotation.DrawableRes
import app.glacier.R

/** Single-color symbols for tiles (Google Material Icons), by the name stored in IconSpec.Symbol. */
object TileSymbols {

    class Symbol(val name: String, val label: String, @param:DrawableRes val drawable: Int)

    const val FREEZE = "ac_unit"
    const val UNFREEZE = "lock_open"
    const val SHORTCUT = "bolt"

    val all: List<Symbol> = listOf(
        Symbol(FREEZE, "凍結", R.drawable.ic_ac_unit),
        Symbol(UNFREEZE, "解凍", R.drawable.ic_symbol_lock_open),
        Symbol("home", "ホーム", R.drawable.ic_symbol_home),
        Symbol("power_settings_new", "電源", R.drawable.ic_symbol_power_settings_new),
        Symbol("play_arrow", "再生", R.drawable.ic_symbol_play_arrow),
        Symbol("launch", "開く", R.drawable.ic_symbol_launch),
        Symbol(SHORTCUT, "ショートカット", R.drawable.ic_symbol_bolt),
        Symbol("flash_on", "フラッシュ", R.drawable.ic_symbol_flash_on),
        Symbol("star", "星", R.drawable.ic_symbol_star),
        Symbol("favorite", "ハート", R.drawable.ic_symbol_favorite),
        Symbol("settings", "設定", R.drawable.ic_symbol_settings),
        Symbol("build", "工具", R.drawable.ic_symbol_build),
        Symbol("code", "コード", R.drawable.ic_symbol_code),
        Symbol("apps", "アプリ", R.drawable.ic_symbol_apps),
        Symbol("folder", "フォルダー", R.drawable.ic_symbol_folder),
        Symbol("search", "検索", R.drawable.ic_symbol_search),
        Symbol("public", "地球", R.drawable.ic_symbol_public),
        Symbol("chat", "チャット", R.drawable.ic_symbol_chat),
        Symbol("mail_outline", "メール", R.drawable.ic_symbol_mail_outline),
        Symbol("call", "電話", R.drawable.ic_symbol_call),
        Symbol("notifications", "通知", R.drawable.ic_symbol_notifications),
        Symbol("music_note", "音楽", R.drawable.ic_symbol_music_note),
        Symbol("movie", "映画", R.drawable.ic_symbol_movie),
        Symbol("videocam", "ビデオ", R.drawable.ic_symbol_videocam),
        Symbol("camera_alt", "カメラ", R.drawable.ic_symbol_camera_alt),
        Symbol("videogame_asset", "ゲーム", R.drawable.ic_symbol_videogame_asset),
        Symbol("shopping_cart", "買い物", R.drawable.ic_symbol_shopping_cart),
        Symbol("credit_card", "カード", R.drawable.ic_symbol_credit_card),
        Symbol("map", "地図", R.drawable.ic_symbol_map),
        Symbol("wb_sunny", "太陽", R.drawable.ic_symbol_wb_sunny),
        Symbol("nightlight", "月", R.drawable.ic_symbol_nightlight),
    )

    private val byName = all.associateBy { it.name }

    @DrawableRes
    fun drawable(name: String): Int? = byName[name]?.drawable
}
