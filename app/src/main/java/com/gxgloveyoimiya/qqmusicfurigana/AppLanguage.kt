package com.gxgloveyoimiya.qqmusicfurigana

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.activity.ComponentActivity
import java.util.Locale

/**
 * 设置页的语言：跟随系统，或固定为支持的语言之一。
 * Android 13+ 用系统 LocaleManager（系统设置里的“应用语言”也能改）；Android 12 存在本地设置里，由 [LocalizedActivity] 套用。
 */
object AppLanguage {
    const val SYSTEM = 0
    private val TAGS = listOf("", "zh-CN", "ja", "en")
    val NATIVE_NAMES = listOf("简体中文", "日本語", "English")

    private const val PREFS = "app_language"
    private const val KEY = "tag"
    private fun legacyPrefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun current(ctx: Context): Int {
        val tag = if (Build.VERSION.SDK_INT >= 33) {
            val list = ctx.getSystemService(LocaleManager::class.java)?.applicationLocales
            if (list == null || list.isEmpty) "" else list.get(0).toLanguageTag()
        } else legacyPrefs(ctx).getString(KEY, "") ?: ""
        if (tag.isEmpty()) return SYSTEM
        return when (Locale.forLanguageTag(tag).language) {
            "zh" -> 1
            "ja" -> 2
            "en" -> 3
            else -> SYSTEM
        }
    }

    fun set(activity: Activity, index: Int) {
        val tag = TAGS.getOrElse(index) { "" }
        if (Build.VERSION.SDK_INT >= 33) {
            val lm = activity.getSystemService(LocaleManager::class.java) ?: return
            lm.applicationLocales = if (tag.isEmpty()) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(tag)
        } else {
            legacyPrefs(activity).edit().putString(KEY, tag).commit()
            activity.recreate()
        }
    }

    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= 33) return base
        val tag = legacyPrefs(base).getString(KEY, "") ?: ""
        if (tag.isEmpty()) return base
        val config = Configuration(base.resources.configuration)
        config.setLocales(LocaleList.forLanguageTags(tag))
        return base.createConfigurationContext(config)
    }
}

open class LocalizedActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }
}
