package com.obitoabyss.reanimex.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import com.obitoabyss.reanimex.data.AppSettings
import com.obitoabyss.reanimex.data.DebugLogEntry
import com.obitoabyss.reanimex.ui.ReAnimePillBar
import com.obitoabyss.reanimex.web.DiscordRpcConnectionState
import com.obitoabyss.reanimex.web.DownloadProgressState
import com.obitoabyss.reanimex.web.EpisodeDownloadMeta
import com.obitoabyss.reanimex.web.InstalledAniyomiExtension
import com.obitoabyss.reanimex.web.QueuedDownloadItem
import com.obitoabyss.reanimex.web.RemoteAniyomiExtension
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Grouped read-only UI state for [com.obitoabyss.reanimex.ui.SettingsSheet] and its modular tabs.
 * Note: [downloadProgressFlow] is passed as a [StateFlow] rather than a collected snapshot Map so
 * 250 ms download ticks only recompose the Saved tab instead of the entire Settings sheet.
 */
data class SettingsUiState(
    val settings: AppSettings,
    val hlsCacheBytes: Long,
    val hlsPinnedCount: Int,
    val episodeDownloads: List<EpisodeDownloadMeta> = emptyList(),
    val downloadProgressFlow: StateFlow<Map<String, DownloadProgressState>> = MutableStateFlow(emptyMap()),
    val downloadQueue: List<QueuedDownloadItem> = emptyList(),
    val isQueuePaused: Boolean = false,
    val hlsHits: Int,
    val hlsPrefetched: Int,
    val debugEntries: List<DebugLogEntry>,
    val statusMessage: String?,
    val isBusy: Boolean,
    val backdropBitmap: ImageBitmap? = null,
    val multiProfileSupported: Boolean = false,
    val deviceRamGb: Int = 6,
    val autoStackCap: Int = 4,
    val activeStackDepth: Int = 1,
    val isCheckingUpdate: Boolean = false,
    val installedExtensions: List<InstalledAniyomiExtension> = emptyList(),
    val remoteExtensions: List<RemoteAniyomiExtension> = emptyList(),
    val extensionStatusText: String? = null,
    val isCheckingExtensions: Boolean = false,
    val installingExtensionPkg: String? = null,
    val installingExtensionProgress: Float = 0f,
    val discordRpcState: DiscordRpcConnectionState = DiscordRpcConnectionState.OFF,
    val discordRpcStatusText: String = "Off",
    val queueDeferReason: String? = null
)

/**
 * Grouped action callbacks for [com.obitoabyss.reanimex.ui.SettingsSheet] and its modular tabs.
 */
data class SettingsActions(
    val onDismiss: () -> Unit,
    val onSelectDomain: (String) -> Unit,
    val onRemoveCustomDomain: (String) -> Unit,
    val onUpdateFlags: (
        adBlock: Boolean?,
        hlsPrefetch: Boolean?,
        usbDebug: Boolean?,
        devTools: Boolean?,
        floatingSnap: Boolean?
    ) -> Unit,
    val onUpdateHlsSettings: (
        preloadMode: String?,
        manualSeconds: Int?,
        manualUnit: String?,
        cacheLimitMb: Int?,
        retentionDays: Int?
    ) -> Unit,
    val onUpdatePipRightAction: (String) -> Unit = {},
    val onUpdatePipButtons: (List<String>) -> Unit = {},
    val onToggleAutoPip: (Boolean) -> Unit = {},
    val onOpenBatterySettings: () -> Unit,
    val onClearHlsCache: () -> Unit,
    val onWatchDownload: (String) -> Unit = {},
    val onPlayOfflineEpisode: (EpisodeDownloadMeta) -> Unit = {},
    val onReorderQueue: (Int, Int) -> Unit = { _, _ -> },
    val onReorderQueueKeys: (List<String>) -> Unit = {},
    val onCancelDownload: (String) -> Unit = {},
    val onDeleteDownload: (String) -> Unit = {},
    val onClearAllDownloads: () -> Unit = {},
    val onPauseResumeQueue: () -> Unit = {},
    val onPauseEpisode: (String) -> Unit = {},
    val onResumeEpisode: (String) -> Unit = {},
    val onMoveQueueTop: (String) -> Unit = {},
    val onRetryEpisode: (String) -> Unit = {},
    val onRetryAllFailed: () -> Unit = {},
    val onClearQueue: () -> Unit = {},
    val onExportDownload: (String) -> Unit = {},
    val onCopyDebugLogs: () -> Unit,
    val onExportDebugLogFile: () -> Unit = {},
    val onToggleFullDebugMode: (Boolean) -> Unit = {},
    val onOpenDevToolsExporter: () -> Unit = {},
    val onClearDebugLogs: () -> Unit,
    val onRefreshDebugLogs: () -> Unit,
    val onSelectAccount: (String) -> Unit = {},
    val onAddAccount: (String) -> Unit = {},
    val onRenameAccount: (String, String) -> Unit = { _, _ -> },
    val onDeleteAccount: (String) -> Unit = {},
    val onUpdateStackedLimit: (Int) -> Unit = {},
    val onSaveGithubToken: (String) -> Unit = {},
    val onCheckUpdates: () -> Unit = {},
    val onUpdateDownloadMethod: (String) -> Unit = {},
    val onSaveExtensionRepoUrl: (String) -> Unit = {},
    val onSelectPreferredExtension: (String) -> Unit = {},
    val onCheckExtensionUpdates: (String) -> Unit = {},
    val onInstallExtension: (RemoteAniyomiExtension) -> Unit = {},
    val onUninstallExtension: (String) -> Unit = {},
    val onRefreshInstalledExtensions: () -> Unit = {},
    val onOpenDiscordRpcSettings: () -> Unit = {},
    val onUpdateDownloadOptions: (
        quality: String?,
        langPref: String?,
        subsMode: String?,
        wifiOnly: Boolean?,
        workerCount: Int?,
        allAudio: Boolean?,
        autoDeleteWatched: Boolean?,
        cacheExtras: Boolean?
    ) -> Unit = { _, _, _, _, _, _, _, _ -> },
    val onUpdateOfflineDefaults: (audio: String?, subs: String?) -> Unit = { _, _ -> },
    val onToggleLocalProxyFallback: (Boolean) -> Unit = {},
    val onToggleForceLocalProxyDebug: (Boolean) -> Unit = {},
    val onToggleBlurUi: (Boolean) -> Unit = {},
    val onUpdateAppLock: (
        enabled: Boolean?,
        timeoutMin: Int?,
        hideRecents: Boolean?,
        pin: String?,
        recentsMode: String?
    ) -> Unit = { _, _, _, _, _ -> },
    val onShowCurrentChangelog: () -> Unit = {},
    val onReloadPage: () -> Unit,
    val onGoHome: () -> Unit
)

internal fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024.0) String.format("%.2f GB", mb / 1024.0)
    else if (mb >= 1.0) String.format("%.1f MB", mb)
    else String.format("%.0f KB", bytes / 1024.0)
}

internal fun formatEta(seconds: Long): String {
    if (seconds <= 0L) return ""
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return when {
        h > 0 -> "${h}h ${m}m"
        m > 0 -> "${m}m ${s}s"
        else -> "${s}s"
    }
}

@Composable
internal fun UnifiedSegmentedTrack(
    options: List<Pair<String, String>>,
    selectedKey: String,
    onSelect: (String) -> Unit
) {
    ReAnimePillBar(
        options = options,
        selectedKey = selectedKey,
        onSelect = onSelect
    )
}
