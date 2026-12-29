package com.obitoabyss.reanimex.data

import android.content.Context
import com.obitoabyss.reanimex.BuildConfig
import org.json.JSONArray
import org.json.JSONObject

data class AccountProfile(
    val id: String,
    val name: String,
    val autoName: String = "",
    val avatarUrl: String = "",
    val isManualName: Boolean = false
) {
    fun displayName(): String = if (isManualName && name.isNotBlank()) name else autoName.ifBlank { name }
}

data class DiscordRpcConfig(
    val enabled: Boolean = false,
    val token: String = "",
    val applicationId: String = DEFAULT_APP_ID,
    val activityType: Int = 3, // 3 = Watching, 0 = Playing
    val titlePlacement: String = TITLE_APP_TOP,
    val showPosterArt: Boolean = true,
    val showTimestamps: Boolean = true,
    val showPausedState: Boolean = true,
    val showBrowsingState: Boolean = false,
    val buttonsEnabled: Boolean = true,
    val button1Enabled: Boolean = true,
    val button1Label: String = "Get Re:anime X",
    val button1Url: String = "https://github.com/ObitoAbyss/Re-Anime-X",
    val button2Enabled: Boolean = false,
    val showSmallAppBadge: Boolean = true,
    val button2Label: String = "Watch Page",
    val button2Url: String = "",
    val hideNsfw: Boolean = true,
    val nsfwAction: String = NSFW_ACTION_HIDE,
    val listMode: String = LIST_MODE_BLOCKLIST,
    val excludedTitles: List<String> = emptyList(),
    val allowedTitles: List<String> = emptyList()
) {
    companion object {
        const val DEFAULT_APP_ID = "1514199235082457239"
        const val TITLE_APP_TOP = "app_top"
        const val TITLE_ANIME_TOP = "anime_top"
        const val NSFW_ACTION_HIDE = "hide"
        const val NSFW_ACTION_MASK = "mask"
        const val LIST_MODE_BLOCKLIST = "blocklist"
        const val LIST_MODE_ALLOWLIST = "allowlist"
    }
}

data class AppSettings(
    val activeDomain: String = SitePrefs.DEFAULT_DOMAIN,
    val savedDomains: List<String> = SitePrefs.PRESET_DOMAINS,
    val activeAccountId: String = SitePrefs.DEFAULT_ACCOUNT_ID,
    val accounts: List<AccountProfile> = listOf(AccountProfile(SitePrefs.DEFAULT_ACCOUNT_ID, "Main")),
    val githubUpdateToken: String = "",
    val adBlockEnabled: Boolean = true,
    val hlsPrefetchEnabled: Boolean = true,
    val hlsPreloadMode: String = SitePrefs.PRELOAD_MANUAL, // "manual", "half", "full"
    val hlsManualSeconds: Int = 300,
    val hlsManualUnit: String = SitePrefs.UNIT_MIN, // "sec", "min"
    val hlsCacheLimitMb: Int = 500,
    val hlsCacheRetentionDays: Int = 7, // 0 = Never auto-clear
    val devToolsEnabled: Boolean = false,
    val floatingSnapshotEnabled: Boolean = false,
    val pipRightAction: String = SitePrefs.PIP_RIGHT_FWD10,
    val pipButtons: List<String> = SitePrefs.DEFAULT_PIP_BUTTONS,
    val autoPipEnabled: Boolean = false,
    val updateChannel: String = SitePrefs.UPDATE_CHANNEL_STABLE,
    val showFloatingSettingsButton: Boolean = true,
    val blurUiEnabled: Boolean = false,
    val fabDockedRight: Boolean = true,
    val fabVerticalRatio: Float = 0.34f,
    val recFabXRatio: Float = 0.03f,
    val recFabYRatio: Float = 0.80f,
    val offlinePlayerLayoutJson: String = "",
    val enableExperimentalFmp4: Boolean = false,
    val downloadMethod: String = SitePrefs.DOWNLOAD_METHOD_BUILTIN,
    val extensionRepoUrl: String = SitePrefs.DEFAULT_EXTENSION_REPO_URL,
    val preferredExtensionPkg: String = "",
    val discordRpc: DiscordRpcConfig = DiscordRpcConfig(),
    val downloadQuality: String = SitePrefs.DL_QUALITY_AUTO,
    val downloadLangPref: String = SitePrefs.DL_LANG_FOLLOW,
    val downloadSubsMode: String = SitePrefs.DL_SUBS_ALL,
    val downloadWifiOnly: Boolean = false,
    val downloadWorkerCount: Int = 12,
    val downloadAllAudio: Boolean = true,
    val localProxyFallbackEnabled: Boolean = false,
    val forceLocalProxyDebug: Boolean = false,
    val fullDebugModeEnabled: Boolean = false,
    val downloadAutoDeleteWatched: Boolean = false,
    val downloadCacheExtras: Boolean = true,
    val appLockEnabled: Boolean = false,
    val appLockTimeoutMin: Int = 0, // 0 = Immediately, 1 = 1 min, 5 = 5 min
    val appLockHideRecents: Boolean = false,
    val appLockRecentsMode: String = SitePrefs.RECENTS_OFF,
    val appLockPin: String = "",
    val appLockAuthType: String = SitePrefs.APPLOCK_AUTH_BIOMETRIC,
    val appLockBiometricEnabled: Boolean = true,
    val offlineAutoPlay: Boolean = true,
    val offlineAutoNext: Boolean = true,
    val offlineAutoSkipIntroOutro: Boolean = false,
    val defaultOfflineAudio: String = SitePrefs.OFFLINE_AUDIO_FILE,
    val defaultOfflineSubs: String = SitePrefs.OFFLINE_SUBS_AUTO,
    val swipeHudStyle: String = SitePrefs.SWIPE_HUD_VERTICAL
)

class SitePrefs(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): AppSettings {
        val active = prefs.getString(KEY_ACTIVE_DOMAIN, DEFAULT_DOMAIN)
            ?.let(::normalizeDomain)
            ?.let(::migratePresetDomain)
            ?.takeIf { isValidHost(extractHost(it)) }
            ?: DEFAULT_DOMAIN

        val savedRaw = prefs.getString(KEY_SAVED_DOMAINS, null)
        val saved = LinkedHashSet<String>(PRESET_DOMAINS)
        if (!savedRaw.isNullOrBlank()) {
            runCatching {
                val arr = JSONArray(savedRaw)
                for (i in 0 until arr.length()) {
                    val d = migratePresetDomain(normalizeDomain(arr.optString(i)))
                    if (isValidHost(extractHost(d))) saved.add(d)
                }
            }
        }
        saved.add(active)

        val mode = prefs.getString(KEY_HLS_PRELOAD_MODE, PRELOAD_MANUAL)
            ?.takeIf { it == PRELOAD_MANUAL || it == PRELOAD_HALF || it == PRELOAD_FULL }
            ?: PRELOAD_MANUAL

        val unit = prefs.getString(KEY_HLS_MANUAL_UNIT, UNIT_MIN)
            ?.takeIf { it == UNIT_SEC || it == UNIT_MIN }
            ?: UNIT_MIN

        val legacyMins = prefs.getInt(KEY_HLS_MANUAL_MINS, 5)
        val manualSecs = prefs.getInt(KEY_HLS_MANUAL_SECS, legacyMins * 60).coerceIn(10, 3600)

        val defAuto = prefs.getString(KEY_DEFAULT_ACC_AUTO_NAME, "").orEmpty()
        val defAvatar = prefs.getString(KEY_DEFAULT_ACC_AVATAR, "").orEmpty()
        val defManualName = prefs.getString(KEY_DEFAULT_ACC_MANUAL_NAME, "").orEmpty().trim()
        val accounts = mutableListOf(
            AccountProfile(
                id = DEFAULT_ACCOUNT_ID,
                name = defManualName.ifBlank { "Main" },
                autoName = defAuto,
                avatarUrl = defAvatar,
                isManualName = defManualName.isNotBlank()
            )
        )
        val accRaw = prefs.getString(KEY_ACCOUNTS_JSON, null)
        if (!accRaw.isNullOrBlank()) {
            runCatching {
                val arr = JSONArray(accRaw)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id").trim()
                    val name = o.optString("name").trim()
                    val autoName = o.optString("autoName", "").trim()
                    val avatarUrl = o.optString("avatarUrl", "").trim()
                    val isManual = o.optBoolean("isManualName", name.isNotBlank())
                    if (id.isNotBlank() && id != DEFAULT_ACCOUNT_ID && name.isNotBlank() && accounts.none { it.id == id }) {
                        accounts.add(AccountProfile(id, name.take(24), autoName.take(24), avatarUrl, isManual))
                    }
                }
            }
        }
        val storedAcc = prefs.getString(KEY_ACTIVE_ACCOUNT, DEFAULT_ACCOUNT_ID).orEmpty()
        val activeAcc = if (accounts.any { it.id == storedAcc }) storedAcc else DEFAULT_ACCOUNT_ID

        return AppSettings(
            activeDomain = active,
            savedDomains = saved.toList(),
            activeAccountId = activeAcc,
            accounts = accounts,
            githubUpdateToken = prefs.getString(KEY_GITHUB_TOKEN, "").orEmpty(),
            adBlockEnabled = prefs.getBoolean(KEY_ADBLOCK, true),
            hlsPrefetchEnabled = prefs.getBoolean(KEY_HLS_PREFETCH, true),
            hlsPreloadMode = mode,
            hlsManualSeconds = manualSecs,
            hlsManualUnit = unit,
            hlsCacheLimitMb = prefs.getInt(KEY_HLS_CACHE_LIMIT_MB, 500).coerceIn(100, 8192),
            hlsCacheRetentionDays = prefs.getInt(KEY_HLS_RETENTION_DAYS, 7).coerceIn(0, 90),
            devToolsEnabled = prefs.getBoolean(KEY_DEV_TOOLS, false),
            floatingSnapshotEnabled = prefs.getBoolean(KEY_FLOATING_SNAPSHOT, false),
            pipRightAction = prefs.getString(KEY_PIP_RIGHT_ACTION, PIP_RIGHT_FWD10).takeIf { it == PIP_RIGHT_FWD10 || it == PIP_RIGHT_BACK10 } ?: PIP_RIGHT_FWD10,
            pipButtons = loadPipButtons(),
            autoPipEnabled = prefs.getBoolean(KEY_AUTO_PIP_ENABLED, false),
            updateChannel = prefs.getString(KEY_UPDATE_CHANNEL, UPDATE_CHANNEL_STABLE)?.takeIf { it == UPDATE_CHANNEL_STABLE || it == UPDATE_CHANNEL_BETA } ?: UPDATE_CHANNEL_STABLE,
            showFloatingSettingsButton = prefs.getBoolean(KEY_SHOW_FAB, true),
            blurUiEnabled = prefs.getBoolean(KEY_BLUR_UI_ENABLED, false),
            fabDockedRight = prefs.getBoolean(KEY_FAB_RIGHT, true),
            fabVerticalRatio = prefs.getFloat(KEY_FAB_Y_RATIO, 0.34f).coerceIn(0.08f, 0.82f),
            recFabXRatio = prefs.getFloat(KEY_REC_FAB_X_RATIO, 0.03f).coerceIn(0.0f, 0.92f),
            recFabYRatio = prefs.getFloat(KEY_REC_FAB_Y_RATIO, 0.80f).coerceIn(0.06f, 0.88f),
            offlinePlayerLayoutJson = prefs.getString(KEY_OFFLINE_PLAYER_LAYOUT, "").orEmpty(),
            enableExperimentalFmp4 = if (BuildConfig.DEBUG) prefs.getBoolean(KEY_EXPERIMENTAL_FMP4, false) else false,
            downloadMethod = prefs.getString(KEY_DOWNLOAD_METHOD, DOWNLOAD_METHOD_BUILTIN)
                ?.takeIf { it == DOWNLOAD_METHOD_BUILTIN || it == DOWNLOAD_METHOD_EXTENSION }
                ?: DOWNLOAD_METHOD_BUILTIN,
            extensionRepoUrl = prefs.getString(KEY_EXTENSION_REPO_URL, "").orEmpty().ifBlank { DEFAULT_EXTENSION_REPO_URL },
            preferredExtensionPkg = prefs.getString(KEY_PREFERRED_EXT_PKG, "").orEmpty(),
            discordRpc = loadDiscordRpc(),
            downloadQuality = prefs.getString(KEY_DL_QUALITY, DL_QUALITY_AUTO)
                ?.takeIf { it in VALID_DL_QUALITIES } ?: DL_QUALITY_AUTO,
            downloadLangPref = prefs.getString(KEY_DL_LANG, DL_LANG_FOLLOW)
                ?.takeIf { it in VALID_DL_LANGS } ?: DL_LANG_FOLLOW,
            downloadSubsMode = prefs.getString(KEY_DL_SUBS, DL_SUBS_ALL)
                ?.takeIf { it in VALID_DL_SUBS } ?: DL_SUBS_ALL,
            downloadWifiOnly = prefs.getBoolean(KEY_DL_WIFI_ONLY, false),
            downloadWorkerCount = prefs.getInt(KEY_DL_WORKERS, 12).let { if (it == 4 || it == 8 || it == 12 || it == 16 || it == 20) it else 12 },
            downloadAllAudio = prefs.getBoolean(KEY_DL_ALL_AUDIO, true),
            localProxyFallbackEnabled = prefs.getBoolean(KEY_LOCAL_PROXY_FALLBACK, false),
            forceLocalProxyDebug = prefs.getBoolean(KEY_FORCE_LOCAL_PROXY_DEBUG, false),
            fullDebugModeEnabled = prefs.getBoolean(KEY_FULL_DEBUG_MODE, false),
            downloadAutoDeleteWatched = prefs.getBoolean(KEY_DL_AUTO_DELETE, false),
            downloadCacheExtras = prefs.getBoolean(KEY_DL_CACHE_EXTRAS, true),
            appLockEnabled = prefs.getBoolean(KEY_APPLOCK_ENABLED, false),
            appLockTimeoutMin = prefs.getInt(KEY_APPLOCK_TIMEOUT, 0).let { if (it == 0 || it == 1 || it == 5) it else 0 },
            appLockHideRecents = prefs.getBoolean(KEY_APPLOCK_HIDE_RECENTS, false),
            appLockRecentsMode = prefs.getString(KEY_APPLOCK_RECENTS_MODE, null)
                ?.takeIf { it in VALID_RECENTS_MODES }
                ?: if (prefs.getBoolean(KEY_APPLOCK_HIDE_RECENTS, false)) RECENTS_BLACK else RECENTS_OFF,
            appLockPin = prefs.getString(KEY_APPLOCK_PIN, "").orEmpty(),
            appLockAuthType = prefs.getString(KEY_APPLOCK_AUTH_TYPE, null)
                ?.takeIf { it in VALID_APPLOCK_AUTH_TYPES }
                ?: if (prefs.getString(KEY_APPLOCK_PIN, "").orEmpty().isNotBlank()) APPLOCK_AUTH_DIGITS else APPLOCK_AUTH_BIOMETRIC,
            appLockBiometricEnabled = prefs.getBoolean(KEY_APPLOCK_BIOMETRIC, true),
            offlineAutoPlay = prefs.getBoolean(KEY_OFFLINE_AUTO_PLAY, true),
            offlineAutoNext = prefs.getBoolean(KEY_OFFLINE_AUTO_NEXT, true),
            offlineAutoSkipIntroOutro = prefs.getBoolean(KEY_OFFLINE_AUTO_SKIP, false),
            defaultOfflineAudio = prefs.getString(KEY_OFFLINE_DEFAULT_AUDIO, OFFLINE_AUDIO_FILE)
                ?.takeIf { it in VALID_OFFLINE_AUDIO } ?: OFFLINE_AUDIO_FILE,
            defaultOfflineSubs = prefs.getString(KEY_OFFLINE_DEFAULT_SUBS, OFFLINE_SUBS_AUTO)
                ?.takeIf { it in VALID_OFFLINE_SUBS } ?: OFFLINE_SUBS_AUTO,
            swipeHudStyle = prefs.getString(KEY_SWIPE_HUD_STYLE, SWIPE_HUD_VERTICAL)
                ?.takeIf { it in VALID_SWIPE_HUD_STYLES } ?: SWIPE_HUD_VERTICAL
        )
    }

    fun hasAskedNotifPermission(): Boolean = prefs.getBoolean(KEY_ASKED_NOTIF_PERM, false)

    fun markAskedNotifPermission() {
        prefs.edit().putBoolean(KEY_ASKED_NOTIF_PERM, true).apply()
    }

    fun getLastUpdateCheckMs(): Long = prefs.getLong(KEY_LAST_UPDATE_CHECK, 0L)

    fun markUpdateChecked() {
        prefs.edit().putLong(KEY_LAST_UPDATE_CHECK, System.currentTimeMillis()).apply()
    }

    fun saveGithubToken(token: String): AppSettings {
        prefs.edit().putString(KEY_GITHUB_TOKEN, token.trim()).apply()
        return load()
    }

    fun updateDownloadOptions(
        quality: String? = null,
        langPref: String? = null,
        subsMode: String? = null,
        wifiOnly: Boolean? = null,
        workerCount: Int? = null,
        allAudio: Boolean? = null,
        autoDeleteWatched: Boolean? = null,
        cacheExtras: Boolean? = null
    ): AppSettings {
        val ed = prefs.edit()
        if (quality != null) {
            val normQ = when (quality.trim().lowercase()) {
                "auto" -> DL_QUALITY_AUTO
                "1080", "1080p" -> DL_QUALITY_1080
                "720", "720p" -> DL_QUALITY_720
                "480", "480p" -> DL_QUALITY_480
                "360", "360p" -> DL_QUALITY_360
                else -> quality.trim().lowercase()
            }
            if (normQ in VALID_DL_QUALITIES) ed.putString(KEY_DL_QUALITY, normQ)
        }
        if (langPref != null && langPref in VALID_DL_LANGS) ed.putString(KEY_DL_LANG, langPref)
        if (subsMode != null && subsMode in VALID_DL_SUBS) ed.putString(KEY_DL_SUBS, subsMode)
        if (wifiOnly != null) ed.putBoolean(KEY_DL_WIFI_ONLY, wifiOnly)
        if (workerCount != null) ed.putInt(KEY_DL_WORKERS, if (workerCount == 4 || workerCount == 8 || workerCount == 12 || workerCount == 16 || workerCount == 20) workerCount else 12)
        if (allAudio != null) ed.putBoolean(KEY_DL_ALL_AUDIO, allAudio)
        if (autoDeleteWatched != null) ed.putBoolean(KEY_DL_AUTO_DELETE, autoDeleteWatched)
        if (cacheExtras != null) ed.putBoolean(KEY_DL_CACHE_EXTRAS, cacheExtras)
        ed.apply()
        return load()
    }

    fun updateAppLock(
        enabled: Boolean? = null,
        timeoutMin: Int? = null,
        hideRecents: Boolean? = null,
        pin: String? = null,
        recentsMode: String? = null,
        authType: String? = null,
        biometricEnabled: Boolean? = null
    ): AppSettings {
        val ed = prefs.edit()
        if (enabled != null) ed.putBoolean(KEY_APPLOCK_ENABLED, enabled)
        if (timeoutMin != null) ed.putInt(KEY_APPLOCK_TIMEOUT, if (timeoutMin == 0 || timeoutMin == 1 || timeoutMin == 5) timeoutMin else 0)
        if (hideRecents != null) {
            ed.putBoolean(KEY_APPLOCK_HIDE_RECENTS, hideRecents)
            ed.putString(KEY_APPLOCK_RECENTS_MODE, if (hideRecents) RECENTS_BLACK else RECENTS_OFF)
        }
        if (recentsMode != null && recentsMode in VALID_RECENTS_MODES) {
            ed.putString(KEY_APPLOCK_RECENTS_MODE, recentsMode)
            ed.putBoolean(KEY_APPLOCK_HIDE_RECENTS, recentsMode == RECENTS_BLACK)
        }
        val existingAuth = prefs.getString(KEY_APPLOCK_AUTH_TYPE, APPLOCK_AUTH_BIOMETRIC) ?: APPLOCK_AUTH_BIOMETRIC
        val activeAuth = if (authType != null && authType in VALID_APPLOCK_AUTH_TYPES) {
            ed.putString(KEY_APPLOCK_AUTH_TYPE, authType)
            if (authType == APPLOCK_AUTH_BIOMETRIC) {
                ed.putBoolean(KEY_APPLOCK_BIOMETRIC, true)
            }
            if (pin == null && authType == APPLOCK_AUTH_DIGITS && existingAuth == APPLOCK_AUTH_PASSWORD) {
                val existingPin = prefs.getString(KEY_APPLOCK_PIN, "").orEmpty()
                if (existingPin.any { !it.isDigit() }) {
                    ed.putString(KEY_APPLOCK_PIN, "")
                }
            }
            authType
        } else {
            existingAuth
        }
        if (biometricEnabled != null) {
            ed.putBoolean(KEY_APPLOCK_BIOMETRIC, biometricEnabled)
        }
        if (pin != null) {
            val sanitized = when (activeAuth) {
                APPLOCK_AUTH_PASSWORD -> pin.trim().take(32)
                APPLOCK_AUTH_DIGITS -> pin.filter { it.isDigit() }.take(8)
                else -> pin.trim().take(32)
            }
            ed.putString(KEY_APPLOCK_PIN, sanitized)
        }
        ed.apply()
        return load()
    }

    fun updateLocalProxyFallback(enabled: Boolean): AppSettings {
        prefs.edit().putBoolean(KEY_LOCAL_PROXY_FALLBACK, enabled).apply()
        return load()
    }

    fun updateForceLocalProxyDebug(enabled: Boolean): AppSettings {
        prefs.edit().putBoolean(KEY_FORCE_LOCAL_PROXY_DEBUG, enabled).apply()
        return load()
    }

    fun updateFullDebugMode(enabled: Boolean): AppSettings {
        prefs.edit().putBoolean(KEY_FULL_DEBUG_MODE, enabled).apply()
        return load()
    }

    fun updateDownloadMethod(method: String): AppSettings {
        val safe = if (method == DOWNLOAD_METHOD_EXTENSION) DOWNLOAD_METHOD_EXTENSION else DOWNLOAD_METHOD_BUILTIN
        prefs.edit().putString(KEY_DOWNLOAD_METHOD, safe).apply()
        return load()
    }

    fun updateExtensionConfig(repoUrl: String? = null, preferredPkg: String? = null): AppSettings {
        val ed = prefs.edit()
        if (repoUrl != null) ed.putString(KEY_EXTENSION_REPO_URL, repoUrl.trim())
        if (preferredPkg != null) ed.putString(KEY_PREFERRED_EXT_PKG, preferredPkg.trim())
        ed.apply()
        return load()
    }

    private fun loadDiscordRpc(): DiscordRpcConfig {
        val raw = prefs.getString(KEY_DISCORD_RPC_JSON, null).orEmpty()
        if (raw.isBlank()) return DiscordRpcConfig()
        return runCatching {
            val o = JSONObject(raw)
            fun strList(key: String): List<String> {
                val arr = o.optJSONArray(key) ?: return emptyList()
                val out = ArrayList<String>(arr.length())
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i).trim()
                    if (v.isNotBlank()) out.add(v)
                }
                return out
            }
            DiscordRpcConfig(
                enabled = o.optBoolean("enabled", false),
                token = o.optString("token", ""),
                applicationId = o.optString("applicationId", DiscordRpcConfig.DEFAULT_APP_ID).ifBlank { DiscordRpcConfig.DEFAULT_APP_ID },
                activityType = o.optInt("activityType", 3).let { if (it == 0) 0 else 3 },
                titlePlacement = o.optString("titlePlacement", DiscordRpcConfig.TITLE_APP_TOP)
                    .takeIf { it == DiscordRpcConfig.TITLE_APP_TOP || it == DiscordRpcConfig.TITLE_ANIME_TOP }
                    ?: DiscordRpcConfig.TITLE_APP_TOP,
                showPosterArt = o.optBoolean("showPosterArt", true),
                showTimestamps = o.optBoolean("showTimestamps", true),
                showPausedState = o.optBoolean("showPausedState", true),
                showBrowsingState = o.optBoolean("showBrowsingState", false),
                buttonsEnabled = o.optBoolean("buttonsEnabled", true),
                button1Enabled = o.optBoolean("button1Enabled", true),
                button1Label = o.optString("button1Label", "Get Re:anime X"),
                showSmallAppBadge = o.optBoolean("showSmallAppBadge", true),
                button1Url = o.optString("button1Url", "https://github.com/ObitoAbyss/Re-Anime-X"),
                button2Enabled = o.optBoolean("button2Enabled", false),
                button2Label = o.optString("button2Label", "Watch Page"),
                button2Url = o.optString("button2Url", ""),
                hideNsfw = o.optBoolean("hideNsfw", true),
                nsfwAction = o.optString("nsfwAction", DiscordRpcConfig.NSFW_ACTION_HIDE)
                    .takeIf { it == DiscordRpcConfig.NSFW_ACTION_HIDE || it == DiscordRpcConfig.NSFW_ACTION_MASK }
                    ?: DiscordRpcConfig.NSFW_ACTION_HIDE,
                listMode = o.optString("listMode", DiscordRpcConfig.LIST_MODE_BLOCKLIST)
                    .takeIf { it == DiscordRpcConfig.LIST_MODE_BLOCKLIST || it == DiscordRpcConfig.LIST_MODE_ALLOWLIST }
                    ?: DiscordRpcConfig.LIST_MODE_BLOCKLIST,
                excludedTitles = strList("excludedTitles"),
                allowedTitles = strList("allowedTitles")
            )
        }.getOrDefault(DiscordRpcConfig())
    }

    fun updateDiscordRpc(config: DiscordRpcConfig): AppSettings {
        val o = JSONObject().apply {
            put("enabled", config.enabled)
            put("token", config.token.trim())
            put("applicationId", config.applicationId.trim().ifBlank { DiscordRpcConfig.DEFAULT_APP_ID })
            put("activityType", if (config.activityType == 0) 0 else 3)
            put("titlePlacement", config.titlePlacement)
            put("showPosterArt", config.showPosterArt)
            put("showTimestamps", config.showTimestamps)
            put("showPausedState", config.showPausedState)
            put("showBrowsingState", config.showBrowsingState)
            put("buttonsEnabled", config.buttonsEnabled)
            put("button1Enabled", config.button1Enabled)
            put("button1Label", config.button1Label)
            put("showSmallAppBadge", config.showSmallAppBadge)
            put("button1Url", config.button1Url)
            put("button2Enabled", config.button2Enabled)
            put("button2Label", config.button2Label)
            put("button2Url", config.button2Url)
            put("hideNsfw", config.hideNsfw)
            put("nsfwAction", config.nsfwAction)
            put("listMode", config.listMode)
            put("excludedTitles", JSONArray(config.excludedTitles))
            put("allowedTitles", JSONArray(config.allowedTitles))
        }
        prefs.edit().putString(KEY_DISCORD_RPC_JSON, o.toString()).apply()
        return load()
    }

    fun updateUpdateChannel(channel: String): AppSettings {
        val safe = if (channel == UPDATE_CHANNEL_BETA) UPDATE_CHANNEL_BETA else UPDATE_CHANNEL_STABLE
        prefs.edit().putString(KEY_UPDATE_CHANNEL, safe).apply()
        return load()
    }

    fun selectAccount(accountId: String): AppSettings {
        val current = load()
        val valid = current.accounts.any { it.id == accountId }
        if (valid) {
            prefs.edit().putString(KEY_ACTIVE_ACCOUNT, accountId).apply()
        }
        return load()
    }

    fun addAccount(rawName: String): AppSettings? {
        val name = rawName.trim().take(24)
        if (name.isBlank()) return null
        val current = load()
        val id = "acc_${System.currentTimeMillis().toString(36)}"
        val next = current.accounts.filter { it.id != DEFAULT_ACCOUNT_ID } + AccountProfile(id, name, isManualName = true)
        saveAccounts(next)
        prefs.edit().putString(KEY_ACTIVE_ACCOUNT, id).apply()
        return load()
    }

    fun renameAccount(accountId: String, rawName: String): AppSettings? {
        val name = rawName.trim().take(24)
        if (name.isBlank()) return null
        if (accountId == DEFAULT_ACCOUNT_ID) {
            prefs.edit().putString(KEY_DEFAULT_ACC_MANUAL_NAME, name).apply()
            return load()
        }
        val current = load()
        var found = false
        val updated = current.accounts.filter { it.id != DEFAULT_ACCOUNT_ID }.map { acc ->
            if (acc.id == accountId) {
                found = true
                acc.copy(name = name, isManualName = true)
            } else acc
        }
        if (!found) return null
        saveAccounts(updated)
        return load()
    }

    fun deleteAccount(accountId: String): AppSettings {
        if (accountId == DEFAULT_ACCOUNT_ID) return load()
        val current = load()
        val remaining = current.accounts.filter { it.id != DEFAULT_ACCOUNT_ID && it.id != accountId }
        saveAccounts(remaining)
        if (current.activeAccountId == accountId) {
            prefs.edit().putString(KEY_ACTIVE_ACCOUNT, DEFAULT_ACCOUNT_ID).apply()
        }
        return load()
    }

    fun updateAccountDetectedProfile(accountId: String, username: String, avatarUrl: String): AppSettings {
        val cleanUser = username.trim().take(24)
        val cleanAv = avatarUrl.trim()
        if (cleanUser.isBlank() && cleanAv.isBlank()) return load()
        if (accountId == DEFAULT_ACCOUNT_ID) {
            prefs.edit().apply {
                if (cleanUser.isNotBlank()) putString(KEY_DEFAULT_ACC_AUTO_NAME, cleanUser)
                if (cleanAv.isNotBlank()) putString(KEY_DEFAULT_ACC_AVATAR, cleanAv)
            }.apply()
            return load()
        }
        val current = load()
        val updated = current.accounts.filter { it.id != DEFAULT_ACCOUNT_ID }.map { acc ->
            if (acc.id == accountId) {
                acc.copy(
                    autoName = cleanUser.ifBlank { acc.autoName },
                    avatarUrl = cleanAv.ifBlank { acc.avatarUrl }
                )
            } else acc
        }
        saveAccounts(updated)
        return load()
    }

    fun getLastNotifiedUpdateTag(): String = prefs.getString(KEY_LAST_NOTIFIED_TAG, "").orEmpty()

    fun markUpdateNotified(tag: String) {
        prefs.edit().putString(KEY_LAST_NOTIFIED_TAG, tag.trim()).apply()
    }

    private fun saveAccounts(customAccounts: List<AccountProfile>) {
        val arr = JSONArray()
        customAccounts.forEach { a ->
            arr.put(JSONObject().apply {
                put("id", a.id)
                put("name", a.name)
                put("autoName", a.autoName)
                put("avatarUrl", a.avatarUrl)
                put("isManualName", a.isManualName)
            })
        }
        prefs.edit().putString(KEY_ACCOUNTS_JSON, arr.toString()).apply()
    }

    fun saveDomain(rawInput: String): AppSettings? {
        val normalized = normalizeDomain(rawInput)
        val host = extractHost(normalized)
        if (!isValidHost(host)) return null

        val current = load()
        val updatedList = LinkedHashSet<String>(current.savedDomains).apply {
            add(normalized)
        }
        val arr = JSONArray()
        updatedList.forEach { arr.put(it) }

        prefs.edit()
            .putString(KEY_ACTIVE_DOMAIN, normalized)
            .putString(KEY_SAVED_DOMAINS, arr.toString())
            .apply()

        return load()
    }

    fun removeCustomDomain(domain: String): AppSettings {
        val normalized = normalizeDomain(domain)
        if (normalized in PRESET_DOMAINS) return load()
        val current = load()
        val filtered = current.savedDomains.filterNot { it == normalized }
        val newActive = if (current.activeDomain == normalized) DEFAULT_DOMAIN else current.activeDomain
        val arr = JSONArray()
        filtered.forEach { arr.put(it) }
        prefs.edit()
            .putString(KEY_ACTIVE_DOMAIN, newActive)
            .putString(KEY_SAVED_DOMAINS, arr.toString())
            .apply()
        return load()
    }

    fun saveFabPosition(dockedRight: Boolean, verticalRatio: Float): AppSettings {
        prefs.edit()
            .putBoolean(KEY_FAB_RIGHT, dockedRight)
            .putFloat(KEY_FAB_Y_RATIO, verticalRatio.coerceIn(0.08f, 0.82f))
            .apply()
        return load()
    }

    fun saveRecFabPosition(xRatio: Float, yRatio: Float): AppSettings {
        prefs.edit()
            .putFloat(KEY_REC_FAB_X_RATIO, xRatio.coerceIn(0.0f, 0.92f))
            .putFloat(KEY_REC_FAB_Y_RATIO, yRatio.coerceIn(0.06f, 0.88f))
            .apply()
        return load()
    }

    fun updateHlsSettings(
        preloadMode: String? = null,
        manualSeconds: Int? = null,
        manualUnit: String? = null,
        cacheLimitMb: Int? = null,
        retentionDays: Int? = null
    ): AppSettings {
        prefs.edit().apply {
            preloadMode?.let { putString(KEY_HLS_PRELOAD_MODE, it) }
            manualSeconds?.let { putInt(KEY_HLS_MANUAL_SECS, it.coerceIn(10, 3600)) }
            manualUnit?.let { putString(KEY_HLS_MANUAL_UNIT, it) }
            cacheLimitMb?.let { putInt(KEY_HLS_CACHE_LIMIT_MB, it.coerceIn(100, 8192)) }
            retentionDays?.let { putInt(KEY_HLS_RETENTION_DAYS, it.coerceIn(0, 90)) }
        }.apply()
        return load()
    }

    fun updatePipRightAction(action: String): AppSettings {
        val safe = if (action == PIP_RIGHT_BACK10) PIP_RIGHT_BACK10 else PIP_RIGHT_FWD10
        prefs.edit().putString(KEY_PIP_RIGHT_ACTION, safe).apply()
        return load()
    }

    private fun loadPipButtons(): List<String> {
        val raw = prefs.getString(KEY_PIP_BUTTONS, null) ?: return DEFAULT_PIP_BUTTONS
        if (raw == "NONE") return emptyList()
        return raw.split(",")
            .map { it.trim() }
            .filter { it in VALID_PIP_BUTTONS }
            .distinct()
            .take(3)
    }

    fun setAutoPipEnabled(enabled: Boolean): AppSettings {
        prefs.edit().putBoolean(KEY_AUTO_PIP_ENABLED, enabled).apply()
        return load()
    }

    fun savePipButtons(buttons: List<String>): AppSettings {
        val clean = buttons.map { it.trim() }.filter { it in VALID_PIP_BUTTONS }.distinct().take(3)
        val encoded = if (clean.isEmpty()) "NONE" else clean.joinToString(",")
        prefs.edit().putString(KEY_PIP_BUTTONS, encoded).apply()
        return load()
    }

    fun updateFlags(
        adBlockEnabled: Boolean? = null,
        hlsPrefetchEnabled: Boolean? = null,
        showFloatingSettingsButton: Boolean? = null,
        devToolsEnabled: Boolean? = null,
        floatingSnapshotEnabled: Boolean? = null,
        blurUiEnabled: Boolean? = null
    ): AppSettings {
        prefs.edit().apply {
            adBlockEnabled?.let { putBoolean(KEY_ADBLOCK, it) }
            hlsPrefetchEnabled?.let { putBoolean(KEY_HLS_PREFETCH, it) }
            showFloatingSettingsButton?.let { putBoolean(KEY_SHOW_FAB, it) }
            devToolsEnabled?.let { putBoolean(KEY_DEV_TOOLS, it) }
            floatingSnapshotEnabled?.let { putBoolean(KEY_FLOATING_SNAPSHOT, it) }
            blurUiEnabled?.let { putBoolean(KEY_BLUR_UI_ENABLED, it) }
        }.apply()
        return load()
    }

    fun setOfflinePlayerLayoutJson(json: String): AppSettings {
        prefs.edit().putString(KEY_OFFLINE_PLAYER_LAYOUT, json).apply()
        return load()
    }

    fun updateOfflinePlaybackPrefs(
        autoPlay: Boolean? = null,
        autoNext: Boolean? = null,
        autoSkipIntroOutro: Boolean? = null,
        defaultOfflineAudio: String? = null,
        defaultOfflineSubs: String? = null
    ): AppSettings {
        prefs.edit().apply {
            autoPlay?.let { putBoolean(KEY_OFFLINE_AUTO_PLAY, it) }
            autoNext?.let { putBoolean(KEY_OFFLINE_AUTO_NEXT, it) }
            autoSkipIntroOutro?.let { putBoolean(KEY_OFFLINE_AUTO_SKIP, it) }
            defaultOfflineAudio?.takeIf { it in VALID_OFFLINE_AUDIO }?.let { putString(KEY_OFFLINE_DEFAULT_AUDIO, it) }
            defaultOfflineSubs?.takeIf { it in VALID_OFFLINE_SUBS }?.let { putString(KEY_OFFLINE_DEFAULT_SUBS, it) }
        }.apply()
        return load()
    }

    fun setSwipeHudStyle(style: String): AppSettings {
        val clean = if (style == SWIPE_HUD_HORIZONTAL) SWIPE_HUD_HORIZONTAL else SWIPE_HUD_VERTICAL
        prefs.edit().putString(KEY_SWIPE_HUD_STYLE, clean).apply()
        return load()
    }

    companion object {
        private const val PREFS_NAME = "reanimex_prefs"
        private const val KEY_ACTIVE_DOMAIN = "active_domain"
        private const val KEY_SAVED_DOMAINS = "saved_domains"
        private const val KEY_ADBLOCK = "adblock_enabled"
        private const val KEY_HLS_PREFETCH = "hls_prefetch_enabled"
        private const val KEY_HLS_PRELOAD_MODE = "hls_preload_mode"
        private const val KEY_HLS_MANUAL_MINS = "hls_manual_mins"
        private const val KEY_HLS_MANUAL_SECS = "hls_manual_secs"
        private const val KEY_HLS_MANUAL_UNIT = "hls_manual_unit"
        private const val KEY_HLS_CACHE_LIMIT_MB = "hls_cache_limit_mb"
        private const val KEY_HLS_RETENTION_DAYS = "hls_retention_days"
        private const val KEY_DEV_TOOLS = "dev_tools_enabled"
        private const val KEY_FLOATING_SNAPSHOT = "floating_snapshot_enabled"
        private const val KEY_PIP_RIGHT_ACTION = "pip_right_action"
        private const val KEY_PIP_BUTTONS = "pip_buttons_v2"
        private const val KEY_AUTO_PIP_ENABLED = "auto_pip_enabled"
        const val PIP_RIGHT_FWD10 = "fwd10"
        const val PIP_RIGHT_BACK10 = "back10"
        const val PIP_BTN_CC = "cc"
        const val PIP_BTN_PLAY = "play"
        const val PIP_BTN_FWD10 = "fwd10"
        const val PIP_BTN_BACK10 = "back10"
        const val PIP_BTN_MUTE = "mute"
        const val PIP_BTN_SKIP85 = "skip85"
        val VALID_PIP_BUTTONS = setOf(PIP_BTN_CC, PIP_BTN_PLAY, PIP_BTN_FWD10, PIP_BTN_BACK10, PIP_BTN_MUTE, PIP_BTN_SKIP85)
        val DEFAULT_PIP_BUTTONS = listOf(PIP_BTN_CC, PIP_BTN_PLAY, PIP_BTN_FWD10)
        const val UPDATE_CHANNEL_STABLE = "stable"
        const val UPDATE_CHANNEL_BETA = "beta"
        private const val KEY_UPDATE_CHANNEL = "update_channel"
        private const val KEY_SHOW_FAB = "show_floating_btn"
        private const val KEY_BLUR_UI_ENABLED = "blur_ui_enabled"
        private const val KEY_FAB_RIGHT = "fab_docked_right"
        private const val KEY_FAB_Y_RATIO = "fab_y_ratio"
        private const val KEY_REC_FAB_X_RATIO = "rec_fab_x_ratio"
        private const val KEY_REC_FAB_Y_RATIO = "rec_fab_y_ratio"
        private const val KEY_ASKED_NOTIF_PERM = "asked_notif_perm"
        private const val KEY_ACTIVE_ACCOUNT = "active_account_id"
        private const val KEY_ACCOUNTS_JSON = "accounts_json"
        private const val KEY_GITHUB_TOKEN = "github_update_token"
        private const val KEY_LAST_UPDATE_CHECK = "last_update_check_ms"
        private const val KEY_LAST_NOTIFIED_TAG = "last_notified_update_tag"
        private const val KEY_DEFAULT_ACC_AUTO_NAME = "default_acc_auto_name"
        private const val KEY_DEFAULT_ACC_MANUAL_NAME = "default_acc_manual_name"
        private const val KEY_DEFAULT_ACC_AVATAR = "default_acc_avatar"
        private const val KEY_OFFLINE_PLAYER_LAYOUT = "offline_player_layout_json"
        private const val KEY_OFFLINE_AUTO_PLAY = "offline_auto_play"
        private const val KEY_OFFLINE_AUTO_NEXT = "offline_auto_next"
        private const val KEY_OFFLINE_AUTO_SKIP = "offline_auto_skip_intro_outro"
        private const val KEY_OFFLINE_DEFAULT_AUDIO = "offline_default_audio"
        private const val KEY_OFFLINE_DEFAULT_SUBS = "offline_default_subs"
        const val OFFLINE_AUDIO_FILE = "file"
        const val OFFLINE_AUDIO_SUB = "sub"
        const val OFFLINE_AUDIO_DUB = "dub"
        val VALID_OFFLINE_AUDIO = setOf(OFFLINE_AUDIO_FILE, OFFLINE_AUDIO_SUB, OFFLINE_AUDIO_DUB)
        const val OFFLINE_SUBS_AUTO = "auto"
        const val OFFLINE_SUBS_EN = "en"
        const val OFFLINE_SUBS_OFF = "off"
        val VALID_OFFLINE_SUBS = setOf(OFFLINE_SUBS_AUTO, OFFLINE_SUBS_EN, OFFLINE_SUBS_OFF)
        const val SWIPE_HUD_VERTICAL = "vertical"
        const val SWIPE_HUD_HORIZONTAL = "horizontal"
        val VALID_SWIPE_HUD_STYLES = setOf(SWIPE_HUD_VERTICAL, SWIPE_HUD_HORIZONTAL)
        private const val KEY_SWIPE_HUD_STYLE = "swipe_hud_style"
        private const val KEY_EXPERIMENTAL_FMP4 = "experimental_fmp4_debug_only"
        private const val KEY_DOWNLOAD_METHOD = "download_method"
        private const val KEY_EXTENSION_REPO_URL = "extension_repo_url"
        private const val KEY_PREFERRED_EXT_PKG = "preferred_extension_pkg"
        private const val KEY_DISCORD_RPC_JSON = "discord_rpc_config_json"
        private const val KEY_DL_QUALITY = "dl_quality"
        private const val KEY_DL_LANG = "dl_lang_pref"
        private const val KEY_DL_SUBS = "dl_subs_mode"
        private const val KEY_DL_WIFI_ONLY = "dl_wifi_only"
        private const val KEY_DL_WORKERS = "dl_worker_count"
        private const val KEY_DL_ALL_AUDIO = "dl_all_audio"
        private const val KEY_LOCAL_PROXY_FALLBACK = "dl_local_proxy_fallback"
        private const val KEY_FORCE_LOCAL_PROXY_DEBUG = "dl_force_local_proxy_debug"
        private const val KEY_FULL_DEBUG_MODE = "debug_full_verbose_mode"
        private const val KEY_DL_AUTO_DELETE = "dl_auto_delete_watched"
        private const val KEY_DL_CACHE_EXTRAS = "dl_cache_extras"
        private const val KEY_APPLOCK_ENABLED = "applock_enabled"
        private const val KEY_APPLOCK_TIMEOUT = "applock_timeout_min"
        private const val KEY_APPLOCK_HIDE_RECENTS = "applock_hide_recents"
        private const val KEY_APPLOCK_RECENTS_MODE = "applock_recents_mode"
        const val RECENTS_OFF = "off"
        const val RECENTS_BLUR = "blur"
        const val RECENTS_BLACK = "black"
        val VALID_RECENTS_MODES = setOf(RECENTS_OFF, RECENTS_BLUR, RECENTS_BLACK)
        private const val KEY_APPLOCK_PIN = "applock_pin"
        private const val KEY_APPLOCK_AUTH_TYPE = "applock_auth_type"
        private const val KEY_APPLOCK_BIOMETRIC = "applock_biometric_enabled"
        const val APPLOCK_AUTH_DIGITS = "digits"
        const val APPLOCK_AUTH_PASSWORD = "password"
        const val APPLOCK_AUTH_BIOMETRIC = "biometric"
        val VALID_APPLOCK_AUTH_TYPES = setOf(APPLOCK_AUTH_DIGITS, APPLOCK_AUTH_PASSWORD, APPLOCK_AUTH_BIOMETRIC)

        const val DL_QUALITY_AUTO = "auto"
        const val DL_QUALITY_1080 = "1080p"
        const val DL_QUALITY_720 = "720p"
        const val DL_QUALITY_480 = "480p"
        const val DL_QUALITY_360 = "360p"
        val VALID_DL_QUALITIES = setOf(DL_QUALITY_AUTO, DL_QUALITY_1080, DL_QUALITY_720, DL_QUALITY_480, DL_QUALITY_360)

        const val DL_LANG_FOLLOW = "follow"
        const val DL_LANG_SUB = "sub"
        const val DL_LANG_DUB = "dub"
        val VALID_DL_LANGS = setOf(DL_LANG_FOLLOW, DL_LANG_SUB, DL_LANG_DUB)

        const val DL_SUBS_ALL = "all"
        const val DL_SUBS_EN = "en"
        const val DL_SUBS_NONE = "none"
        val VALID_DL_SUBS = setOf(DL_SUBS_ALL, DL_SUBS_EN, DL_SUBS_NONE)

        const val DOWNLOAD_METHOD_BUILTIN = "builtin"
        const val DOWNLOAD_METHOD_EXTENSION = "extension"
        const val DEFAULT_EXTENSION_REPO_URL = "https://raw.githubusercontent.com/yuzono/anime-repo/repo/index.min.json"
        const val YUZONO_REPO_GITHUB_URL = "https://github.com/yuzono/anime-extensions"

        const val DEFAULT_ACCOUNT_ID = "Default"
        const val PRELOAD_MANUAL = "manual"
        const val PRELOAD_HALF = "half"
        const val PRELOAD_FULL = "full"

        const val UNIT_SEC = "sec"
        const val UNIT_MIN = "min"

        const val DEFAULT_DOMAIN = "reanime.cz/home"
        val PRESET_DOMAINS = listOf("reanime.cz/home", "reanime.to/home", "reanime.wtf/home")

        private val LEGACY_PRESET_MAP = mapOf(
            "reanime.cz" to "reanime.cz/home",
            "reanime.to" to "reanime.to/home",
            "reanime.wtf" to "reanime.wtf/home"
        )

        fun migratePresetDomain(domain: String): String {
            return LEGACY_PRESET_MAP[domain] ?: domain
        }

        private val HOST_REGEX = Regex("^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)+$")

        fun isValidHost(host: String): Boolean {
            return host.length in 3..253 && HOST_REGEX.matches(host)
        }

        fun normalizeDomain(input: String): String {
            val cleaned = input.trim()
                .removePrefix("https://")
                .removePrefix("http://")
                .trim()
            if (cleaned.isBlank()) return ""
            val slashIdx = cleaned.indexOf('/')
            if (slashIdx < 0) {
                return cleaned.lowercase().trimEnd('.')
            }
            val host = cleaned.substring(0, slashIdx).lowercase().trimEnd('.')
            val path = cleaned.substring(slashIdx).trimEnd('/')
            return if (path.isBlank()) host else "$host$path"
        }

        fun extractHost(input: String): String {
            return normalizeDomain(input)
                .substringBefore("/")
                .substringBefore("?")
                .substringBefore("#")
                .lowercase()
                .trim()
        }

        fun baseUrlFor(domain: String): String {
            val norm = migratePresetDomain(normalizeDomain(domain).ifBlank { DEFAULT_DOMAIN })
            return "https://$norm"
        }

        fun originUrlFor(domain: String): String {
            val host = extractHost(domain).ifBlank { extractHost(DEFAULT_DOMAIN) }
            return "https://$host"
        }
    }
}
