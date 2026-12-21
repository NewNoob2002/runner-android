package com.wycstudios.runner.android.ui.launch

import java.util.concurrent.atomic.AtomicBoolean

data class LaunchCoverPalette(
    val backgroundArgb: Int,
    val accentArgb: Int,
    val sloganArgb: Int,
    val useLightSystemBars: Boolean,
)

data class LaunchChevron(
    val startX: Float,
    val tipX: Float,
    val topY: Float,
    val midY: Float,
    val bottomY: Float,
    val strokeWidthDp: Float,
    val alpha: Float,
)

enum class LaunchCoverPlaybackMode {
    Animated,
    ImmediateFallback,
}

/**
 * Process-scoped one-shot gate ensuring the cold-launch cover plays at most once per process start
 * and never replays on Activity recreation, fold/unfold, rotation, or background resume.
 */
class ColdLaunchCoverGate {
    private val pending = AtomicBoolean(true)

    fun consume(hasSavedInstanceState: Boolean = false): Boolean {
        val firstInProcess = pending.compareAndSet(true, false)
        return firstInProcess && !hasSavedInstanceState
    }
}

internal class LaunchCoverPlayback(
    private val onStartAnimated: () -> Unit,
    private val onScheduleImmediateFallback: () -> Unit,
    private val onHandOffSystemBars: () -> Unit,
    private val onComplete: () -> Unit,
) {
    private var started = false
    private var cancelled = false
    private var systemBarsHandedOff = false
    private var completed = false

    val isCompleted: Boolean
        get() = completed

    fun start(animatorsEnabled: Boolean) {
        if (started || cancelled || completed) return
        started = true
        when (LaunchCoverSpec.playbackMode(animatorsEnabled)) {
            LaunchCoverPlaybackMode.Animated -> onStartAnimated()
            LaunchCoverPlaybackMode.ImmediateFallback -> onScheduleImmediateFallback()
        }
    }

    fun onBackgroundFadeStart() {
        if (cancelled || completed) return
        handOffSystemBarsOnce()
    }

    fun onAnimationEnd() {
        if (cancelled) return
        completeOnce()
    }

    fun onFallbackTriggered() {
        if (cancelled) return
        completeOnce()
    }

    fun cancel() {
        cancelled = true
    }

    private fun handOffSystemBarsOnce() {
        if (systemBarsHandedOff) return
        systemBarsHandedOff = true
        onHandOffSystemBars()
    }

    private fun completeOnce() {
        if (completed) return
        completed = true
        handOffSystemBarsOnce()
        onComplete()
    }
}

object LaunchCoverSpec {
    const val SLOGAN_TEXT: String = "Where terminal agents work together."

    const val MARK_WIDTH_DP: Float = 95f
    const val MARK_HEIGHT_DP: Float = 67f
    const val SLOGAN_GAP_DP: Float = 22f
    const val SLOGAN_TEXT_SIZE_DP: Float = 16f
    const val SLOGAN_MIN_WIDTH_DP: Float = 276f
    const val SLOGAN_HEIGHT_DP: Float = 22f
    const val LOCKUP_HEIGHT_DP: Float = MARK_HEIGHT_DP + SLOGAN_GAP_DP + SLOGAN_HEIGHT_DP

    // Lockup (mark + gap + slogan) is centered vertically in the window; splash_mark.xml uses this
    // same vertical offset inside its 288x288 dp viewport so OS splash -> LaunchCoverView has zero jump.
    const val MARK_CENTER_OFFSET_Y_DP: Float = -(SLOGAN_GAP_DP + SLOGAN_HEIGHT_DP) / 2f

    const val SPLASH_VIEWPORT_DP: Float = 288f
    const val SPLASH_SAFE_CIRCLE_RADIUS_DP: Float = 80f

    const val HOLD_DURATION_MS: Long = 400L
    const val ARTWORK_FADE_START_MS: Long = HOLD_DURATION_MS
    const val ARTWORK_FADE_DURATION_MS: Long = 200L
    const val ARTWORK_FADE_END_MS: Long = ARTWORK_FADE_START_MS + ARTWORK_FADE_DURATION_MS
    const val BACKGROUND_FADE_START_MS: Long = ARTWORK_FADE_END_MS
    const val BACKGROUND_FADE_DURATION_MS: Long = 200L
    const val TOTAL_DURATION_MS: Long = BACKGROUND_FADE_START_MS + BACKGROUND_FADE_DURATION_MS

    val DARK_PALETTE = LaunchCoverPalette(
        backgroundArgb = 0xFF1C1D23.toInt(),
        accentArgb = 0xFF00FF9C.toInt(),
        sloganArgb = 0xFF9A9BA5.toInt(),
        useLightSystemBars = false,
    )

    val LIGHT_PALETTE = LaunchCoverPalette(
        backgroundArgb = 0xFFE2E4E9.toInt(),
        accentArgb = 0xFF00A66A.toInt(),
        sloganArgb = 0xFF555863.toInt(),
        useLightSystemBars = true,
    )

    // Proportions from ic_launcher_foreground.xml scaled to the 95x67 dp viewport.
    val CHEVRONS: List<LaunchChevron> = listOf(
        LaunchChevron(
            startX = 8.07f,
            tipX = 32.99f,
            topY = 8.58f,
            midY = 33.50f,
            bottomY = 58.42f,
            strokeWidthDp = 16.02f,
            alpha = 0.28f,
        ),
        LaunchChevron(
            startX = 34.77f,
            tipX = 59.69f,
            topY = 8.58f,
            midY = 33.50f,
            bottomY = 58.42f,
            strokeWidthDp = 16.02f,
            alpha = 0.55f,
        ),
        LaunchChevron(
            startX = 61.47f,
            tipX = 86.39f,
            topY = 8.58f,
            midY = 33.50f,
            bottomY = 58.42f,
            strokeWidthDp = 17.10f,
            alpha = 1.00f,
        ),
    )

    fun palette(systemDark: Boolean): LaunchCoverPalette =
        if (systemDark) DARK_PALETTE else LIGHT_PALETTE

    fun resolveSystemBarsLight(
        coverVisible: Boolean,
        systemDark: Boolean,
        resolvedAppThemeIsLight: Boolean,
    ): Boolean = if (coverVisible) palette(systemDark).useLightSystemBars else resolvedAppThemeIsLight

    fun playbackMode(animatorsEnabled: Boolean): LaunchCoverPlaybackMode =
        if (animatorsEnabled) LaunchCoverPlaybackMode.Animated else LaunchCoverPlaybackMode.ImmediateFallback

    fun shouldShowCover(coldLaunch: Boolean, animatorsEnabled: Boolean): Boolean =
        coldLaunch && playbackMode(animatorsEnabled) == LaunchCoverPlaybackMode.Animated
}
