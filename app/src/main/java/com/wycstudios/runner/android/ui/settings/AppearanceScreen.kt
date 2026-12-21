package com.wycstudios.runner.android.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wycstudios.runner.android.stores.AppPreferences
import com.wycstudios.runner.android.stores.PreferencesStore
import com.wycstudios.runner.android.ui.components.RoleAvatar
import com.wycstudios.runner.android.ui.components.RunnerCard
import com.wycstudios.runner.android.ui.components.RunnerDivider
import com.wycstudios.runner.android.ui.components.RunnerIcons
import com.wycstudios.runner.android.ui.components.RunnerSectionLabel
import com.wycstudios.runner.android.ui.components.RunnerTopBar
import com.wycstudios.runner.android.ui.theme.AppearanceMode
import com.wycstudios.runner.android.ui.theme.RunnerThemeSpec
import com.wycstudios.runner.android.ui.theme.RunnerThemeTokens
import com.wycstudios.runner.android.ui.theme.RunnerThemes
import kotlin.math.roundToInt

@Composable
fun AppearanceScreen(
    preferencesStore: PreferencesStore,
    onBack: () -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    val prefs by preferencesStore.preferences.collectAsState()
    val systemDark = isSystemInDarkTheme()
    val resolved = RunnerThemes.resolve(
        mode = prefs.appearanceMode,
        systemDark = systemDark,
        darkThemeId = prefs.darkThemeId,
        lightThemeId = prefs.lightThemeId,
    )

    Column(modifier = Modifier.fillMaxSize()) {
        RunnerTopBar(title = "Appearance", onBack = onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            item(key = "mode_section") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    RunnerSectionLabel(text = "Mode")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.panel)
                            .border(1.dp, colors.line, RoundedCornerShape(14.dp))
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        ModeSegmentButton(
                            label = "Auto",
                            icon = RunnerIcons.Smartphone,
                            selected = prefs.appearanceMode == AppearanceMode.Auto,
                            onClick = { preferencesStore.setAppearanceMode(AppearanceMode.Auto) },
                            modifier = Modifier.weight(1f),
                        )
                        ModeSegmentButton(
                            label = "Light",
                            icon = RunnerIcons.Sun,
                            selected = prefs.appearanceMode == AppearanceMode.Light,
                            onClick = { preferencesStore.setAppearanceMode(AppearanceMode.Light) },
                            modifier = Modifier.weight(1f),
                        )
                        ModeSegmentButton(
                            label = "Dark",
                            icon = RunnerIcons.Moon,
                            selected = prefs.appearanceMode == AppearanceMode.Dark,
                            onClick = { preferencesStore.setAppearanceMode(AppearanceMode.Dark) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Text(
                        text = "Auto follows Android system theme.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.fg3,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }

            item(key = "light_themes") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ThemeCarouselHeader(
                        title = "Light mode theme",
                        activeNow = resolved.isLight,
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(RunnerThemes.LIGHT_THEMES, key = { it.id }) { spec ->
                            ThemePreviewCard(
                                spec = spec,
                                selected = prefs.lightThemeId == spec.id,
                                onClick = { preferencesStore.setLightThemeId(spec.id) },
                            )
                        }
                    }
                }
            }

            item(key = "dark_themes") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ThemeCarouselHeader(
                        title = "Dark mode theme",
                        activeNow = !resolved.isLight,
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(RunnerThemes.DARK_THEMES, key = { it.id }) { spec ->
                            ThemePreviewCard(
                                spec = spec,
                                selected = prefs.darkThemeId == spec.id,
                                onClick = { preferencesStore.setDarkThemeId(spec.id) },
                            )
                        }
                    }
                }
            }

            item(key = "text_size") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    RunnerSectionLabel(text = "Text size")
                    RunnerCard {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            RoleAvatar(seed = "coder", size = 28.dp)
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "@coder · 9:41",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.accent,
                                )
                                Text(
                                    text = "Tests pass on compact and foldable screens. Handing off the diff for review.",
                                    fontSize = prefs.uiTextSizeSp.sp,
                                    lineHeight = (prefs.uiTextSizeSp + 5).sp,
                                    color = colors.fg,
                                )
                            }
                        }

                        RunnerDivider()

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "UI text size",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.fg,
                                )
                                val label = if (prefs.uiTextSizeSp == AppPreferences.DEFAULT_UI_TEXT_SIZE_SP) {
                                    "Default · ${prefs.uiTextSizeSp} sp"
                                } else {
                                    "${prefs.uiTextSizeSp} sp"
                                }
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.fg2,
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text("A", fontSize = 13.sp, color = colors.fg2)
                                Slider(
                                    value = prefs.uiTextSizeSp.toFloat(),
                                    onValueChange = { preferencesStore.setUiTextSizeSp(it.roundToInt()) },
                                    valueRange = AppPreferences.MIN_UI_TEXT_SIZE_SP.toFloat()..AppPreferences.MAX_UI_TEXT_SIZE_SP.toFloat(),
                                    steps = AppPreferences.MAX_UI_TEXT_SIZE_SP - AppPreferences.MIN_UI_TEXT_SIZE_SP - 1,
                                    colors = SliderDefaults.colors(
                                        thumbColor = colors.fg,
                                        activeTrackColor = colors.accent,
                                        inactiveTrackColor = colors.lineStrong,
                                    ),
                                    modifier = Modifier.weight(1f),
                                )
                                Text("A", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = colors.fg)
                            }
                        }
                    }
                }
            }

            item(key = "bottom_pad") { Spacer(modifier = Modifier.height(12.dp)) }
        }
    }
}

@Composable
private fun ModeSegmentButton(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = RunnerThemeTokens.colors
    Row(
        modifier = modifier
            .height(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) colors.segSelected else Color.Transparent)
            .border(
                width = if (selected) 1.dp else 0.dp,
                color = if (selected) colors.segSelectedBorder else Color.Transparent,
                shape = RoundedCornerShape(10.dp),
            )
            .clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) colors.fg else colors.fg2,
            modifier = Modifier.size(15.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = if (selected) colors.fg else colors.fg2,
        )
    }
}

@Composable
private fun ThemeCarouselHeader(
    title: String,
    activeNow: Boolean,
) {
    val colors = RunnerThemeTokens.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = colors.fg,
        )
        if (activeNow) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(colors.accentTint)
                    .border(1.dp, colors.accentBorder, RoundedCornerShape(999.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(colors.accent),
                )
                Text(
                    text = "Active now",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.accent,
                )
            }
        }
    }
}

@Composable
private fun ThemePreviewCard(
    spec: RunnerThemeSpec,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    val cardBorder = if (selected) colors.accent else colors.lineStrong

    Column(
        modifier = Modifier
            .width(174.dp)
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(92.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(spec.terminal.background))
                .border(if (selected) 2.dp else 1.dp, cardBorder, RoundedCornerShape(14.dp)),
        ) {
            // Mini sidebar
            Column(
                modifier = Modifier
                    .width(34.dp)
                    .fillMaxHeight()
                    .background(Color(spec.sidebar))
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color(spec.fg2)),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.75f)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color(spec.fg3)),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color(spec.fg3)),
                )
            }

            // Mini terminal preview pane
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .width(46.dp)
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(Color(spec.terminal.foreground)),
                    )
                    Box(
                        modifier = Modifier
                            .width(16.dp)
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(Color(spec.accent)),
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.85f)
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(Color(spec.terminal.foreground).copy(alpha = 0.75f)),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.55f)
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(Color(spec.accent)),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.68f)
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(Color(spec.fg3)),
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = spec.label,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                ),
                color = if (selected) colors.fg else colors.fg2,
            )
            if (selected) {
                Icon(
                    imageVector = RunnerIcons.Check,
                    contentDescription = "Selected",
                    tint = colors.accent,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }
}
