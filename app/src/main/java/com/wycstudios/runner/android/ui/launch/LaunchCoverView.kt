package com.wycstudios.runner.android.ui.launch

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.view.OneShotPreDrawListener
import androidx.core.view.doOnPreDraw
import com.wycstudios.runner.android.R
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

// Programmatic-only full-window overlay mounted above Compose in MainActivity.
@SuppressLint("ViewConstructor")
class LaunchCoverView(
    context: Context,
    private val onHandOffSystemBars: () -> Unit,
) : FrameLayout(context) {

    private val backgroundView: View
    private val artworkContainer: ArtworkContainerView

    private var preDrawListener: OneShotPreDrawListener? = null
    private var animatorSet: AnimatorSet? = null

    private val fallbackRunnable: Runnable = Runnable {
        playback.onFallbackTriggered()
    }

    private val playback: LaunchCoverPlayback = LaunchCoverPlayback(
        onStartAnimated = ::startTwoStageFade,
        onScheduleImmediateFallback = { post(fallbackRunnable) },
        onHandOffSystemBars = onHandOffSystemBars,
        onComplete = ::detachSelf,
    )

    init {
        isClickable = false
        isFocusable = false
        isFocusableInTouchMode = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS

        val bgColor = context.getColor(R.color.launch_background)
        val accentColor = context.getColor(R.color.launch_accent)
        val sloganColor = context.getColor(R.color.launch_slogan)

        backgroundView = View(context).apply {
            setBackgroundColor(bgColor)
            isClickable = false
            isFocusable = false
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        addView(
            backgroundView,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
        )

        artworkContainer = ArtworkContainerView(
            context = context,
            accentColor = accentColor,
            sloganColor = sloganColor,
        )
        addView(
            artworkContainer,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
        )
    }

    override fun dispatchTouchEvent(ev: MotionEvent?): Boolean = false

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (preDrawListener == null && !playback.isCompleted) {
            preDrawListener = doOnPreDraw {
                preDrawListener = null
                if (isAttachedToWindow) {
                    playback.start(ValueAnimator.areAnimatorsEnabled())
                }
            }
        }
    }

    override fun onDetachedFromWindow() {
        preDrawListener?.removeListener()
        preDrawListener = null
        removeCallbacks(fallbackRunnable)
        playback.cancel()
        animatorSet?.let { set ->
            set.removeAllListeners()
            set.childAnimations.forEach { it.removeAllListeners() }
            set.cancel()
        }
        animatorSet = null
        artworkContainer.setLayerType(LAYER_TYPE_NONE, null)
        super.onDetachedFromWindow()
    }

    private fun startTwoStageFade() {
        val artworkFade = ObjectAnimator.ofFloat(artworkContainer, View.ALPHA, 1f, 0f).apply {
            startDelay = LaunchCoverSpec.HOLD_DURATION_MS
            duration = LaunchCoverSpec.ARTWORK_FADE_DURATION_MS
            interpolator = DecelerateInterpolator()
            addListener(
                object : AnimatorListenerAdapter() {
                    override fun onAnimationStart(animation: Animator) {
                        artworkContainer.setLayerType(LAYER_TYPE_HARDWARE, null)
                    }

                    override fun onAnimationEnd(animation: Animator) {
                        artworkContainer.setLayerType(LAYER_TYPE_NONE, null)
                        artworkContainer.visibility = INVISIBLE
                    }

                    override fun onAnimationCancel(animation: Animator) {
                        artworkContainer.setLayerType(LAYER_TYPE_NONE, null)
                    }
                },
            )
        }

        val backgroundFade = ObjectAnimator.ofFloat(backgroundView, View.ALPHA, 1f, 0f).apply {
            duration = LaunchCoverSpec.BACKGROUND_FADE_DURATION_MS
            interpolator = DecelerateInterpolator()
            addListener(
                object : AnimatorListenerAdapter() {
                    override fun onAnimationStart(animation: Animator) {
                        // Hand off system bar contrast as the opaque launch background begins
                        // revealing the app so SystemUI's IPC lands mid-fade rather than after it.
                        playback.onBackgroundFadeStart()
                    }
                },
            )
        }

        val set = AnimatorSet().apply {
            playSequentially(artworkFade, backgroundFade)
            addListener(
                object : AnimatorListenerAdapter() {
                    override fun onAnimationCancel(animation: Animator) {
                        playback.cancel()
                    }

                    override fun onAnimationEnd(animation: Animator) {
                        playback.onAnimationEnd()
                    }
                },
            )
        }
        animatorSet = set
        set.start()
    }

    private fun detachSelf() {
        (parent as? ViewGroup)?.removeView(this)
    }

    @SuppressLint("ViewConstructor")
    private class ArtworkContainerView(
        context: Context,
        accentColor: Int,
        sloganColor: Int,
    ) : ViewGroup(context) {

        private val density = resources.displayMetrics.density
        private val markView = LaunchMarkView(context, accentColor)
        private val sloganView = TextView(context).apply {
            text = LaunchCoverSpec.SLOGAN_TEXT
            setTextColor(sloganColor)
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, LaunchCoverSpec.SLOGAN_TEXT_SIZE_DP)
            typeface = Typeface.SANS_SERIF
            gravity = Gravity.CENTER
            textAlignment = TEXT_ALIGNMENT_CENTER
            maxLines = 1
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
            isClickable = false
            isFocusable = false
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        init {
            clipChildren = false
            clipToPadding = false
            isClickable = false
            isFocusable = false
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            addView(markView)
            addView(sloganView)
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec)
            val height = MeasureSpec.getSize(heightMeasureSpec)

            val markW = ceil(LaunchCoverSpec.MARK_WIDTH_DP * density).toInt()
            val markH = ceil(LaunchCoverSpec.MARK_HEIGHT_DP * density).toInt()
            markView.measure(
                MeasureSpec.makeMeasureSpec(markW, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(markH, MeasureSpec.EXACTLY),
            )

            val maxSloganWidth = (width - 16f * density).roundToInt().coerceAtLeast(0)
            val targetMinWidth = (LaunchCoverSpec.SLOGAN_MIN_WIDTH_DP * density).roundToInt()
            sloganView.minWidth = min(targetMinWidth, maxSloganWidth)
            val sloganH = (LaunchCoverSpec.SLOGAN_HEIGHT_DP * density).roundToInt()
            sloganView.measure(
                MeasureSpec.makeMeasureSpec(maxSloganWidth, MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(sloganH, MeasureSpec.EXACTLY),
            )

            setMeasuredDimension(width, height)
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            val width = right - left
            val height = bottom - top
            val centerX = width / 2f
            val centerY = height / 2f

            val markW = markView.measuredWidth
            val markH = markView.measuredHeight
            val markCenterY = centerY + LaunchCoverSpec.MARK_CENTER_OFFSET_Y_DP * density
            val markLeft = (centerX - markW / 2f).roundToInt()
            val markTop = (markCenterY - markH / 2f).roundToInt()
            markView.layout(markLeft, markTop, markLeft + markW, markTop + markH)

            val sloganW = sloganView.measuredWidth
            val sloganH = sloganView.measuredHeight
            val sloganLeft = (centerX - sloganW / 2f).roundToInt()
            val sloganTop = markTop + markH + (LaunchCoverSpec.SLOGAN_GAP_DP * density).roundToInt()
            sloganView.layout(sloganLeft, sloganTop, sloganLeft + sloganW, sloganTop + sloganH)
        }
    }

    @SuppressLint("ViewConstructor")
    private class LaunchMarkView(
        context: Context,
        accentColor: Int,
    ) : View(context) {

        private val density = resources.displayMetrics.density
        private val chevronPaths: List<Pair<Path, Paint>> = LaunchCoverSpec.CHEVRONS.map { chevron ->
            val path = Path().apply {
                moveTo(chevron.startX * density, chevron.topY * density)
                lineTo(chevron.tipX * density, chevron.midY * density)
                lineTo(chevron.startX * density, chevron.bottomY * density)
            }
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = accentColor
                alpha = (chevron.alpha * 255f).roundToInt()
                strokeWidth = chevron.strokeWidthDp * density
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            path to paint
        }

        init {
            isClickable = false
            isFocusable = false
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        override fun onDraw(canvas: Canvas) {
            for ((path, paint) in chevronPaths) {
                canvas.drawPath(path, paint)
            }
        }
    }
}
