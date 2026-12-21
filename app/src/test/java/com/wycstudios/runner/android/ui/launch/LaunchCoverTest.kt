package com.wycstudios.runner.android.ui.launch

import androidx.compose.ui.graphics.vector.PathParser
import com.wycstudios.runner.android.ui.theme.AppearanceMode
import com.wycstudios.runner.android.ui.theme.RunnerThemes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.hypot

class LaunchCoverTest {

    @Test
    fun paletteFollowsSystemAppearanceIndependentOfInAppTheme() {
        val dark = LaunchCoverSpec.palette(systemDark = true)
        assertEquals(0xFF1C1D23.toInt(), dark.backgroundArgb)
        assertEquals(0xFF00FF9C.toInt(), dark.accentArgb)
        assertEquals(0xFF9A9BA5.toInt(), dark.sloganArgb)
        assertFalse(dark.useLightSystemBars)

        val light = LaunchCoverSpec.palette(systemDark = false)
        assertEquals(0xFFE2E4E9.toInt(), light.backgroundArgb)
        assertEquals(0xFF00A66A.toInt(), light.accentArgb)
        assertEquals(0xFF555863.toInt(), light.sloganArgb)
        assertTrue(light.useLightSystemBars)

        // System-bar contrast follows launch cover while visible, then hands off to resolved app theme.
        for (mode in AppearanceMode.entries) {
            for (systemDark in listOf(true, false)) {
                val appSpec = RunnerThemes.resolve(
                    mode = mode,
                    systemDark = systemDark,
                    darkThemeId = RunnerThemes.DEFAULT_DARK_ID,
                    lightThemeId = RunnerThemes.DEFAULT_LIGHT_ID,
                )
                assertEquals(
                    "While cover is visible, bar contrast must follow systemDark=$systemDark (mode=$mode)",
                    !systemDark,
                    LaunchCoverSpec.resolveSystemBarsLight(
                        coverVisible = true,
                        systemDark = systemDark,
                        resolvedAppThemeIsLight = appSpec.isLight,
                    ),
                )
                assertEquals(
                    "Once cover finishes, bar contrast must match app theme isLight=${appSpec.isLight}",
                    appSpec.isLight,
                    LaunchCoverSpec.resolveSystemBarsLight(
                        coverVisible = false,
                        systemDark = systemDark,
                        resolvedAppThemeIsLight = appSpec.isLight,
                    ),
                )
            }
        }
    }

    @Test
    fun timelineMatchesTwoStageHoldArtworkFadeAndBackgroundFade() {
        assertEquals(400L, LaunchCoverSpec.HOLD_DURATION_MS)
        assertEquals(400L, LaunchCoverSpec.ARTWORK_FADE_START_MS)
        assertEquals(200L, LaunchCoverSpec.ARTWORK_FADE_DURATION_MS)
        assertEquals(600L, LaunchCoverSpec.ARTWORK_FADE_END_MS)
        assertEquals(600L, LaunchCoverSpec.BACKGROUND_FADE_START_MS)
        assertEquals(200L, LaunchCoverSpec.BACKGROUND_FADE_DURATION_MS)
        assertEquals(800L, LaunchCoverSpec.TOTAL_DURATION_MS)
        assertTrue(
            "Background fade must not begin before artwork fade finishes",
            LaunchCoverSpec.BACKGROUND_FADE_START_MS >= LaunchCoverSpec.ARTWORK_FADE_END_MS,
        )
    }

    @Test
    fun chevronGeometryFitsViewportAndMatchesLauncherProportions() {
        assertEquals("Where terminal agents work together.", LaunchCoverSpec.SLOGAN_TEXT)
        assertEquals(95f, LaunchCoverSpec.MARK_WIDTH_DP, 0.001f)
        assertEquals(67f, LaunchCoverSpec.MARK_HEIGHT_DP, 0.001f)
        assertEquals(22f, LaunchCoverSpec.SLOGAN_GAP_DP, 0.001f)
        assertEquals(16f, LaunchCoverSpec.SLOGAN_TEXT_SIZE_DP, 0.001f)
        assertEquals(276f, LaunchCoverSpec.SLOGAN_MIN_WIDTH_DP, 0.001f)
        assertEquals(-22f, LaunchCoverSpec.MARK_CENTER_OFFSET_Y_DP, 0.001f)

        assertEquals(3, LaunchCoverSpec.CHEVRONS.size)
        assertEquals(listOf(0.28f, 0.55f, 1.00f), LaunchCoverSpec.CHEVRONS.map { it.alpha })
        assertEquals(listOf(16.02f, 16.02f, 17.10f), LaunchCoverSpec.CHEVRONS.map { it.strokeWidthDp })

        val leftEdge = LaunchCoverSpec.CHEVRONS.first().let { it.startX - it.strokeWidthDp / 2f }
        val rightEdge = LaunchCoverSpec.CHEVRONS.last().let { it.tipX + it.strokeWidthDp / 2f }
        val topEdge = LaunchCoverSpec.CHEVRONS.minOf { it.topY - it.strokeWidthDp / 2f }
        val bottomEdge = LaunchCoverSpec.CHEVRONS.maxOf { it.bottomY + it.strokeWidthDp / 2f }
        assertTrue("Left cap must not clip: $leftEdge", leftEdge >= 0f)
        assertTrue("Right join must not clip: $rightEdge", rightEdge <= LaunchCoverSpec.MARK_WIDTH_DP)
        assertTrue("Top cap must not clip: $topEdge", topEdge >= 0f)
        assertTrue("Bottom cap must not clip: $bottomEdge", bottomEdge <= LaunchCoverSpec.MARK_HEIGHT_DP)
        assertEquals(LaunchCoverSpec.MARK_WIDTH_DP / 2f, (leftEdge + rightEdge) / 2f, 0.05f)
        assertEquals(LaunchCoverSpec.MARK_HEIGHT_DP / 2f, (topEdge + bottomEdge) / 2f, 0.05f)
    }

    @Test
    fun coldLaunchGateFiresOncePerProcessAndNeverOnRecreationOrRestore() {
        val gate = ColdLaunchCoverGate()
        assertTrue(gate.consume(hasSavedInstanceState = false))
        assertFalse(gate.consume(hasSavedInstanceState = false))
        assertFalse(gate.consume(hasSavedInstanceState = true))

        // Restored Activity on fresh process must not replay now or on later warm relaunch.
        val restoredGate = ColdLaunchCoverGate()
        assertFalse(restoredGate.consume(hasSavedInstanceState = true))
        assertFalse(restoredGate.consume(hasSavedInstanceState = false))

        // Disabled animations skip mounting the cover while still consuming the one-shot gate.
        val disabledGate = ColdLaunchCoverGate()
        assertFalse(
            LaunchCoverSpec.shouldShowCover(
                coldLaunch = disabledGate.consume(hasSavedInstanceState = false),
                animatorsEnabled = false,
            ),
        )
        assertFalse(
            LaunchCoverSpec.shouldShowCover(
                coldLaunch = disabledGate.consume(hasSavedInstanceState = false),
                animatorsEnabled = true,
            ),
        )
        assertTrue(LaunchCoverSpec.shouldShowCover(coldLaunch = true, animatorsEnabled = true))
        assertFalse(LaunchCoverSpec.shouldShowCover(coldLaunch = false, animatorsEnabled = true))
    }

    @Test
    fun playbackCompletesCleanlyWhenAnimatorsEnabledOrDisabledAndCancelsOnDetach() {
        assertEquals(LaunchCoverPlaybackMode.Animated, LaunchCoverSpec.playbackMode(true))
        assertEquals(LaunchCoverPlaybackMode.ImmediateFallback, LaunchCoverSpec.playbackMode(false))

        // Animated path: starts animators, hands off system bars once when background fade starts, completes once.
        var animatedStarts = 0
        var fallbackSchedules = 0
        var handOffs = 0
        var completions = 0
        val animated = LaunchCoverPlayback(
            onStartAnimated = { animatedStarts++ },
            onScheduleImmediateFallback = { fallbackSchedules++ },
            onHandOffSystemBars = { handOffs++ },
            onComplete = { completions++ },
        )
        animated.start(animatorsEnabled = true)
        animated.start(animatorsEnabled = true)
        assertEquals(1, animatedStarts)
        assertEquals(0, fallbackSchedules)
        assertEquals(0, handOffs)
        assertEquals(0, completions)
        assertFalse(animated.isCompleted)

        animated.onBackgroundFadeStart()
        animated.onBackgroundFadeStart()
        assertEquals(1, handOffs)
        assertEquals(0, completions)
        assertFalse(animated.isCompleted)

        animated.onAnimationEnd()
        animated.onAnimationEnd()
        assertEquals(1, handOffs)
        assertEquals(1, completions)
        assertTrue(animated.isCompleted)

        // Animators-disabled path: skips animators, hands off system bars before completing once.
        var disabledAnimatedStarts = 0
        var disabledFallbackSchedules = 0
        val disabledEvents = mutableListOf<String>()
        val disabled = LaunchCoverPlayback(
            onStartAnimated = { disabledAnimatedStarts++ },
            onScheduleImmediateFallback = { disabledFallbackSchedules++ },
            onHandOffSystemBars = { disabledEvents += "handoff" },
            onComplete = { disabledEvents += "complete" },
        )
        disabled.start(animatorsEnabled = false)
        assertEquals(0, disabledAnimatedStarts)
        assertEquals(1, disabledFallbackSchedules)
        assertTrue(disabledEvents.isEmpty())

        disabled.onFallbackTriggered()
        disabled.onFallbackTriggered()
        assertEquals(listOf("handoff", "complete"), disabledEvents)
        assertTrue(disabled.isCompleted)

        // Detach/cancel before background fade prevents late handoff or completion callbacks.
        var cancelledHandOffs = 0
        var cancelledCompletions = 0
        val cancelled = LaunchCoverPlayback(
            onStartAnimated = {},
            onScheduleImmediateFallback = {},
            onHandOffSystemBars = { cancelledHandOffs++ },
            onComplete = { cancelledCompletions++ },
        )
        cancelled.start(animatorsEnabled = true)
        cancelled.cancel()
        cancelled.onBackgroundFadeStart()
        cancelled.onAnimationEnd()
        cancelled.onFallbackTriggered()
        assertEquals(0, cancelledHandOffs)
        assertEquals(0, cancelledCompletions)
        assertFalse(cancelled.isCompleted)

        // Detach/cancel after background fade began does not fire completion.
        var midFadeHandOffs = 0
        var midFadeCompletions = 0
        val midFadeCancelled = LaunchCoverPlayback(
            onStartAnimated = {},
            onScheduleImmediateFallback = {},
            onHandOffSystemBars = { midFadeHandOffs++ },
            onComplete = { midFadeCompletions++ },
        )
        midFadeCancelled.start(animatorsEnabled = true)
        midFadeCancelled.onBackgroundFadeStart()
        midFadeCancelled.cancel()
        midFadeCancelled.onAnimationEnd()
        assertEquals(1, midFadeHandOffs)
        assertEquals(0, midFadeCompletions)
        assertFalse(midFadeCancelled.isCompleted)
    }

    @Test
    fun splashResourcesMatchPaletteAlignmentAndSafeCircle() {
        val resDir = listOf(
            File("src/main/res"),
            File("app/src/main/res"),
        ).firstOrNull { it.isDirectory }
        assertNotNull("Could not locate app res directory", resDir)

        val lightColors = File(resDir!!, "values/colors.xml").readText()
        assertTrue(lightColors.contains("""name="launch_background">#E2E4E9<"""))
        assertTrue(lightColors.contains("""name="launch_accent">#00A66A<"""))
        assertTrue(lightColors.contains("""name="launch_slogan">#555863<"""))

        val darkColors = File(resDir, "values-night/colors.xml").readText()
        assertTrue(darkColors.contains("""name="launch_background">#1C1D23<"""))
        assertTrue(darkColors.contains("""name="launch_accent">#00FF9C<"""))
        assertTrue(darkColors.contains("""name="launch_slogan">#9A9BA5<"""))

        for ((path, expectedLightBars) in listOf("values/themes.xml" to "true", "values-night/themes.xml" to "false")) {
            val xml = File(resDir, path).readText()
            assertTrue("$path missing windowBackground", xml.contains("android:windowBackground"))
            assertTrue("$path missing windowSplashScreenBackground", xml.contains("android:windowSplashScreenBackground"))
            assertTrue("$path missing windowSplashScreenAnimatedIcon", xml.contains("android:windowSplashScreenAnimatedIcon"))
            assertTrue("$path missing windowLightStatusBar=$expectedLightBars", xml.contains("""android:windowLightStatusBar">$expectedLightBars<"""))
            assertTrue("$path missing windowLightNavigationBar=$expectedLightBars", xml.contains("""android:windowLightNavigationBar">$expectedLightBars<"""))
            assertFalse("$path must not declare an icon background tile", xml.contains("windowSplashScreenIconBackgroundColor"))
        }

        val splashXml = File(resDir, "drawable/splash_mark.xml").readText()
        assertTrue(splashXml.contains("""android:width="288dp""""))
        assertTrue(splashXml.contains("""android:height="288dp""""))
        assertTrue(splashXml.contains("""android:viewportWidth="288""""))
        assertTrue(splashXml.contains("""android:viewportHeight="288""""))
        assertTrue(splashXml.contains("""android:strokeColor="@color/launch_accent""""))

        val pathMatches = Regex("""android:pathData="([^"]+)"""").findAll(splashXml).toList()
        assertEquals(3, pathMatches.size)

        val offsetX = LaunchCoverSpec.SPLASH_VIEWPORT_DP / 2f - LaunchCoverSpec.MARK_WIDTH_DP / 2f
        val offsetY = LaunchCoverSpec.SPLASH_VIEWPORT_DP / 2f + LaunchCoverSpec.MARK_CENTER_OFFSET_Y_DP - LaunchCoverSpec.MARK_HEIGHT_DP / 2f
        val splashCenter = LaunchCoverSpec.SPLASH_VIEWPORT_DP / 2f

        for ((index, chevron) in LaunchCoverSpec.CHEVRONS.withIndex()) {
            val pathData = pathMatches[index].groupValues[1]
            val nodes = PathParser().parsePathString(pathData).toNodes()
            assertEquals(3, nodes.size)

            val expectedPath = String.format(
                java.util.Locale.US,
                "M%.2f,%.2f L%.2f,%.2f L%.2f,%.2f",
                chevron.startX + offsetX,
                chevron.topY + offsetY,
                chevron.tipX + offsetX,
                chevron.midY + offsetY,
                chevron.startX + offsetX,
                chevron.bottomY + offsetY,
            )
            assertEquals("Chevron $index path mismatch in splash_mark.xml", expectedPath, pathData)

            val points = listOf(
                (chevron.startX + offsetX) to (chevron.topY + offsetY),
                (chevron.tipX + offsetX) to (chevron.midY + offsetY),
                (chevron.startX + offsetX) to (chevron.bottomY + offsetY),
            )
            for ((px, py) in points) {
                val radius = hypot(px - splashCenter, py - splashCenter) + chevron.strokeWidthDp / 2f
                assertTrue(
                    "Chevron $index point ($px, $py) exceeds 160dp safe circle: r=$radius",
                    radius <= LaunchCoverSpec.SPLASH_SAFE_CIRCLE_RADIUS_DP,
                )
            }
        }
    }
}
