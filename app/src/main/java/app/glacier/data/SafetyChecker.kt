package app.glacier.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.provider.Settings

/**
 * Finds apps whose freezing can make the device unusable or lock the user out
 * (no home screen, no keyboard, no root to unfreeze again, ...).
 */
object SafetyChecker {

    private val FIXED = mapOf(
        "android" to "Android システム本体",
        "com.android.systemui" to "ステータスバー・ナビゲーションなどのシステム UI",
        "com.android.settings" to "設定アプリ（復旧手段がなくなります）",
        "com.android.phone" to "電話・モバイル通信",
        "com.android.shell" to "シェル（adb / Root コマンド）",
        "com.android.packageinstaller" to "パッケージインストーラー",
        "com.google.android.packageinstaller" to "パッケージインストーラー",
        "com.android.documentsui" to "ファイルの選択画面（バックアップと復元ができなくなります）",
        "com.google.android.documentsui" to "ファイルの選択画面（バックアップと復元ができなくなります）",
        "com.android.permissioncontroller" to "権限管理",
        "com.google.android.permissioncontroller" to "権限管理",
        "com.android.providers.settings" to "システム設定の保存",
        "com.android.providers.telephony" to "電話・SMS データ",
        "com.android.networkstack" to "ネットワーク",
        "com.google.android.networkstack" to "ネットワーク",
        "com.android.webview" to "WebView（多くのアプリが動かなくなります）",
        "com.google.android.webview" to "WebView（多くのアプリが動かなくなります）",
        "com.google.android.gms" to "Google Play 開発者サービス（多くのアプリが動かなくなります）",
        "com.google.android.gsf" to "Google サービスフレームワーク",
        "com.topjohnwu.magisk" to "Root 管理アプリ（解凍できなくなる恐れがあります）",
        "io.github.huskydg.magisk" to "Root 管理アプリ（解凍できなくなる恐れがあります）",
        "io.github.vvb2060.magisk" to "Root 管理アプリ（解凍できなくなる恐れがあります）",
        "me.weishu.kernelsu" to "Root 管理アプリ（解凍できなくなる恐れがあります）",
        "me.bmax.apatch" to "Root 管理アプリ（解凍できなくなる恐れがあります）",
    )

    /** Package -> reason, for packages that depend on the current device configuration. Off the main thread. */
    fun dynamicRisks(context: Context): Map<String, String> {
        val pm = context.packageManager
        val result = HashMap<String, String>(FIXED)

        // Default launcher
        @Suppress("DEPRECATION")
        pm.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName
            ?.takeIf { it != "android" }
            ?.let { result[it] = "使用中のホームアプリ（ランチャー）" }

        // Current keyboard
        Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.let { ComponentName.unflattenFromString(it)?.packageName }
            ?.let { result[it] = "使用中のキーボード（文字入力ができなくなります）" }

        return result
    }

    fun persistentRisk(info: ApplicationInfo): String? =
        if ((info.flags and ApplicationInfo.FLAG_PERSISTENT) != 0) "常駐するシステムプロセス" else null
}
