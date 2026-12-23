package com.wycstudios.runner.android.ui.theme

import androidx.compose.ui.graphics.compositeOver
import com.wycstudios.runner.android.stores.AppPreferences
import com.wycstudios.runner.android.stores.CachedUpdateRelease
import com.wycstudios.runner.android.stores.PreferencesStore
import com.wycstudios.runner.android.stores.TerminalCursorStyle
import com.wycstudios.runner.android.stores.TerminalTypingMode
import com.wycstudios.runner.android.ui.components.AvatarHue
import com.wycstudios.runner.android.ui.components.PixelAvatarSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ThemeAndPreferencesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun twelvePairedThemesHaveUniqueIdsAndExpectedTokens() {
        assertEquals(12, RunnerThemes.ALL.size)
        assertEquals(6, RunnerThemes.DARK_THEMES.size)
        assertEquals(6, RunnerThemes.LIGHT_THEMES.size)
        assertEquals(12, RunnerThemes.ALL.map { it.id }.toSet().size)
        assertTrue(RunnerThemes.DARK_THEMES.none { it.isLight })
        assertTrue(RunnerThemes.LIGHT_THEMES.all { it.isLight })

        assertEquals(0xFF1C1D23L, RunnerThemes.RunnerDark.bg)
        assertEquals(0xFF24262DL, RunnerThemes.RunnerDark.panel)
        assertEquals(0xFFDCDCE0L, RunnerThemes.RunnerDark.fg)
        assertEquals(0xFF00FF9CL, RunnerThemes.RunnerDark.accent)
        assertEquals(0xFFE2E4E9L, RunnerThemes.RunnerLight.bg)
        assertEquals(0xFFECE7DFL, RunnerThemes.RunnerLight.terminal.background)
    }

    @Test
    fun themeResolutionHonorsModeSystemThemeAndInvalidFallback() {
        assertEquals(
            RunnerThemes.RunnerDark,
            RunnerThemes.resolve(AppearanceMode.Auto, systemDark = true, darkThemeId = "carbon", lightThemeId = "runner-light"),
        )
        assertEquals(
            RunnerThemes.RunnerLight,
            RunnerThemes.resolve(AppearanceMode.Auto, systemDark = false, darkThemeId = "carbon", lightThemeId = "runner-light"),
        )
        assertEquals(
            RunnerThemes.CatppuccinLatte,
            RunnerThemes.resolve(AppearanceMode.Light, systemDark = true, darkThemeId = "tokyo-night", lightThemeId = "catppuccin-latte"),
        )
        assertEquals(
            RunnerThemes.TokyoNight,
            RunnerThemes.resolve(AppearanceMode.Dark, systemDark = false, darkThemeId = "tokyo-night", lightThemeId = "catppuccin-latte"),
        )
        assertEquals(
            RunnerThemes.RunnerDark,
            RunnerThemes.resolve(AppearanceMode.Dark, systemDark = true, darkThemeId = "nonexistent", lightThemeId = "nonexistent"),
        )
        assertEquals(
            RunnerThemes.RunnerLight,
            RunnerThemes.resolve(AppearanceMode.Light, systemDark = false, darkThemeId = "nonexistent", lightThemeId = "nonexistent"),
        )
    }

    @Test
    fun preferencesStorePersistsAndNormalizesThemeAndTerminalSettings() {
        val dir = tempFolder.newFolder("prefs")
        val store = PreferencesStore(dir, defaultDeviceName = "Pixel 9")

        store.setAppearanceMode(AppearanceMode.Light)
        store.setDarkThemeId("catppuccin-mocha")
        store.setLightThemeId("rose-pine-dawn")
        store.setUiTextSizeSp(19)
        store.setTerminalFontName("System Monospace")
        store.setTerminalFontSizeSp(15)
        store.setTerminalLineHeight(1.44f)
        store.setTerminalCursorStyle(TerminalCursorStyle.Bar)
        store.setTerminalCursorBlink(true)
        store.setTerminalTypingMode(TerminalTypingMode.Draft)
        store.setTerminalKeyboardOnOpen(true)
        store.setTerminalKeepAwake(false)
        store.setAgentKeyRow(listOf("esc", "paste", "return", "esc", "invalid-token"))
        store.setShellKeyRow(listOf("tab", "^C"))
        store.setHasSkippedOnboarding(true)
        store.setKeepAliveEnabled(true)
        store.setNotifyMissionFinished(true)

        val reloaded = PreferencesStore(dir, defaultDeviceName = "Pixel 9").current
        assertEquals(AppearanceMode.Light, reloaded.appearanceMode)
        assertEquals("catppuccin-mocha", reloaded.darkThemeId)
        assertEquals("rose-pine-dawn", reloaded.lightThemeId)
        assertEquals(19, reloaded.uiTextSizeSp)
        assertEquals("System Monospace", reloaded.terminalFontName)
        assertEquals(15, reloaded.terminalFontSizeSp)
        assertEquals(1.4f, reloaded.terminalLineHeight, 0.001f)
        assertEquals(TerminalCursorStyle.Bar, reloaded.terminalCursorStyle)
        assertTrue(reloaded.terminalCursorBlink)
        assertEquals(TerminalTypingMode.Draft, reloaded.terminalTypingMode)
        assertTrue(reloaded.terminalKeyboardOnOpen)
        assertFalse(reloaded.terminalKeepAwake)
        assertEquals(listOf("esc", "paste", "return"), reloaded.agentKeyRow)
        assertEquals(listOf("tab", "^C"), reloaded.shellKeyRow)
        assertTrue(reloaded.hasSkippedOnboarding)
        assertTrue(reloaded.keepAliveEnabled)
        assertTrue(reloaded.notifyMissionFinished)

        // Clamping out-of-range values and empty key rows falls back safely.
        store.setUiTextSizeSp(99)
        store.setTerminalFontSizeSp(2)
        store.setTerminalLineHeight(Float.NaN)
        store.setAgentKeyRow(emptyList())
        assertEquals(AppPreferences.MAX_UI_TEXT_SIZE_SP, store.current.uiTextSizeSp)
        assertEquals(AppPreferences.MIN_TERMINAL_FONT_SIZE_SP, store.current.terminalFontSizeSp)
        assertEquals(AppPreferences.DEFAULT_TERMINAL_LINE_HEIGHT, store.current.terminalLineHeight, 0.001f)
        assertEquals(AppPreferences.DEFAULT_AGENT_KEY_ROW, store.current.agentKeyRow)

        // Corrupt JSON gracefully resets to defaults.
        File(dir, PreferencesStore.FILE_NAME).writeText("{corrupt")
        val recovered = PreferencesStore(dir, defaultDeviceName = "Fold 8").current
        assertEquals("Fold 8", recovered.deviceName)
        assertEquals(AppearanceMode.Auto, recovered.appearanceMode)
    }

    @Test
    fun defaultKeyRowsMigrateLegacyCtrlIAndPreserveBackwardCompatibleTokens() {
        assertEquals(
            listOf("esc", "^C", "ctrl", "tab", "paste", "return"),
            AppPreferences.DEFAULT_AGENT_KEY_ROW,
        )
        assertEquals(
            listOf("tab", "ctrl", "alt", "^C", "^D", "|"),
            AppPreferences.DEFAULT_SHELL_KEY_ROW,
        )
        assertFalse("^I" in AppPreferences.ALL_KEY_BAR_TOKENS)
        for (token in listOf("ctrl", "alt", "shiftTab", "^R", "|", "/", "@", "~", "up", "down", "left", "right", "^Z", "^L")) {
            assertTrue("Expected $token in ALL_KEY_BAR_TOKENS", token in AppPreferences.ALL_KEY_BAR_TOKENS)
        }

        // Legacy ^I migrates to tab and deduplicates cleanly against an existing tab token.
        assertEquals(
            listOf("esc", "^C", "tab", "paste", "return"),
            AppPreferences.normalizeKeyRow(
                listOf("esc", "^C", "^I", "paste", "return"),
                AppPreferences.DEFAULT_AGENT_KEY_ROW,
            ),
        )
        assertEquals(
            listOf("tab", "^C"),
            AppPreferences.normalizeKeyRow(
                listOf("tab", "^I", "^C"),
                AppPreferences.DEFAULT_SHELL_KEY_ROW,
            ),
        )
        // Legacy directional and control tokens remain valid.
        val legacySaved = listOf("up", "down", "left", "right", "^Z", "^L")
        assertEquals(legacySaved, AppPreferences.normalizeKeyRow(legacySaved, AppPreferences.DEFAULT_SHELL_KEY_ROW))

        // Persisted preferences.json with legacy ^I upgrades seamlessly on load.
        val dir = tempFolder.newFolder("legacy-key-row")
        File(dir, PreferencesStore.FILE_NAME).writeText(
            """{"agentKeyRow":["esc","^C","^I","paste","return"],"shellKeyRow":["esc","^I","up","down","^Z","^L"]}""",
        )
        val loaded = PreferencesStore(dir, defaultDeviceName = "Pixel 9").current
        assertEquals(listOf("esc", "^C", "tab", "paste", "return"), loaded.agentKeyRow)
        assertEquals(listOf("esc", "tab", "up", "down", "^Z", "^L"), loaded.shellKeyRow)
    }

    @Test
    fun pixelAvatarMatchesDesktopFnv1aHueAndMirroring() {
        assertEquals(AvatarHue.Accent, PixelAvatarSpec.hueForSeed("coder"))
        assertEquals(AvatarHue.Fixed(1), PixelAvatarSpec.hueForSeed("reviewer"))
        assertEquals(AvatarHue.Warning, PixelAvatarSpec.hueForSeed("human"))

        val cells = PixelAvatarSpec.cellsForSeed("coder")
        assertEquals(25, cells.size)
        for (row in 0 until 5) {
            assertEquals(cells[row * 5], cells[row * 5 + 4])
            assertEquals(cells[row * 5 + 1], cells[row * 5 + 3])
        }
        assertTrue(cells.any { it })
    }

    @Test
    fun updatePreferencesPersistAndRemainBackwardCompatibleWithOlderJson() {
        val legacyDir = tempFolder.newFolder("legacy-update-prefs")
        File(legacyDir, PreferencesStore.FILE_NAME).writeText(
            """{"deviceName":"Pixel 9","keepAliveEnabled":true,"skippedUpdateVersion":"0.1.2","cachedUpdateRelease":{"tagName":"v0.1.2","htmlUrl":"https://github.com/NewNoob2002/runner-android/releases/tag/v0.1.2","apkAssetName":"runner-gt-android-v0.1.2.apk","apkDownloadUrl":"https://github.com/NewNoob2002/runner-android/releases/download/v0.1.2/runner-gt-android-v0.1.2.apk","apkSizeBytes":100,"checksumsDownloadUrl":"https://github.com/NewNoob2002/runner-android/releases/download/v0.1.2/SHA256SUMS.txt"}}""",
        )
        val legacyStore = PreferencesStore(legacyDir, defaultDeviceName = "Android")
        assertEquals(0L, legacyStore.current.lastUpdateCheckEpochMs)
        assertEquals("0.1.2", legacyStore.current.skippedUpdateVersion)
        assertEquals(null, legacyStore.current.skippedUpdateChannel)
        assertEquals("production", legacyStore.current.cachedUpdateRelease?.channel)
        assertTrue(legacyStore.current.keepAliveEnabled)

        val cached = CachedUpdateRelease(
            channel = "nightly",
            tagName = "nightly",
            htmlUrl = "https://github.com/NewNoob2002/runner-android/releases/tag/nightly",
            apkAssetName = "runner-gt-android-nightly.def5678.20261222.1500.apk",
            apkDownloadUrl = "https://github.com/NewNoob2002/runner-android/releases/download/nightly/runner-gt-android-nightly.def5678.20261222.1500.apk",
            apkSizeBytes = 19_293_798L,
            checksumsDownloadUrl = "https://github.com/NewNoob2002/runner-android/releases/download/nightly/SHA256SUMS.txt",
        )
        legacyStore.recordUpdateCheckResult(epochMs = 1_766_000_000_000L, cachedRelease = cached)
        legacyStore.setSkippedUpdateVersion(" nightly.def5678.20261222.1500 ", channel = "nightly")
        val reloaded = PreferencesStore(legacyDir, defaultDeviceName = "Android")
        assertEquals(1_766_000_000_000L, reloaded.current.lastUpdateCheckEpochMs)
        assertEquals("nightly.def5678.20261222.1500", reloaded.current.skippedUpdateVersion)
        assertEquals("nightly", reloaded.current.skippedUpdateChannel)
        assertEquals(cached, reloaded.current.cachedUpdateRelease)

        // Cap raised to 64 chars (values up to 64 survive intact; longer values clamp at 64).
        val exact64 = "nightly." + "a".repeat(56)
        reloaded.setSkippedUpdateVersion(exact64 + "overflow", channel = "nightly")
        assertEquals(exact64, reloaded.current.skippedUpdateVersion)

        reloaded.setLastUpdateCheckEpochMs(-500L)
        reloaded.setSkippedUpdateVersion("   ")
        reloaded.clearCachedUpdateRelease()
        val clamped = PreferencesStore(legacyDir, defaultDeviceName = "Android")
        assertEquals(0L, clamped.current.lastUpdateCheckEpochMs)
        assertEquals(null, clamped.current.skippedUpdateVersion)
        assertEquals(null, clamped.current.skippedUpdateChannel)
        assertEquals(null, clamped.current.cachedUpdateRelease)
    }

    @Test
    fun updaterChromeMeetsWcagNormalTextContrastAcrossAllThemes() {
        for (spec in RunnerThemes.ALL) {
            val colors = RunnerColors(spec)
            val pillBg = colors.accentTint.compositeOver(colors.panel)
            assertTrue(
                "${spec.id} CTA contrast < 4.5",
                RunnerContrast.contrastRatio(colors.accentInk, colors.accentButtonBg) >= 4.5,
            )
            assertTrue(
                "${spec.id} About badge contrast < 4.5",
                RunnerContrast.contrastRatio(colors.accentText, pillBg) >= 4.5,
            )
            assertTrue(
                "${spec.id} progress readout contrast < 4.5",
                RunnerContrast.contrastRatio(colors.accentText, colors.panel) >= 4.5,
            )
            assertTrue(
                "${spec.id} error status contrast < 4.5",
                RunnerContrast.contrastRatio(colors.dangerText, colors.panel) >= 4.5,
            )
        }
        for (spec in listOf(RunnerThemes.RunnerDark, RunnerThemes.RunnerLight)) {
            val colors = RunnerColors(spec)
            assertTrue(
                "${spec.id} skipped caption contrast < 4.5",
                RunnerContrast.contrastRatio(colors.fg2, colors.panel) >= 4.5,
            )
            assertTrue(
                "${spec.id} releases button contrast < 4.5",
                RunnerContrast.contrastRatio(colors.fg2, colors.bg) >= 4.5,
            )
        }
        // Dark theme primary accent tokens remain untouched when already >= 4.5:1.
        val dark = RunnerColors(RunnerThemes.RunnerDark)
        assertEquals(dark.accent, dark.accentButtonBg)
        assertEquals(dark.accent, dark.accentText)
        assertEquals(dark.danger, dark.dangerText)
    }
}
