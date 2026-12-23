package com.wycstudios.runner.android.ui.components

import android.animation.ValueAnimator
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.wycstudios.runner.android.R
import com.wycstudios.runner.android.models.companion.Status
import com.wycstudios.runner.android.ui.theme.RunnerColors
import com.wycstudios.runner.android.ui.theme.RunnerThemeTokens

private fun lucideIcon(
    name: String,
    strokeWidth: Float = 1.9f,
    block: PathBuilder.() -> Unit,
): ImageVector = ImageVector.Builder(
    name = name,
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    path(
        fill = null,
        stroke = SolidColor(Color.Black),
        strokeLineWidth = strokeWidth,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
        pathBuilder = block,
    )
}.build()

object RunnerIcons {
    val ArrowLeft: ImageVector = lucideIcon("ArrowLeft") {
        moveTo(19f, 12f); lineTo(5f, 12f)
        moveTo(12f, 19f); lineTo(5f, 12f); lineTo(12f, 5f)
    }

    val ArrowRight: ImageVector = lucideIcon("ArrowRight") {
        moveTo(5f, 12f); lineTo(19f, 12f)
        moveTo(12f, 5f); lineTo(19f, 12f); lineTo(12f, 19f)
    }

    val ArrowUp: ImageVector = lucideIcon("ArrowUp") {
        moveTo(12f, 19f); lineTo(12f, 5f)
        moveTo(5f, 12f); lineTo(12f, 5f); lineTo(19f, 12f)
    }

    val ArrowDown: ImageVector = lucideIcon("ArrowDown") {
        moveTo(12f, 5f); lineTo(12f, 19f)
        moveTo(19f, 12f); lineTo(12f, 19f); lineTo(5f, 12f)
    }

    val Tab: ImageVector = lucideIcon("Tab") {
        moveTo(3f, 12f); lineTo(17f, 12f)
        moveTo(11f, 6f); lineTo(17f, 12f); lineTo(11f, 18f)
        moveTo(21f, 5f); lineTo(21f, 19f)
    }

    val ShiftTab: ImageVector = lucideIcon("ShiftTab") {
        moveTo(3f, 5f); lineTo(3f, 19f)
        moveTo(13f, 6f); lineTo(7f, 12f); lineTo(13f, 18f)
        moveTo(7f, 12f); lineTo(21f, 12f)
    }

    val Return: ImageVector = lucideIcon("Return") {
        moveTo(9f, 10f); lineTo(4f, 15f); lineTo(9f, 20f)
        moveTo(20f, 4f); lineTo(20f, 11f)
        curveTo(20f, 13.21f, 18.21f, 15f, 16f, 15f)
        lineTo(4f, 15f)
    }

    val Clipboard: ImageVector = lucideIcon("Clipboard") {
        moveTo(9f, 2f); lineTo(15f, 2f)
        curveTo(15.55f, 2f, 16f, 2.45f, 16f, 3f)
        lineTo(16f, 5f)
        curveTo(16f, 5.55f, 15.55f, 6f, 15f, 6f)
        lineTo(9f, 6f)
        curveTo(8.45f, 6f, 8f, 5.55f, 8f, 5f)
        lineTo(8f, 3f)
        curveTo(8f, 2.45f, 8.45f, 2f, 9f, 2f); close()
        moveTo(16f, 4f); lineTo(18f, 4f)
        curveTo(19.1f, 4f, 20f, 4.9f, 20f, 6f)
        lineTo(20f, 20f)
        curveTo(20f, 21.1f, 19.1f, 22f, 18f, 22f)
        lineTo(6f, 22f)
        curveTo(4.9f, 22f, 4f, 21.1f, 4f, 20f)
        lineTo(4f, 6f)
        curveTo(4f, 4.9f, 4.9f, 4f, 6f, 4f)
        lineTo(8f, 4f)
    }

    val Radio: ImageVector = lucideIcon("Radio") {
        moveTo(12f, 12f); lineTo(12.01f, 12f)
        moveTo(8.5f, 8.5f); curveTo(6.6f, 10.4f, 6.6f, 13.6f, 8.5f, 15.5f)
        moveTo(15.5f, 8.5f); curveTo(17.4f, 10.4f, 17.4f, 13.6f, 15.5f, 15.5f)
        moveTo(5.6f, 5.6f); curveTo(2.1f, 9.1f, 2.1f, 14.9f, 5.6f, 18.4f)
        moveTo(18.4f, 5.6f); curveTo(21.9f, 9.1f, 21.9f, 14.9f, 18.4f, 18.4f)
    }

    val Paperclip: ImageVector = lucideIcon("Paperclip") {
        moveTo(21.44f, 11.05f); lineTo(12.25f, 20.24f)
        curveTo(9.9f, 22.59f, 6.1f, 22.59f, 3.75f, 20.24f)
        curveTo(1.4f, 17.89f, 1.4f, 14.09f, 3.75f, 11.74f)
        lineTo(12.94f, 2.55f)
        curveTo(14.5f, 0.99f, 17.04f, 0.99f, 18.6f, 2.55f)
        curveTo(20.16f, 4.11f, 20.16f, 6.65f, 18.6f, 8.21f)
        lineTo(9.41f, 17.4f)
        curveTo(8.63f, 18.18f, 7.36f, 18.18f, 6.58f, 17.4f)
        curveTo(5.8f, 16.62f, 5.8f, 15.35f, 6.58f, 14.57f)
        lineTo(15.07f, 6.08f)
    }

    val Close: ImageVector = lucideIcon("Close") {
        moveTo(18f, 6f); lineTo(6f, 18f)
        moveTo(6f, 6f); lineTo(18f, 18f)
    }

    val ChevronDown: ImageVector = lucideIcon("ChevronDown") {
        moveTo(6f, 9f); lineTo(12f, 15f); lineTo(18f, 9f)
    }

    val ChevronRight: ImageVector = lucideIcon("ChevronRight") {
        moveTo(9f, 6f); lineTo(15f, 12f); lineTo(9f, 18f)
    }

    val ChevronsUpDown: ImageVector = lucideIcon("ChevronsUpDown") {
        moveTo(7f, 15f); lineTo(12f, 20f); lineTo(17f, 15f)
        moveTo(7f, 9f); lineTo(12f, 4f); lineTo(17f, 9f)
    }

    val Check: ImageVector = lucideIcon("Check", strokeWidth = 2.1f) {
        moveTo(20f, 6f); lineTo(9f, 17f); lineTo(4f, 12f)
    }

    val Plus: ImageVector = lucideIcon("Plus", strokeWidth = 2.1f) {
        moveTo(12f, 5f); lineTo(12f, 19f)
        moveTo(5f, 12f); lineTo(19f, 12f)
    }

    val Minus: ImageVector = lucideIcon("Minus", strokeWidth = 2.1f) {
        moveTo(5f, 12f); lineTo(19f, 12f)
    }

    val Search: ImageVector = lucideIcon("Search") {
        moveTo(11f, 3f); arcTo(8f, 8f, 0f, true, false, 11f, 19f)
        arcTo(8f, 8f, 0f, true, false, 11f, 3f)
        moveTo(21f, 21f); lineTo(16.65f, 16.65f)
    }

    val Settings: ImageVector = lucideIcon("Settings") {
        moveTo(12f, 9f); arcTo(3f, 3f, 0f, true, false, 12f, 15f)
        arcTo(3f, 3f, 0f, true, false, 12f, 9f)
        moveTo(19.4f, 15f); lineTo(20.9f, 15.9f); lineTo(19.4f, 18.5f); lineTo(17.7f, 17.8f)
        moveTo(14.5f, 19.7f); lineTo(14f, 21.5f); lineTo(10f, 21.5f); lineTo(9.5f, 19.7f)
        moveTo(6.3f, 17.8f); lineTo(4.6f, 18.5f); lineTo(3.1f, 15.9f); lineTo(4.6f, 15f)
        moveTo(4.6f, 9f); lineTo(3.1f, 8.1f); lineTo(4.6f, 5.5f); lineTo(6.3f, 6.2f)
        moveTo(9.5f, 4.3f); lineTo(10f, 2.5f); lineTo(14f, 2.5f); lineTo(14.5f, 4.3f)
        moveTo(17.7f, 6.2f); lineTo(19.4f, 5.5f); lineTo(20.9f, 8.1f); lineTo(19.4f, 9f)
        moveTo(19.4f, 9f); lineTo(19.4f, 15f)
        moveTo(4.6f, 9f); lineTo(4.6f, 15f)
    }

    val Folder: ImageVector = lucideIcon("Folder") {
        moveTo(20f, 20f); lineTo(4f, 20f); curveTo(2.9f, 20f, 2f, 19.1f, 2f, 18f)
        lineTo(2f, 6f); curveTo(2f, 4.9f, 2.9f, 4f, 4f, 4f); lineTo(9f, 4f)
        lineTo(11f, 7f); lineTo(20f, 7f); curveTo(21.1f, 7f, 22f, 7.9f, 22f, 9f)
        lineTo(22f, 18f); curveTo(22f, 19.1f, 21.1f, 20f, 20f, 20f); close()
    }

    val FolderPlus: ImageVector = lucideIcon("FolderPlus") {
        moveTo(20f, 20f); lineTo(4f, 20f); curveTo(2.9f, 20f, 2f, 19.1f, 2f, 18f)
        lineTo(2f, 6f); curveTo(2f, 4.9f, 2.9f, 4f, 4f, 4f); lineTo(9f, 4f)
        lineTo(11f, 7f); lineTo(20f, 7f); curveTo(21.1f, 7f, 22f, 7.9f, 22f, 9f)
        lineTo(22f, 18f); curveTo(22f, 19.1f, 21.1f, 20f, 20f, 20f); close()
        moveTo(12f, 11f); lineTo(12f, 17f)
        moveTo(9f, 14f); lineTo(15f, 14f)
    }

    val Activity: ImageVector = lucideIcon("Activity") {
        moveTo(22f, 12f); lineTo(18f, 12f); lineTo(15f, 21f); lineTo(9f, 3f); lineTo(6f, 12f); lineTo(2f, 12f)
    }

    val Users: ImageVector = lucideIcon("Users") {
        moveTo(16f, 21f); lineTo(16f, 19f); curveTo(16f, 16.8f, 14.2f, 15f, 12f, 15f)
        lineTo(6f, 15f); curveTo(3.8f, 15f, 2f, 16.8f, 2f, 19f); lineTo(2f, 21f)
        moveTo(9f, 3f); arcTo(4f, 4f, 0f, true, false, 9f, 11f); arcTo(4f, 4f, 0f, true, false, 9f, 3f)
        moveTo(22f, 21f); lineTo(22f, 19f); curveTo(22f, 17.2f, 20.8f, 15.7f, 19f, 15.2f)
        moveTo(16f, 3.2f); curveTo(17.8f, 3.7f, 19f, 5.2f, 19f, 7f); curveTo(19f, 8.8f, 17.8f, 10.3f, 16f, 10.8f)
    }

    val User: ImageVector = lucideIcon("User") {
        moveTo(19f, 21f); lineTo(19f, 19f); curveTo(19f, 16.8f, 17.2f, 15f, 15f, 15f)
        lineTo(9f, 15f); curveTo(6.8f, 15f, 5f, 16.8f, 5f, 19f); lineTo(5f, 21f)
        moveTo(12f, 3f); arcTo(4f, 4f, 0f, true, false, 12f, 11f); arcTo(4f, 4f, 0f, true, false, 12f, 3f)
    }

    val QrCode: ImageVector = lucideIcon("QrCode") {
        moveTo(3f, 7f); lineTo(3f, 4f); curveTo(3f, 3.4f, 3.4f, 3f, 4f, 3f); lineTo(7f, 3f)
        moveTo(17f, 3f); lineTo(20f, 3f); curveTo(20.6f, 3f, 21f, 3.4f, 21f, 4f); lineTo(21f, 7f)
        moveTo(21f, 17f); lineTo(21f, 20f); curveTo(21f, 20.6f, 20.6f, 21f, 20f, 21f); lineTo(17f, 21f)
        moveTo(7f, 21f); lineTo(4f, 21f); curveTo(3.4f, 21f, 3f, 20.6f, 3f, 20f); lineTo(3f, 17f)
        moveTo(7f, 12f); lineTo(17f, 12f)
    }

    val Monitor: ImageVector = lucideIcon("Monitor") {
        moveTo(4f, 3f); lineTo(20f, 3f); curveTo(21.1f, 3f, 22f, 3.9f, 22f, 5f)
        lineTo(22f, 15f); curveTo(22f, 16.1f, 21.1f, 17f, 20f, 17f)
        lineTo(4f, 17f); curveTo(2.9f, 17f, 2f, 16.1f, 2f, 15f)
        lineTo(2f, 5f); curveTo(2f, 3.9f, 2.9f, 3f, 4f, 3f); close()
        moveTo(8f, 21f); lineTo(16f, 21f)
        moveTo(12f, 17f); lineTo(12f, 21f)
    }

    val Laptop: ImageVector = lucideIcon("Laptop") {
        moveTo(4f, 5f); lineTo(20f, 5f); lineTo(20f, 16f); lineTo(4f, 16f); close()
        moveTo(2f, 19f); lineTo(22f, 19f)
    }

    val Server: ImageVector = lucideIcon("Server") {
        moveTo(3f, 4f); lineTo(21f, 4f); lineTo(21f, 10f); lineTo(3f, 10f); close()
        moveTo(3f, 14f); lineTo(21f, 14f); lineTo(21f, 20f); lineTo(3f, 20f); close()
        moveTo(7f, 7f); lineTo(7.01f, 7f)
        moveTo(7f, 17f); lineTo(7.01f, 17f)
    }

    val Smartphone: ImageVector = lucideIcon("Smartphone") {
        moveTo(7f, 2f); lineTo(17f, 2f); curveTo(18.1f, 2f, 19f, 2.9f, 19f, 4f)
        lineTo(19f, 20f); curveTo(19f, 21.1f, 18.1f, 22f, 17f, 22f)
        lineTo(7f, 22f); curveTo(5.9f, 22f, 5f, 21.1f, 5f, 20f)
        lineTo(5f, 4f); curveTo(5f, 2.9f, 5.9f, 2f, 7f, 2f); close()
        moveTo(12f, 18f); lineTo(12.01f, 18f)
    }

    val Terminal: ImageVector = lucideIcon("Terminal") {
        moveTo(4f, 17f); lineTo(10f, 11f); lineTo(4f, 5f)
        moveTo(12f, 19f); lineTo(20f, 19f)
    }

    val MessageSquarePlus: ImageVector = lucideIcon("MessageSquarePlus") {
        moveTo(21f, 15f); curveTo(21f, 16.1f, 20.1f, 17f, 19f, 17f)
        lineTo(7f, 17f); lineTo(3f, 21f); lineTo(3f, 5f)
        curveTo(3f, 3.9f, 3.9f, 3f, 5f, 3f); lineTo(19f, 3f)
        curveTo(20.1f, 3f, 21f, 3.9f, 21f, 5f); close()
        moveTo(12f, 7f); lineTo(12f, 13f)
        moveTo(9f, 10f); lineTo(15f, 10f)
    }

    val Flag: ImageVector = lucideIcon("Flag") {
        moveTo(5f, 21f); lineTo(5f, 4f)
        moveTo(5f, 4f); lineTo(19f, 4f); lineTo(16f, 9f); lineTo(19f, 14f); lineTo(5f, 14f)
    }

    val GitBranch: ImageVector = lucideIcon("GitBranch") {
        moveTo(6f, 3f); lineTo(6f, 15f)
        moveTo(18f, 6f); arcTo(3f, 3f, 0f, true, false, 18f, 12f); arcTo(3f, 3f, 0f, true, false, 18f, 6f)
        moveTo(6f, 15f); arcTo(3f, 3f, 0f, true, false, 6f, 21f); arcTo(3f, 3f, 0f, true, false, 6f, 15f)
        moveTo(18f, 12f); curveTo(18f, 15.5f, 13.5f, 18f, 9f, 18f)
    }

    val Wifi: ImageVector = lucideIcon("Wifi") {
        moveTo(5f, 12.55f); curveTo(8.8f, 9.15f, 15.2f, 9.15f, 19f, 12.55f)
        moveTo(1.42f, 9f); curveTo(7.2f, 3.8f, 16.8f, 3.8f, 22.58f, 9f)
        moveTo(8.53f, 16.11f); curveTo(10.5f, 14.5f, 13.5f, 14.5f, 15.47f, 16.11f)
        moveTo(12f, 20f); lineTo(12.01f, 20f)
    }

    val WifiOff: ImageVector = lucideIcon("WifiOff") {
        moveTo(2f, 2f); lineTo(22f, 22f)
        moveTo(8.5f, 16.5f); curveTo(10.4f, 14.9f, 13.6f, 14.9f, 15.5f, 16.5f)
        moveTo(2f, 8.8f); curveTo(4.7f, 6.4f, 8.1f, 5.2f, 11.6f, 5.2f)
        moveTo(16.7f, 6.2f); curveTo(18.8f, 6.9f, 20.6f, 7.9f, 22f, 9.1f)
        moveTo(12f, 20f); lineTo(12.01f, 20f)
    }

    val Network: ImageVector = lucideIcon("Network") {
        moveTo(9f, 3f); lineTo(15f, 3f); lineTo(15f, 8f); lineTo(9f, 8f); close()
        moveTo(3f, 16f); lineTo(9f, 16f); lineTo(9f, 21f); lineTo(3f, 21f); close()
        moveTo(15f, 16f); lineTo(21f, 16f); lineTo(21f, 21f); lineTo(15f, 21f); close()
        moveTo(12f, 8f); lineTo(12f, 12f)
        moveTo(6f, 16f); lineTo(6f, 12f); lineTo(18f, 12f); lineTo(18f, 16f)
    }

    val Cloud: ImageVector = lucideIcon("Cloud") {
        moveTo(17.5f, 19f); lineTo(7f, 19f)
        curveTo(4.24f, 19f, 2f, 16.76f, 2f, 14f)
        curveTo(2f, 11.45f, 3.91f, 9.35f, 6.38f, 9.04f)
        curveTo(7.15f, 6.13f, 9.8f, 4f, 13f, 4f)
        curveTo(16.87f, 4f, 20f, 7.13f, 20f, 11f)
        curveTo(21.66f, 11.44f, 22.8f, 13.05f, 22.5f, 14.9f)
        curveTo(22.25f, 17.2f, 20.1f, 19f, 17.5f, 19f); close()
    }

    val GripVertical: ImageVector = lucideIcon("GripVertical", strokeWidth = 2.4f) {
        moveTo(9f, 6f); lineTo(9.01f, 6f)
        moveTo(15f, 6f); lineTo(15.01f, 6f)
        moveTo(9f, 12f); lineTo(9.01f, 12f)
        moveTo(15f, 12f); lineTo(15.01f, 12f)
        moveTo(9f, 18f); lineTo(9.01f, 18f)
        moveTo(15f, 18f); lineTo(15.01f, 18f)
    }

    val Shield: ImageVector = lucideIcon("Shield") {
        moveTo(12f, 22f); curveTo(12f, 22f, 20f, 18f, 20f, 12f)
        lineTo(20f, 5f); lineTo(12f, 2f); lineTo(4f, 5f); lineTo(4f, 12f)
        curveTo(4f, 18f, 12f, 22f, 12f, 22f); close()
    }

    val ShieldCheck: ImageVector = lucideIcon("ShieldCheck") {
        moveTo(12f, 22f); curveTo(12f, 22f, 20f, 18f, 20f, 12f)
        lineTo(20f, 5f); lineTo(12f, 2f); lineTo(4f, 5f); lineTo(4f, 12f)
        curveTo(4f, 18f, 12f, 22f, 12f, 22f); close()
        moveTo(9f, 12f); lineTo(11f, 14f); lineTo(15f, 10f)
    }

    val ShieldAlert: ImageVector = lucideIcon("ShieldAlert") {
        moveTo(12f, 22f); curveTo(12f, 22f, 20f, 18f, 20f, 12f)
        lineTo(20f, 5f); lineTo(12f, 2f); lineTo(4f, 5f); lineTo(4f, 12f)
        curveTo(4f, 18f, 12f, 22f, 12f, 22f); close()
        moveTo(12f, 8f); lineTo(12f, 12f)
        moveTo(12f, 16f); lineTo(12.01f, 16f)
    }

    val Sparkles: ImageVector = lucideIcon("Sparkles") {
        moveTo(12f, 3f); lineTo(13.8f, 8.2f); lineTo(19f, 10f); lineTo(13.8f, 11.8f)
        lineTo(12f, 17f); lineTo(10.2f, 11.8f); lineTo(5f, 10f); lineTo(10.2f, 8.2f); close()
        moveTo(19f, 16f); lineTo(19.7f, 18.3f); lineTo(22f, 19f); lineTo(19.7f, 19.7f)
        lineTo(19f, 22f); lineTo(18.3f, 19.7f); lineTo(16f, 19f); lineTo(18.3f, 18.3f); close()
    }

    val Bell: ImageVector = lucideIcon("Bell") {
        moveTo(18f, 8f); curveTo(18f, 4.7f, 15.3f, 2f, 12f, 2f)
        curveTo(8.7f, 2f, 6f, 4.7f, 6f, 8f); lineTo(6f, 15f); lineTo(3f, 18f)
        lineTo(21f, 18f); lineTo(18f, 15f); close()
        moveTo(10f, 21f); curveTo(10.6f, 22f, 13.4f, 22f, 14f, 21f)
    }

    val Info: ImageVector = lucideIcon("Info") {
        moveTo(12f, 2f); arcTo(10f, 10f, 0f, true, false, 12f, 22f)
        arcTo(10f, 10f, 0f, true, false, 12f, 2f)
        moveTo(12f, 16f); lineTo(12f, 12f)
        moveTo(12f, 8f); lineTo(12.01f, 8f)
    }

    val LifeBuoy: ImageVector = lucideIcon("LifeBuoy") {
        moveTo(12f, 2f); arcTo(10f, 10f, 0f, true, false, 12f, 22f)
        arcTo(10f, 10f, 0f, true, false, 12f, 2f)
        moveTo(12f, 8f); arcTo(4f, 4f, 0f, true, false, 12f, 16f)
        arcTo(4f, 4f, 0f, true, false, 12f, 8f)
        moveTo(4.93f, 4.93f); lineTo(9.17f, 9.17f)
        moveTo(14.83f, 14.83f); lineTo(19.07f, 19.07f)
        moveTo(14.83f, 9.17f); lineTo(19.07f, 4.93f)
        moveTo(4.93f, 19.07f); lineTo(9.17f, 14.83f)
    }

    val Lock: ImageVector = lucideIcon("Lock") {
        moveTo(5f, 11f); lineTo(19f, 11f); curveTo(20.1f, 11f, 21f, 11.9f, 21f, 13f)
        lineTo(21f, 20f); curveTo(21f, 21.1f, 20.1f, 22f, 19f, 22f)
        lineTo(5f, 22f); curveTo(3.9f, 22f, 3f, 21.1f, 3f, 20f)
        lineTo(3f, 13f); curveTo(3f, 11.9f, 3.9f, 11f, 5f, 11f); close()
        moveTo(7f, 11f); lineTo(7f, 7f); curveTo(7f, 4.24f, 9.24f, 2f, 12f, 2f)
        curveTo(14.76f, 2f, 17f, 4.24f, 17f, 7f); lineTo(17f, 11f)
    }

    val AlertTriangle: ImageVector = lucideIcon("AlertTriangle") {
        moveTo(10.29f, 3.86f); lineTo(1.82f, 18f)
        curveTo(1.1f, 19.2f, 1.97f, 20.7f, 3.36f, 20.7f)
        lineTo(20.64f, 20.7f)
        curveTo(22.03f, 20.7f, 22.9f, 19.2f, 22.18f, 18f)
        lineTo(13.71f, 3.86f)
        curveTo(12.95f, 2.6f, 11.05f, 2.6f, 10.29f, 3.86f); close()
        moveTo(12f, 9f); lineTo(12f, 13.5f)
        moveTo(12f, 17f); lineTo(12.01f, 17f)
    }

    val Hand: ImageVector = lucideIcon("Hand") {
        moveTo(18f, 11f); lineTo(18f, 6f); curveTo(18f, 4.9f, 17.1f, 4f, 16f, 4f)
        curveTo(14.9f, 4f, 14f, 4.9f, 14f, 6f); lineTo(14f, 10f)
        moveTo(14f, 10f); lineTo(14f, 4f); curveTo(14f, 2.9f, 13.1f, 2f, 12f, 2f)
        curveTo(10.9f, 2f, 10f, 2.9f, 10f, 4f); lineTo(10f, 10f)
        moveTo(10f, 10f); lineTo(10f, 5.5f); curveTo(10f, 4.4f, 9.1f, 3.5f, 8f, 3.5f)
        curveTo(6.9f, 3.5f, 6f, 4.4f, 6f, 5.5f); lineTo(6f, 14f)
        curveTo(6f, 18.4f, 9.1f, 22f, 13f, 22f)
        curveTo(16.9f, 22f, 20f, 18.4f, 20f, 14f); lineTo(20f, 10f)
        curveTo(20f, 8.9f, 19.1f, 8f, 18f, 8f)
    }

    val Sun: ImageVector = lucideIcon("Sun") {
        moveTo(12f, 8f); arcTo(4f, 4f, 0f, true, false, 12f, 16f)
        arcTo(4f, 4f, 0f, true, false, 12f, 8f)
        moveTo(12f, 2f); lineTo(12f, 4f)
        moveTo(12f, 20f); lineTo(12f, 22f)
        moveTo(4.93f, 4.93f); lineTo(6.34f, 6.34f)
        moveTo(17.66f, 17.66f); lineTo(19.07f, 19.07f)
        moveTo(2f, 12f); lineTo(4f, 12f)
        moveTo(20f, 12f); lineTo(22f, 12f)
        moveTo(6.34f, 17.66f); lineTo(4.93f, 19.07f)
        moveTo(19.07f, 4.93f); lineTo(17.66f, 6.34f)
    }

    val Moon: ImageVector = lucideIcon("Moon") {
        moveTo(21f, 12.79f)
        curveTo(19.8f, 17.6f, 14.9f, 20.6f, 10.1f, 19.4f)
        curveTo(5.3f, 18.2f, 2.4f, 13.4f, 3.6f, 8.6f)
        curveTo(4.4f, 5.4f, 7.0f, 3.0f, 10.2f, 2.3f)
        curveTo(8.5f, 5.7f, 9.7f, 9.9f, 13.0f, 11.9f)
        curveTo(15.5f, 13.4f, 18.5f, 13.7f, 21f, 12.79f); close()
    }

    val Keyboard: ImageVector = lucideIcon("Keyboard") {
        moveTo(3f, 6f); lineTo(21f, 6f); curveTo(22.1f, 6f, 23f, 6.9f, 23f, 8f)
        lineTo(23f, 16f); curveTo(23f, 17.1f, 22.1f, 18f, 21f, 18f)
        lineTo(3f, 18f); curveTo(1.9f, 18f, 1f, 17.1f, 1f, 16f)
        lineTo(1f, 8f); curveTo(1f, 6.9f, 1.9f, 6f, 3f, 6f); close()
        moveTo(6f, 10f); lineTo(6.01f, 10f)
        moveTo(10f, 10f); lineTo(10.01f, 10f)
        moveTo(14f, 10f); lineTo(14.01f, 10f)
        moveTo(18f, 10f); lineTo(18.01f, 10f)
        moveTo(7f, 14f); lineTo(17f, 14f)
    }

    val TypeIcon: ImageVector = lucideIcon("Type") {
        moveTo(4f, 7f); lineTo(4f, 4f); lineTo(20f, 4f); lineTo(20f, 7f)
        moveTo(9f, 20f); lineTo(15f, 20f)
        moveTo(12f, 4f); lineTo(12f, 20f)
    }

    val LineHeight: ImageVector = lucideIcon("LineHeight") {
        moveTo(12f, 4f); lineTo(12f, 20f)
        moveTo(8f, 8f); lineTo(12f, 4f); lineTo(16f, 8f)
        moveTo(8f, 16f); lineTo(12f, 20f); lineTo(16f, 16f)
    }

    val Edit: ImageVector = lucideIcon("Edit") {
        moveTo(12f, 20f); lineTo(21f, 20f)
        moveTo(16.5f, 3.5f); lineTo(20.5f, 7.5f); lineTo(7f, 21f); lineTo(3f, 21f); lineTo(3f, 17f); close()
    }

    val Pin: ImageVector = lucideIcon("Pin") {
        moveTo(12f, 17f); lineTo(12f, 22f)
        moveTo(5f, 17f); lineTo(19f, 17f); lineTo(17f, 12f); lineTo(17f, 6f); lineTo(19f, 4f)
        lineTo(5f, 4f); lineTo(7f, 6f); lineTo(7f, 12f); close()
    }

    val Archive: ImageVector = lucideIcon("Archive") {
        moveTo(2f, 4f); lineTo(22f, 4f); lineTo(22f, 8f); lineTo(2f, 8f); close()
        moveTo(4f, 8f); lineTo(20f, 8f); lineTo(20f, 20f); lineTo(4f, 20f); close()
        moveTo(10f, 12f); lineTo(14f, 12f)
    }

    val Play: ImageVector = lucideIcon("Play") {
        moveTo(6f, 4f); lineTo(20f, 12f); lineTo(6f, 20f); close()
    }

    val StopSquare: ImageVector = lucideIcon("StopSquare") {
        moveTo(6f, 6f); lineTo(18f, 6f); lineTo(18f, 18f); lineTo(6f, 18f); close()
    }

    val Copy: ImageVector = lucideIcon("Copy") {
        moveTo(9f, 9f); lineTo(20f, 9f); lineTo(20f, 20f); lineTo(9f, 20f); close()
        moveTo(5f, 15f); lineTo(4f, 15f); lineTo(4f, 4f); lineTo(15f, 4f); lineTo(15f, 5f)
    }

    val MinusCircle: ImageVector = lucideIcon("MinusCircle") {
        moveTo(12f, 2f); arcTo(10f, 10f, 0f, true, false, 12f, 22f)
        arcTo(10f, 10f, 0f, true, false, 12f, 2f)
        moveTo(8f, 12f); lineTo(16f, 12f)
    }

    val MoreVert: ImageVector = lucideIcon("MoreVert", strokeWidth = 2.4f) {
        moveTo(12f, 6f); lineTo(12.01f, 6f)
        moveTo(12f, 12f); lineTo(12.01f, 12f)
        moveTo(12f, 18f); lineTo(12.01f, 18f)
    }

    val MoreHoriz: ImageVector = lucideIcon("MoreHoriz", strokeWidth = 2.4f) {
        moveTo(5f, 12f); lineTo(5.01f, 12f)
        moveTo(12f, 12f); lineTo(12.01f, 12f)
        moveTo(19f, 12f); lineTo(19.01f, 12f)
    }

    val Backspace: ImageVector = lucideIcon("Backspace") {
        moveTo(21f, 5f); lineTo(9f, 5f); lineTo(3f, 12f); lineTo(9f, 19f); lineTo(21f, 19f); close()
        moveTo(12f, 9f); lineTo(17f, 15f)
        moveTo(17f, 9f); lineTo(12f, 15f)
    }

    val RotateCcw: ImageVector = lucideIcon("RotateCcw") {
        moveTo(3f, 12f); curveTo(3f, 17f, 7f, 21f, 12f, 21f)
        curveTo(17f, 21f, 21f, 17f, 21f, 12f); curveTo(21f, 7f, 17f, 3f, 12f, 3f)
        curveTo(9.5f, 3f, 7.1f, 4f, 5.26f, 5.74f); lineTo(3f, 8f)
        moveTo(3f, 3f); lineTo(3f, 8f); lineTo(8f, 8f)
    }

    val Refresh: ImageVector = lucideIcon("Refresh") {
        moveTo(21f, 12f); curveTo(21f, 17f, 17f, 21f, 12f, 21f)
        curveTo(7f, 21f, 3f, 17f, 3f, 12f); curveTo(3f, 7f, 7f, 3f, 12f, 3f)
        curveTo(15.3f, 3f, 18.2f, 4.8f, 19.8f, 7.5f)
        moveTo(21f, 3f); lineTo(21f, 8f); lineTo(16f, 8f)
    }

    val ExternalLink: ImageVector = lucideIcon("ExternalLink") {
        moveTo(15f, 3f); lineTo(21f, 3f); lineTo(21f, 9f)
        moveTo(10f, 14f); lineTo(21f, 3f)
        moveTo(18f, 13f); lineTo(18f, 19f); lineTo(5f, 19f); lineTo(5f, 6f); lineTo(11f, 6f)
    }

    val PowerOff: ImageVector = lucideIcon("PowerOff") {
        moveTo(12f, 2f); lineTo(12f, 11f)
        moveTo(18.36f, 6.64f); curveTo(21.4f, 9.7f, 21.4f, 14.6f, 18.36f, 17.64f)
        curveTo(15.3f, 20.7f, 10.4f, 20.7f, 7.36f, 17.64f)
        curveTo(4.3f, 14.6f, 4.3f, 9.7f, 7.36f, 6.64f)
    }

    val Download: ImageVector = lucideIcon("Download") {
        moveTo(21f, 15f); lineTo(21f, 19f)
        curveTo(21f, 20.1f, 20.1f, 21f, 19f, 21f)
        lineTo(5f, 21f)
        curveTo(3.9f, 21f, 3f, 20.1f, 3f, 19f)
        lineTo(3f, 15f)
        moveTo(7f, 10f); lineTo(12f, 15f); lineTo(17f, 10f)
        moveTo(12f, 15f); lineTo(12f, 3f)
    }

    val BellOff: ImageVector = lucideIcon("BellOff") {
        moveTo(8.7f, 3f); curveTo(9.7f, 2.35f, 10.8f, 2f, 12f, 2f)
        curveTo(15.3f, 2f, 18f, 4.7f, 18f, 8f); lineTo(18f, 12.3f)
        moveTo(6.26f, 6.26f); curveTo(6.09f, 6.81f, 6f, 7.4f, 6f, 8f)
        lineTo(6f, 15f); lineTo(3f, 18f); lineTo(18f, 18f)
        moveTo(10f, 21f); curveTo(10.6f, 22f, 13.4f, 22f, 14f, 21f)
        moveTo(2f, 2f); lineTo(22f, 22f)
    }

    val PackageCheck: ImageVector = lucideIcon("PackageCheck") {
        moveTo(16f, 16f); lineTo(18f, 18f); lineTo(22f, 14f)
        moveTo(21f, 10f); lineTo(21f, 8f)
        curveTo(21f, 7.3f, 20.6f, 6.6f, 20f, 6.27f)
        lineTo(13f, 2.27f)
        curveTo(12.38f, 1.91f, 11.62f, 1.91f, 11f, 2.27f)
        lineTo(4f, 6.27f)
        curveTo(3.38f, 6.63f, 3f, 7.29f, 3f, 8f)
        lineTo(3f, 16f)
        curveTo(3f, 16.71f, 3.38f, 17.37f, 4f, 17.73f)
        lineTo(11f, 21.73f)
        curveTo(11.62f, 22.09f, 12.38f, 22.09f, 13f, 21.73f)
        lineTo(15f, 20.58f)
        moveTo(7.5f, 4.27f); lineTo(16.5f, 9.42f)
        moveTo(3.29f, 7f); lineTo(12f, 12f); lineTo(20.71f, 7f)
        moveTo(12f, 22f); lineTo(12f, 12f)
    }

    val Trash2: ImageVector = lucideIcon("Trash2") {
        moveTo(3f, 6f); lineTo(21f, 6f)
        moveTo(19f, 6f); lineTo(19f, 20f)
        curveTo(19f, 21.1f, 18.1f, 22f, 17f, 22f)
        lineTo(7f, 22f)
        curveTo(5.9f, 22f, 5f, 21.1f, 5f, 20f)
        lineTo(5f, 6f)
        moveTo(8f, 6f); lineTo(8f, 4f)
        curveTo(8f, 2.9f, 8.9f, 2f, 10f, 2f)
        lineTo(14f, 2f)
        curveTo(15.1f, 2f, 16f, 2.9f, 16f, 4f)
        lineTo(16f, 6f)
        moveTo(10f, 11f); lineTo(10f, 17f)
        moveTo(14f, 11f); lineTo(14f, 17f)
    }
}

@Composable
fun RunnerBrandMark(
    modifier: Modifier = Modifier,
    size: Dp = 72.dp,
    alwaysDarkTile: Boolean = false,
) {
    val colors = RunnerThemeTokens.colors
    val shape = RoundedCornerShape(size * if (alwaysDarkTile) 0.25f else 0.26f)
    val tileBg = if (alwaysDarkTile || !colors.isLight) Color(0xFF0E1015) else colors.panel
    val chevronColor = if (alwaysDarkTile) Color(0xFF00FF9C) else colors.accent
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(tileBg)
            .then(
                if (alwaysDarkTile) Modifier else Modifier.border(1.5.dp, colors.accentBorder, shape),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(size * 0.56f)) {
            val w = this.size.width
            val h = this.size.height
            val stroke = Stroke(width = w * 0.14f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val offsets = listOf(0.14f to 0.35f, 0.36f to 0.65f, 0.58f to 1.0f)
            for ((xStart, alpha) in offsets) {
                val p = Path().apply {
                    moveTo(w * xStart, h * 0.22f)
                    lineTo(w * (xStart + 0.24f), h * 0.5f)
                    lineTo(w * xStart, h * 0.78f)
                }
                drawPath(p, color = chevronColor.copy(alpha = alpha), style = stroke)
            }
        }
    }
}

@Composable
fun AccentSpinner(
    modifier: Modifier = Modifier,
    size: Dp = 15.dp,
    strokeWidth: Dp = 1.8.dp,
    color: Color = RunnerThemeTokens.colors.accent,
) {
    val angle = if (ValueAnimator.areAnimatorsEnabled()) {
        val transition = rememberInfiniteTransition(label = "accentSpinner")
        val animated by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "accentSpinAngle",
        )
        animated
    } else {
        -90f
    }
    Canvas(modifier = modifier.size(size)) {
        val pad = strokeWidth.toPx() * 0.7f
        val arcSize = (this.size.minDimension - pad * 2f).coerceAtLeast(1f)
        drawArc(
            color = color,
            startAngle = angle,
            sweepAngle = 260f,
            useCenter = false,
            topLeft = Offset(pad, pad),
            size = Size(arcSize, arcSize),
            style = Stroke(width = strokeWidth.toPx(), cap = StrokeCap.Round),
        )
    }
}

@Composable
fun StatusGlyph(
    status: Status,
    unread: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
) {
    val colors = RunnerThemeTokens.colors
    when (status.effective()) {
        Status.NeedsYou -> {
            Icon(
                imageVector = RunnerIcons.Hand,
                contentDescription = "Needs attention",
                tint = colors.warn,
                modifier = modifier.size(size),
            )
        }
        Status.Working, Status.Starting -> {
            val transition = rememberInfiniteTransition(label = "spinner")
            val angle by transition.animateFloat(
                initialValue = 0f,
                targetValue = 360f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 1050, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart,
                ),
                label = "spinAngle",
            )
            Canvas(modifier = modifier.size(size)) {
                val pad = this.size.minDimension * 0.16f
                val arcSize = this.size.minDimension - pad * 2f
                drawArc(
                    color = colors.fg2,
                    startAngle = angle,
                    sweepAngle = 250f,
                    useCenter = false,
                    topLeft = Offset(pad, pad),
                    size = Size(arcSize, arcSize),
                    style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round),
                )
            }
        }
        Status.Error -> {
            Icon(
                imageVector = RunnerIcons.AlertTriangle,
                contentDescription = "Error",
                tint = colors.danger,
                modifier = modifier.size(size),
            )
        }
        Status.Stopped -> {
            Canvas(modifier = modifier.size(size)) {
                val pad = this.size.minDimension * 0.22f
                val side = this.size.minDimension - pad * 2f
                drawRoundRect(
                    color = colors.fg3,
                    topLeft = Offset(pad, pad),
                    size = Size(side, side),
                    cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                    style = Stroke(width = 1.6.dp.toPx()),
                )
            }
        }
        Status.Idle, is Status.Unrecognized -> {
            if (unread) {
                Canvas(modifier = modifier.size(size)) {
                    drawCircle(
                        color = colors.accent,
                        radius = this.size.minDimension * 0.24f,
                    )
                }
            } else {
                Canvas(modifier = modifier.size(size)) {
                    drawCircle(
                        color = colors.fg3,
                        radius = this.size.minDimension * 0.30f,
                        style = Stroke(width = 1.6.dp.toPx()),
                    )
                }
            }
        }
    }
}

/*
MIT License

Copyright (c) 2026 Lovecast Inc. (Claude and OpenAI marks from Orca)
Copyright (c) 2023 LobeHub (Trae and Copilot marks)
Copyright (c) 2025 Mario Zechner (pi mark traced from pi.dev/logo.svg)
Copyright (c) 2025 Mario Zechner, 2025-2026 Can Bölük, 2026 Stencil Labs, Inc. (oh-my-pi mark from can1357/oh-my-pi/site/public/favicon.svg)
Copyright (c) 2025 thesvg.org (Antigravity vector)

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
*/

internal const val STOPPED_MARK_ALPHA: Float = 0.45f

internal enum class RuntimeMarkKind {
    Claude,
    Codex,
    Copilot,
    Trae,
    Cursor,
    Grok,
    Omp,
    Pi,
    Antigravity,
    OpenCode,
    Shell,
    Unknown,
}

internal data class ResolvedRuntimeMark(
    val kind: RuntimeMarkKind,
    @param:DrawableRes val drawableRes: Int?,
    val contentDescription: String,
    val tint: Color,
    val isFullColor: Boolean,
    val alpha: Float,
)

internal fun resolveRuntimeMark(
    runtime: String?,
    colors: RunnerColors,
    stopped: Boolean = false,
): ResolvedRuntimeMark {
    val alpha = if (stopped) STOPPED_MARK_ALPHA else 1f
    return when (runtime?.trim()?.lowercase()) {
        "claude-code", "claude", "claude code" -> ResolvedRuntimeMark(
            kind = RuntimeMarkKind.Claude,
            drawableRes = R.drawable.ic_runtime_claude,
            contentDescription = "Claude Code",
            tint = if (colors.isLight) Color(0xFFBF5435) else Color(0xFFD97757),
            isFullColor = false,
            alpha = alpha,
        )
        "codex" -> ResolvedRuntimeMark(
            kind = RuntimeMarkKind.Codex,
            drawableRes = R.drawable.ic_runtime_codex,
            contentDescription = "Codex",
            tint = colors.fg,
            isFullColor = false,
            alpha = alpha,
        )
        "copilot" -> ResolvedRuntimeMark(
            kind = RuntimeMarkKind.Copilot,
            drawableRes = R.drawable.ic_runtime_copilot,
            contentDescription = "GitHub Copilot",
            tint = if (colors.isLight) Color(0xFF8534F3) else Color(0xFFB48AFF),
            isFullColor = false,
            alpha = alpha,
        )
        "trae" -> ResolvedRuntimeMark(
            kind = RuntimeMarkKind.Trae,
            drawableRes = R.drawable.ic_runtime_trae,
            contentDescription = "Trae",
            tint = if (colors.isLight) Color(0xFF00834B) else Color(0xFF32F08C),
            isFullColor = false,
            alpha = alpha,
        )
        "cursor" -> ResolvedRuntimeMark(
            kind = RuntimeMarkKind.Cursor,
            drawableRes = R.drawable.ic_runtime_cursor,
            contentDescription = "Cursor",
            tint = colors.fg,
            isFullColor = false,
            alpha = alpha,
        )
        "grok" -> ResolvedRuntimeMark(
            kind = RuntimeMarkKind.Grok,
            drawableRes = R.drawable.ic_runtime_grok,
            contentDescription = "Grok",
            tint = colors.fg,
            isFullColor = false,
            alpha = alpha,
        )
        "omp", "oh-my-pi" -> ResolvedRuntimeMark(
            kind = RuntimeMarkKind.Omp,
            drawableRes = R.drawable.ic_runtime_omp,
            contentDescription = "oh-my-pi",
            tint = colors.fg,
            isFullColor = false,
            alpha = alpha,
        )
        "pi" -> ResolvedRuntimeMark(
            kind = RuntimeMarkKind.Pi,
            drawableRes = R.drawable.ic_runtime_pi,
            contentDescription = "pi",
            tint = Color.Unspecified,
            isFullColor = true,
            alpha = alpha,
        )
        "antigravity" -> ResolvedRuntimeMark(
            kind = RuntimeMarkKind.Antigravity,
            drawableRes = R.drawable.ic_runtime_antigravity,
            contentDescription = "Antigravity",
            tint = Color.Unspecified,
            isFullColor = true,
            alpha = alpha,
        )
        "opencode" -> ResolvedRuntimeMark(
            kind = RuntimeMarkKind.OpenCode,
            drawableRes = R.drawable.ic_runtime_opencode,
            contentDescription = "OpenCode",
            tint = Color.Unspecified,
            isFullColor = true,
            alpha = alpha,
        )
        "shell" -> ResolvedRuntimeMark(
            kind = RuntimeMarkKind.Shell,
            drawableRes = null,
            contentDescription = "Shell",
            tint = colors.accent,
            isFullColor = false,
            alpha = alpha,
        )
        else -> ResolvedRuntimeMark(
            kind = RuntimeMarkKind.Unknown,
            drawableRes = null,
            contentDescription = "Session",
            tint = colors.fg2,
            isFullColor = false,
            alpha = alpha,
        )
    }
}

@Composable
fun RuntimeMark(
    runtime: String?,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
    stopped: Boolean = false,
) {
    val resolved = resolveRuntimeMark(runtime, RunnerThemeTokens.colors, stopped)
    val drawableRes = resolved.drawableRes
    when {
        drawableRes != null && resolved.isFullColor -> {
            Image(
                painter = painterResource(drawableRes),
                contentDescription = resolved.contentDescription,
                contentScale = ContentScale.Fit,
                alpha = resolved.alpha,
                modifier = modifier.size(size),
            )
        }
        drawableRes != null -> {
            Icon(
                painter = painterResource(drawableRes),
                contentDescription = resolved.contentDescription,
                tint = resolved.tint,
                modifier = modifier.size(size).alpha(resolved.alpha),
            )
        }
        else -> {
            Icon(
                imageVector = RunnerIcons.Terminal,
                contentDescription = resolved.contentDescription,
                tint = resolved.tint,
                modifier = modifier.size(size).alpha(resolved.alpha),
            )
        }
    }
}

fun platformIcon(platform: String): ImageVector = when {
    platform.contains("linux", ignoreCase = true) -> RunnerIcons.Server
    platform.contains("mac", ignoreCase = true) || platform.contains("darwin", ignoreCase = true) -> RunnerIcons.Monitor
    platform.contains("win", ignoreCase = true) -> RunnerIcons.Monitor
    else -> RunnerIcons.Laptop
}
