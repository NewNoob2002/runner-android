package com.wycstudios.runner.android.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.wycstudios.runner.android.ui.theme.AvatarPalette
import com.wycstudios.runner.android.ui.theme.RunnerThemeTokens
import kotlin.math.roundToInt

sealed interface AvatarHue {
    data class Fixed(val slot: Int) : AvatarHue
    data object Accent : AvatarHue
    data object Warning : AvatarHue
}

object PixelAvatarSpec {
    private val HUMAN_SOURCE_CELLS: BooleanArray = booleanArrayOf(
        true, false, true,
        false, true, true,
        true, true, false,
        false, true, true,
        true, false, true,
    )

    private val HUES: List<AvatarHue> = listOf(
        AvatarHue.Fixed(0),
        AvatarHue.Fixed(1),
        AvatarHue.Fixed(2),
        AvatarHue.Accent,
        AvatarHue.Fixed(3),
        AvatarHue.Fixed(4),
        AvatarHue.Fixed(5),
        AvatarHue.Fixed(6),
        AvatarHue.Fixed(7),
    )

    fun fnv1a(seed: String): UInt {
        var hash = 0x811c9dc5u
        for (byte in seed.toByteArray(Charsets.UTF_8)) {
            hash = (hash xor byte.toUByte().toUInt()) * 0x01000193u
        }
        return hash
    }

    fun hueForSeed(seed: String): AvatarHue {
        if (seed == "human") return AvatarHue.Warning
        val index = ((fnv1a(seed) shr 16).toInt() and 0x7fffffff) % HUES.size
        return HUES[index]
    }

    fun resolveColorHex(seed: String, palette: AvatarPalette): Long = when (val hue = hueForSeed(seed)) {
        is AvatarHue.Fixed -> palette.fixed[hue.slot % palette.fixed.size]
        AvatarHue.Accent -> palette.accent
        AvatarHue.Warning -> palette.warn
    }

    fun cellsForSeed(seed: String): BooleanArray {
        val hash = fnv1a(seed)
        val source = if (seed == "human") {
            HUMAN_SOURCE_CELLS.copyOf()
        } else {
            BooleanArray(15) { bit -> (hash and (1u shl bit)) != 0u }
        }
        if (source.none { it }) {
            source[8] = true
        }
        return BooleanArray(25) { index ->
            val row = index / 5
            val col = index % 5
            val srcCol = if (col < 3) col else 4 - col
            source[row * 3 + srcCol]
        }
    }
}

@Composable
fun RoleAvatar(
    seed: String,
    modifier: Modifier = Modifier,
    size: Dp = 20.dp,
    stopped: Boolean = false,
) {
    val colors = RunnerThemeTokens.colors
    val cellColor = Color(PixelAvatarSpec.resolveColorHex(seed, colors.spec.avatar))
    val cells = PixelAvatarSpec.cellsForSeed(seed)
    val corner = (size * 0.23f).coerceAtLeast(3.dp)

    Canvas(
        modifier = modifier
            .size(size)
            .alpha(if (stopped) STOPPED_MARK_ALPHA else 1f)
            .clip(RoundedCornerShape(corner))
            .background(colors.avatarTileBg),
    ) {
        val inset = this.size.width * 0.12f
        val innerW = (this.size.width - inset * 2f).coerceAtLeast(1f)
        val innerH = (this.size.height - inset * 2f).coerceAtLeast(1f)
        val xs = FloatArray(6) { i -> (inset + innerW * i / 5f).roundToInt().toFloat() }
        val ys = FloatArray(6) { i -> (inset + innerH * i / 5f).roundToInt().toFloat() }
        for (row in 0 until 5) {
            val top = ys[row]
            val bottom = ys[row + 1]
            if (bottom <= top) continue
            var col = 0
            while (col < 5) {
                if (!cells[row * 5 + col]) {
                    col++
                    continue
                }
                val start = col
                while (col < 5 && cells[row * 5 + col]) col++
                val left = xs[start]
                val right = xs[col]
                if (right > left) {
                    drawRect(
                        color = cellColor,
                        topLeft = Offset(left, top),
                        size = Size(right - left, bottom - top),
                    )
                }
            }
        }
    }
}

@Composable
fun CrewAvatarGrid(
    seeds: List<String>,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
) {
    val colors = RunnerThemeTokens.colors
    val normalized = seeds.filter { it.isNotBlank() }.take(4)
    val corner = (size * 0.25f).coerceAtLeast(6.dp)

    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(corner))
            .background(colors.avatarTileBg),
    ) {
        Canvas(modifier = Modifier.size(size)) {
            if (normalized.isEmpty()) return@Canvas
            val count = normalized.size
            val pad = this.size.width * 0.14f
            val gap = this.size.width * 0.08f
            val avail = this.size.width - pad * 2f

            fun drawMini(seed: String, left: Float, top: Float, side: Float) {
                val cellColor = Color(PixelAvatarSpec.resolveColorHex(seed, colors.spec.avatar))
                val cells = PixelAvatarSpec.cellsForSeed(seed)
                val step = side / 5f
                for (row in 0 until 5) {
                    for (col in 0 until 5) {
                        if (!cells[row * 5 + col]) continue
                        drawRect(
                            color = cellColor,
                            topLeft = Offset(left + col * step, top + row * step),
                            size = Size(step + 0.35f, step + 0.35f),
                        )
                    }
                }
            }

            when (count) {
                1 -> drawMini(normalized[0], pad, pad, avail)
                2 -> {
                    val side = (avail - gap) / 2f
                    val y = (this.size.height - side) / 2f
                    drawMini(normalized[0], pad, y, side)
                    drawMini(normalized[1], pad + side + gap, y, side)
                }
                3 -> {
                    val side = (avail - gap) / 2f
                    drawMini(normalized[0], pad, pad, side)
                    drawMini(normalized[1], pad + side + gap, pad, side)
                    drawMini(normalized[2], (this.size.width - side) / 2f, pad + side + gap, side)
                }
                else -> {
                    val side = (avail - gap) / 2f
                    drawMini(normalized[0], pad, pad, side)
                    drawMini(normalized[1], pad + side + gap, pad, side)
                    drawMini(normalized[2], pad, pad + side + gap, side)
                    drawMini(normalized[3], pad + side + gap, pad + side + gap, side)
                }
            }
        }
    }
}
