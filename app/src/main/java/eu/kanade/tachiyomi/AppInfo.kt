package eu.kanade.tachiyomi

import com.obitoabyss.reanimex.BuildConfig

object AppInfo {
    fun getVersionCode(): Int = BuildConfig.VERSION_CODE
    fun getVersionName(): String = BuildConfig.VERSION_NAME
}
