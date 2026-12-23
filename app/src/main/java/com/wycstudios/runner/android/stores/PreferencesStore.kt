package com.wycstudios.runner.android.stores

import com.wycstudios.runner.android.models.RouteKind
import com.wycstudios.runner.android.services.update.ReleaseChannel
import com.wycstudios.runner.android.ui.theme.AppearanceMode
import com.wycstudios.runner.android.ui.theme.RunnerThemes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.util.UUID
import kotlin.math.roundToInt

@Serializable
enum class TerminalCursorStyle {
    @SerialName("block")
    Block,

    @SerialName("bar")
    Bar,

    @SerialName("line")
    Line,
}

@Serializable
enum class TerminalTypingMode {
    @SerialName("live")
    Live,

    @SerialName("draft")
    Draft,
}

@Serializable
data class CachedUpdateRelease(
    val channel: String = ReleaseChannel.Production.wireValue,
    val tagName: String,
    val htmlUrl: String,
    val apkAssetName: String,
    val apkDownloadUrl: String,
    val apkSizeBytes: Long = 0L,
    val checksumsDownloadUrl: String,
    val publishedAt: String? = null,
)

@Serializable
data class AppPreferences(
    val deviceName: String = "Android",
    val defaultRoutePriority: List<RouteKind> = RouteKind.defaultPriority(),
    val keepAliveEnabled: Boolean = false,
    val appearanceMode: AppearanceMode = AppearanceMode.Auto,
    val darkThemeId: String = RunnerThemes.DEFAULT_DARK_ID,
    val lightThemeId: String = RunnerThemes.DEFAULT_LIGHT_ID,
    val uiTextSizeSp: Int = DEFAULT_UI_TEXT_SIZE_SP,
    val terminalFontName: String = DEFAULT_TERMINAL_FONT,
    val terminalFontSizeSp: Int = DEFAULT_TERMINAL_FONT_SIZE_SP,
    val terminalLineHeight: Float = DEFAULT_TERMINAL_LINE_HEIGHT,
    val terminalCursorStyle: TerminalCursorStyle = TerminalCursorStyle.Block,
    val terminalCursorBlink: Boolean = false,
    val terminalTypingMode: TerminalTypingMode = TerminalTypingMode.Live,
    val terminalKeyboardOnOpen: Boolean = false,
    val terminalKeepAwake: Boolean = true,
    val agentKeyRow: List<String> = DEFAULT_AGENT_KEY_ROW,
    val shellKeyRow: List<String> = DEFAULT_SHELL_KEY_ROW,
    val hasSkippedOnboarding: Boolean = false,
    val telemetryEnabled: Boolean = true,
    val telemetryInstallId: String? = null,
    val telemetryLastSentAtIso: String? = null,
    val telemetryRouteLastUsedMs: Map<String, Long> = emptyMap(),
    val idleAutoSleepMinutes: Int = DEFAULT_IDLE_AUTO_SLEEP_MINUTES,
    val notifyNeedsYou: Boolean = true,
    val notifyMissionAsk: Boolean = true,
    val notifyMissionFinished: Boolean = false,
    val lastUpdateCheckEpochMs: Long = 0L,
    val skippedUpdateVersion: String? = null,
    val skippedUpdateChannel: String? = null,
    val cachedUpdateRelease: CachedUpdateRelease? = null,
) {
    fun normalized(defaultDeviceName: String = "Android"): AppPreferences {
        val normalizedSkippedVersion = skippedUpdateVersion?.trim()?.takeIf { it.isNotEmpty() }?.take(64)
        val normalizedSkippedChannel = if (normalizedSkippedVersion == null) {
            null
        } else {
            skippedUpdateChannel?.trim()?.takeIf { it.isNotEmpty() }?.take(32)
        }
        return copy(
            deviceName = deviceName.trim().ifEmpty { defaultDeviceName }.take(64),
            defaultRoutePriority = RouteKind.normalizePriority(defaultRoutePriority),
            darkThemeId = RunnerThemes.darkById(darkThemeId).id,
            lightThemeId = RunnerThemes.lightById(lightThemeId).id,
            uiTextSizeSp = uiTextSizeSp.coerceIn(MIN_UI_TEXT_SIZE_SP, MAX_UI_TEXT_SIZE_SP),
            terminalFontName = if (terminalFontName in SUPPORTED_TERMINAL_FONTS) terminalFontName else DEFAULT_TERMINAL_FONT,
            terminalFontSizeSp = terminalFontSizeSp.coerceIn(MIN_TERMINAL_FONT_SIZE_SP, MAX_TERMINAL_FONT_SIZE_SP),
            terminalLineHeight = normalizeLineHeight(terminalLineHeight),
            agentKeyRow = normalizeKeyRow(agentKeyRow, DEFAULT_AGENT_KEY_ROW),
            shellKeyRow = normalizeKeyRow(shellKeyRow, DEFAULT_SHELL_KEY_ROW),
            telemetryInstallId = telemetryInstallId?.takeIf { telemetryEnabled && INSTALL_ID.matches(it) },
            telemetryRouteLastUsedMs = telemetryRouteLastUsedMs.filterKeys { telemetryEnabled && it in TELEMETRY_ROUTES },
            idleAutoSleepMinutes = normalizeIdleAutoSleepMinutes(idleAutoSleepMinutes),
            lastUpdateCheckEpochMs = lastUpdateCheckEpochMs.coerceAtLeast(0L),
            skippedUpdateVersion = normalizedSkippedVersion,
            skippedUpdateChannel = normalizedSkippedChannel,
        )
    }

    companion object {
        private val INSTALL_ID = Regex("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}")
        private val TELEMETRY_ROUTES = setOf("lan", "relay", "tailscale")

        const val MIN_UI_TEXT_SIZE_SP: Int = 14
        const val DEFAULT_UI_TEXT_SIZE_SP: Int = 17
        const val MAX_UI_TEXT_SIZE_SP: Int = 20

        const val MIN_TERMINAL_FONT_SIZE_SP: Int = 10
        const val DEFAULT_TERMINAL_FONT_SIZE_SP: Int = 13
        const val MAX_TERMINAL_FONT_SIZE_SP: Int = 20

        const val MIN_TERMINAL_LINE_HEIGHT: Float = 1.0f
        const val DEFAULT_TERMINAL_LINE_HEIGHT: Float = 1.2f
        const val MAX_TERMINAL_LINE_HEIGHT: Float = 1.6f

        const val IDLE_AUTO_SLEEP_NEVER: Int = 0
        const val DEFAULT_IDLE_AUTO_SLEEP_MINUTES: Int = 30
        val IDLE_AUTO_SLEEP_OPTIONS_MINUTES: List<Int> = listOf(15, 30, 60, IDLE_AUTO_SLEEP_NEVER)

        fun normalizeIdleAutoSleepMinutes(raw: Int): Int =
            if (raw <= 0) IDLE_AUTO_SLEEP_NEVER else raw.coerceIn(5, 240)

        fun formatIdleAutoSleepLabel(minutes: Int): String =
            if (minutes <= 0) "Never" else "$minutes min"
        const val DEFAULT_TERMINAL_FONT: String = "JetBrains Mono"
        val SUPPORTED_TERMINAL_FONTS: List<String> = listOf("JetBrains Mono", "System Monospace")

        val ALL_KEY_BAR_TOKENS: List<String> = listOf(
            "esc",
            "tab",
            "shiftTab",
            "ctrl",
            "alt",
            "^C",
            "^D",
            "^Z",
            "^L",
            "^R",
            "paste",
            "return",
            "up",
            "down",
            "left",
            "right",
            "|",
            "/",
            "@",
            "~",
        )

        val DEFAULT_AGENT_KEY_ROW: List<String> = listOf("esc", "^C", "ctrl", "tab", "paste", "return")
        val DEFAULT_SHELL_KEY_ROW: List<String> = listOf("tab", "ctrl", "alt", "^C", "^D", "|")

        fun normalizeLineHeight(raw: Float): Float {
            if (!raw.isFinite()) return DEFAULT_TERMINAL_LINE_HEIGHT
            val clamped = raw.coerceIn(MIN_TERMINAL_LINE_HEIGHT, MAX_TERMINAL_LINE_HEIGHT)
            return (clamped * 10f).roundToInt() / 10f
        }

        fun normalizeKeyRow(raw: List<String>, fallback: List<String>): List<String> {
            val cleaned = raw
                .map { token ->
                    when (val trimmed = token.trim()) {
                        "^I" -> "tab"
                        else -> trimmed
                    }
                }
                .filter { it.isNotEmpty() && it in ALL_KEY_BAR_TOKENS }
                .distinct()
            return cleaned.ifEmpty { fallback }
        }
    }
}

/**
 * Process-scoped atomic preferences store (`preferences.json`).
 */
class PreferencesStore(
    private val rootDir: File,
    private val defaultDeviceName: String = "Android",
) {
    private val lock = Any()
    private val file = File(rootDir, FILE_NAME)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    private val _preferences = MutableStateFlow(loadInternal())
    val preferences: StateFlow<AppPreferences> = _preferences.asStateFlow()

    val current: AppPreferences
        get() = _preferences.value

    fun setDefaultRoutePriority(order: List<RouteKind>) = update {
        it.copy(defaultRoutePriority = RouteKind.normalizePriority(order))
    }

    fun setDeviceName(name: String) = update {
        it.copy(deviceName = name.trim().ifEmpty { defaultDeviceName }.take(64))
    }

    fun setKeepAliveEnabled(enabled: Boolean) = update {
        it.copy(keepAliveEnabled = enabled)
    }

    fun setAppearanceMode(mode: AppearanceMode) = update {
        it.copy(appearanceMode = mode)
    }

    fun setDarkThemeId(themeId: String) = update {
        it.copy(darkThemeId = RunnerThemes.darkById(themeId).id)
    }

    fun setLightThemeId(themeId: String) = update {
        it.copy(lightThemeId = RunnerThemes.lightById(themeId).id)
    }

    fun setUiTextSizeSp(sizeSp: Int) = update {
        it.copy(uiTextSizeSp = sizeSp.coerceIn(AppPreferences.MIN_UI_TEXT_SIZE_SP, AppPreferences.MAX_UI_TEXT_SIZE_SP))
    }

    fun setTerminalFontName(fontName: String) = update {
        val next = if (fontName in AppPreferences.SUPPORTED_TERMINAL_FONTS) fontName else AppPreferences.DEFAULT_TERMINAL_FONT
        it.copy(terminalFontName = next)
    }

    fun setTerminalFontSizeSp(sizeSp: Int) = update {
        it.copy(
            terminalFontSizeSp = sizeSp.coerceIn(
                AppPreferences.MIN_TERMINAL_FONT_SIZE_SP,
                AppPreferences.MAX_TERMINAL_FONT_SIZE_SP,
            ),
        )
    }

    fun setTerminalLineHeight(lineHeight: Float) = update {
        it.copy(terminalLineHeight = AppPreferences.normalizeLineHeight(lineHeight))
    }

    fun setTerminalCursorStyle(style: TerminalCursorStyle) = update {
        it.copy(terminalCursorStyle = style)
    }

    fun setTerminalCursorBlink(blink: Boolean) = update {
        it.copy(terminalCursorBlink = blink)
    }

    fun setTerminalTypingMode(mode: TerminalTypingMode) = update {
        it.copy(terminalTypingMode = mode)
    }

    fun setTerminalKeyboardOnOpen(show: Boolean) = update {
        it.copy(terminalKeyboardOnOpen = show)
    }

    fun setTerminalKeepAwake(keepAwake: Boolean) = update {
        it.copy(terminalKeepAwake = keepAwake)
    }

    fun setAgentKeyRow(keys: List<String>) = update {
        it.copy(agentKeyRow = AppPreferences.normalizeKeyRow(keys, AppPreferences.DEFAULT_AGENT_KEY_ROW))
    }

    fun setShellKeyRow(keys: List<String>) = update {
        it.copy(shellKeyRow = AppPreferences.normalizeKeyRow(keys, AppPreferences.DEFAULT_SHELL_KEY_ROW))
    }

    fun resetKeyRows() = update {
        it.copy(
            agentKeyRow = AppPreferences.DEFAULT_AGENT_KEY_ROW,
            shellKeyRow = AppPreferences.DEFAULT_SHELL_KEY_ROW,
        )
    }

    fun setHasSkippedOnboarding(skipped: Boolean) = update {
        it.copy(hasSkippedOnboarding = skipped)
    }

    fun setTelemetryEnabled(enabled: Boolean) = update {
        it.copy(
            telemetryEnabled = enabled,
            telemetryInstallId = if (enabled) it.telemetryInstallId ?: UUID.randomUUID().toString() else null,
        )
    }

    fun resetTelemetryInstallId() = update {
        if (!it.telemetryEnabled) return@update it
        var id: String
        do {
            id = UUID.randomUUID().toString()
        } while (id == it.telemetryInstallId)
        it.copy(telemetryInstallId = id)
    }

    fun prepareHeartbeat(nowMs: Long, activeRoute: RouteKind? = null) = update {
        if (!it.telemetryEnabled) return@update it
        it.copy(
            telemetryInstallId = it.telemetryInstallId ?: UUID.randomUUID().toString(),
            telemetryRouteLastUsedMs = it.recentRoutes(nowMs, activeRoute),
        )
    }

    fun recordTelemetryRoute(route: RouteKind, nowMs: Long) = update {
        if (!it.telemetryEnabled) return@update it
        it.copy(telemetryRouteLastUsedMs = it.recentRoutes(nowMs, route))
    }

    private fun AppPreferences.recentRoutes(nowMs: Long, route: RouteKind?): Map<String, Long> {
        val recent = telemetryRouteLastUsedMs.filterValues { it in (nowMs - 7 * 86_400_000L)..nowMs }
        val key = route?.wireName ?: return recent
        val last = recent[key]
        if (last != null && nowMs - last < 60_000L) return recent
        return recent + (key to nowMs)
    }

    fun recordHeartbeatSuccess(at: Instant) = update {
        it.copy(telemetryLastSentAtIso = at.toString())
    }

    fun setIdleAutoSleepMinutes(minutes: Int) = update {
        it.copy(idleAutoSleepMinutes = AppPreferences.normalizeIdleAutoSleepMinutes(minutes))
    }

    fun setNotifyNeedsYou(enabled: Boolean) = update {
        it.copy(notifyNeedsYou = enabled)
    }

    fun setNotifyMissionAsk(enabled: Boolean) = update {
        it.copy(notifyMissionAsk = enabled)
    }

    fun setNotifyMissionFinished(enabled: Boolean) = update {
        it.copy(notifyMissionFinished = enabled)
    }

    fun setLastUpdateCheckEpochMs(epochMs: Long) = update {
        it.copy(lastUpdateCheckEpochMs = epochMs.coerceAtLeast(0L))
    }

    fun setSkippedUpdateVersion(version: String?, channel: String? = null) = update {
        val normalizedVersion = version?.trim()?.takeIf { v -> v.isNotEmpty() }?.take(64)
        val normalizedChannel = if (normalizedVersion == null) {
            null
        } else {
            channel?.trim()?.takeIf { ch -> ch.isNotEmpty() }?.take(32)
        }
        it.copy(
            skippedUpdateVersion = normalizedVersion,
            skippedUpdateChannel = normalizedChannel,
        )
    }

    fun recordUpdateCheckResult(epochMs: Long, cachedRelease: CachedUpdateRelease?) = update {
        it.copy(
            lastUpdateCheckEpochMs = epochMs.coerceAtLeast(0L),
            cachedUpdateRelease = cachedRelease,
        )
    }

    fun clearCachedUpdateRelease() = update {
        it.copy(cachedUpdateRelease = null)
    }

    private fun update(transform: (AppPreferences) -> AppPreferences) = synchronized(lock) {
        val next = transform(_preferences.value).normalized(defaultDeviceName)
        if (next == _preferences.value) return
        saveAtomic(next)
        _preferences.value = next
    }

    private fun loadInternal(): AppPreferences {
        if (!file.exists()) return AppPreferences(deviceName = defaultDeviceName)
        return try {
            val loaded = json.decodeFromString(AppPreferences.serializer(), file.readText(Charsets.UTF_8))
            loaded.normalized(defaultDeviceName)
        } catch (_: Exception) {
            AppPreferences(deviceName = defaultDeviceName)
        }
    }

    private fun saveAtomic(prefs: AppPreferences) {
        if (!rootDir.exists()) rootDir.mkdirs()
        val bytes = json.encodeToString(AppPreferences.serializer(), prefs).toByteArray(Charsets.UTF_8)
        val tmp = File.createTempFile("preferences-", ".tmp", rootDir)
        try {
            FileOutputStream(tmp).use { fos ->
                fos.write(bytes)
                fos.flush()
                fos.fd.sync()
            }
            try {
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: Exception) {
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (err: Throwable) {
            tmp.delete()
            throw err
        }
    }

    companion object {
        const val FILE_NAME: String = "preferences.json"
    }
}
