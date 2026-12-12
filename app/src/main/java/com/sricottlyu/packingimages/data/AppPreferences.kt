package com.sricottlyu.packingimages.data

import android.content.Context

/**
 * 缓存过期自动清理开关存储接口（便于 ViewModel 在 JVM 单元测试中解耦验证）。
 */
interface AutoCleanPreferenceStore {
    fun isAutoClean7DaysEnabled(): Boolean
    fun setAutoClean7DaysEnabled(enabled: Boolean)
}

/**
 * 基于 SharedPreferences 的轻量配置持久化实现（默认开启 7 天自动清理）。
 */
class SharedPreferencesAutoCleanStore(context: Context) : AutoCleanPreferenceStore {

    companion object {
        private const val PREFS_NAME = "packing_images_prefs"
        private const val KEY_AUTO_CLEAN_7_DAYS = "auto_clean_expired_cache_7d"
    }

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun isAutoClean7DaysEnabled(): Boolean =
        prefs.getBoolean(KEY_AUTO_CLEAN_7_DAYS, true)

    override fun setAutoClean7DaysEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_CLEAN_7_DAYS, enabled).apply()
    }
}
