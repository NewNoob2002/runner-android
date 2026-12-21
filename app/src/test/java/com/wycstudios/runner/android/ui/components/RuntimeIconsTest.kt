package com.wycstudios.runner.android.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.PathParser
import com.wycstudios.runner.android.R
import com.wycstudios.runner.android.ui.theme.RunnerColors
import com.wycstudios.runner.android.ui.theme.RunnerThemes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RuntimeIconsTest {

    @Test
    fun allTenRuntimesAndFallbacksResolveExpectedDrawablesTintsAndStoppedAlpha() {
        val dark = RunnerColors(RunnerThemes.RunnerDark)
        val light = RunnerColors(RunnerThemes.RunnerLight)

        val expectedTinted = listOf(
            Triple(listOf("claude-code", "claude", "claude code", "Claude-Code"), R.drawable.ic_runtime_claude, Color(0xFFD97757) to Color(0xFFBF5435)),
            Triple(listOf("codex", "Codex"), R.drawable.ic_runtime_codex, dark.fg to light.fg),
            Triple(listOf("copilot", "Copilot"), R.drawable.ic_runtime_copilot, Color(0xFFB48AFF) to Color(0xFF8534F3)),
            Triple(listOf("trae", "Trae"), R.drawable.ic_runtime_trae, Color(0xFF32F08C) to Color(0xFF00834B)),
            Triple(listOf("cursor", "Cursor"), R.drawable.ic_runtime_cursor, dark.fg to light.fg),
            Triple(listOf("grok", "Grok"), R.drawable.ic_runtime_grok, dark.fg to light.fg),
            Triple(listOf("omp", "oh-my-pi", "OH-MY-PI"), R.drawable.ic_runtime_omp, dark.fg to light.fg),
        )
        for ((aliases, drawableRes, darkLightTints) in expectedTinted) {
            val (darkTint, lightTint) = darkLightTints
            for (alias in aliases) {
                val darkActive = resolveRuntimeMark(alias, dark, stopped = false)
                assertEquals(alias, drawableRes, darkActive.drawableRes)
                assertFalse(alias, darkActive.isFullColor)
                assertEquals(alias, darkTint, darkActive.tint)
                assertEquals(alias, 1f, darkActive.alpha, 0.0001f)

                val lightActive = resolveRuntimeMark(alias, light, stopped = false)
                assertEquals(alias, drawableRes, lightActive.drawableRes)
                assertFalse(alias, lightActive.isFullColor)
                assertEquals(alias, lightTint, lightActive.tint)
                assertEquals(alias, 1f, lightActive.alpha, 0.0001f)

                val darkStopped = resolveRuntimeMark(alias, dark, stopped = true)
                assertEquals(alias, STOPPED_MARK_ALPHA, darkStopped.alpha, 0.0001f)
                assertEquals(alias, 0.45f, darkStopped.alpha, 0.0001f)
            }
        }

        val expectedFullColor = listOf(
            "pi" to R.drawable.ic_runtime_pi,
            "antigravity" to R.drawable.ic_runtime_antigravity,
            "opencode" to R.drawable.ic_runtime_opencode,
        )
        for ((name, drawableRes) in expectedFullColor) {
            for (palette in listOf(dark, light)) {
                val active = resolveRuntimeMark(name, palette, stopped = false)
                assertEquals(name, drawableRes, active.drawableRes)
                assertTrue(name, active.isFullColor)
                assertEquals(name, Color.Unspecified, active.tint)
                assertEquals(name, 1f, active.alpha, 0.0001f)

                val stopped = resolveRuntimeMark(name, palette, stopped = true)
                assertEquals(name, 0.45f, stopped.alpha, 0.0001f)
            }
        }

        val shellDark = resolveRuntimeMark("shell", dark, stopped = false)
        assertEquals(RuntimeMarkKind.Shell, shellDark.kind)
        assertNull(shellDark.drawableRes)
        assertEquals(dark.accent, shellDark.tint)
        assertEquals(1f, shellDark.alpha, 0.0001f)
        assertEquals(0.45f, resolveRuntimeMark("shell", dark, stopped = true).alpha, 0.0001f)

        val shellLight = resolveRuntimeMark("shell", light, stopped = false)
        assertEquals(light.accent, shellLight.tint)

        for (unknown in listOf(null, "", "  ", "mystery-runtime")) {
            val resolved = resolveRuntimeMark(unknown, dark, stopped = false)
            assertEquals(RuntimeMarkKind.Unknown, resolved.kind)
            assertNull(resolved.drawableRes)
            assertEquals(dark.fg2, resolved.tint)
            assertEquals(0.45f, resolveRuntimeMark(unknown, light, stopped = true).alpha, 0.0001f)
        }
    }

    @Test
    fun vectorDrawableAssetsParseCleanlyPreserveEvenOddAndPngAssetsHaveValidHeaders() {
        val resDir = listOf(
            File("src/main/res"),
            File("app/src/main/res"),
        ).firstOrNull { it.isDirectory }
        assertNotNull("Could not locate app res directory", resDir)

        val drawableDir = File(resDir!!, "drawable")
        val vectorNames = listOf(
            "ic_runtime_claude.xml",
            "ic_runtime_codex.xml",
            "ic_runtime_copilot.xml",
            "ic_runtime_trae.xml",
            "ic_runtime_cursor.xml",
            "ic_runtime_grok.xml",
            "ic_runtime_omp.xml",
            "ic_runtime_pi.xml",
        )
        val evenOddRequired = setOf("ic_runtime_codex.xml", "ic_runtime_copilot.xml", "ic_runtime_grok.xml")
        val pathRegex = Regex("""android:pathData="([^"]+)"""")

        for (name in vectorNames) {
            val file = File(drawableDir, name)
            assertTrue("Missing $name", file.isFile)
            val xml = file.readText()
            val matches = pathRegex.findAll(xml).toList()
            assertTrue("Expected at least one pathData in $name", matches.isNotEmpty())
            for (match in matches) {
                val nodes = PathParser().parsePathString(match.groupValues[1]).toNodes()
                assertTrue("Empty parsed nodes for $name", nodes.isNotEmpty())
            }
            if (name in evenOddRequired) {
                assertTrue("$name must declare android:fillType=\"evenOdd\"", xml.contains("""android:fillType="evenOdd""""))
            }
            if (name == "ic_runtime_pi.xml") {
                for (brandHex in listOf("#F09082", "#4D9ABF", "#F1BE58")) {
                    assertTrue("ic_runtime_pi.xml must keep $brandHex", xml.contains(brandHex))
                }
            }
        }

        val nodpiDir = File(resDir, "drawable-nodpi")
        val pngMagic = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        for (pngName in listOf("ic_runtime_antigravity.png", "ic_runtime_opencode.png")) {
            val file = File(nodpiDir, pngName)
            assertTrue("Missing $pngName", file.isFile)
            val bytes = file.readBytes()
            assertTrue("$pngName must be a valid PNG", bytes.size >= pngMagic.size && bytes.copyOfRange(0, 8).contentEquals(pngMagic))
        }
    }
}
