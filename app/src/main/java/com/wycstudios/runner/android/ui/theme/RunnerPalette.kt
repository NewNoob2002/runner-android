package com.wycstudios.runner.android.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.pow

@Serializable
enum class AppearanceMode {
    @SerialName("auto")
    Auto,

    @SerialName("light")
    Light,

    @SerialName("dark")
    Dark,
}

data class AvatarPalette(
    val fixed: List<Long>,
    val accent: Long,
    val warn: Long,
)

data class TerminalThemeColors(
    val background: Long,
    val foreground: Long,
    val cursor: Long,
    val cursorAccent: Long,
    val selection: Long,
    val green: Long,
    val yellow: Long,
    val red: Long,
    val blue: Long,
    val dim: Long,
)

data class RunnerThemeSpec(
    val id: String,
    val label: String,
    val isLight: Boolean,
    val bg: Long,
    val panel: Long,
    val raised: Long,
    val segSelected: Long,
    val segSelectedBorder: Long,
    val line: Long,
    val lineStrong: Long,
    val sidebar: Long,
    val sidebarSelected: Long,
    val surfaceSelected: Long,
    val fg: Long,
    val fg2: Long,
    val fg3: Long,
    val accent: Long,
    val accentInk: Long,
    val warn: Long,
    val danger: Long,
    val info: Long,
    val terminal: TerminalThemeColors,
    val avatar: AvatarPalette,
)

object RunnerThemes {
    const val DEFAULT_DARK_ID: String = "carbon"
    const val DEFAULT_LIGHT_ID: String = "runner-light"

    private val darkAvatarFixed = listOf(
        0xFFFF8A4CL,
        0xFFC792EAL,
        0xFFF07178L,
        0xFF62D9F5L,
        0xFFA3E635L,
        0xFF7AA2F7L,
        0xFFFF6B9DL,
        0xFFC3E88DL,
    )

    val RunnerDark = RunnerThemeSpec(
        id = "carbon",
        label = "Runner",
        isLight = false,
        bg = 0xFF1C1D23L,
        panel = 0xFF24262DL,
        raised = 0xFF2D2F38L,
        segSelected = 0xFF363842L,
        segSelectedBorder = 0xFF484B58L,
        line = 0xFF2B2D36L,
        lineStrong = 0xFF393C47L,
        sidebar = 0xFF15161AL,
        sidebarSelected = 0xFF24262DL,
        surfaceSelected = 0xFF363842L,
        fg = 0xFFDCDCE0L,
        fg2 = 0xFF9A9BA5L,
        fg3 = 0xFF636570L,
        accent = 0xFF00FF9CL,
        accentInk = 0xFF001F10L,
        warn = 0xFFFFB020L,
        danger = 0xFFFF4D6DL,
        info = 0xFF39E5FFL,
        terminal = TerminalThemeColors(
            background = 0xFF1C1D23L,
            foreground = 0xFFDCDCE0L,
            cursor = 0xFF00FF9CL,
            cursorAccent = 0xFF1C1D23L,
            selection = 0xFF3B3E49L,
            green = 0xFF00FF9CL,
            yellow = 0xFFFFB020L,
            red = 0xFFFF4D6DL,
            blue = 0xFF61AFEFL,
            dim = 0xFF636570L,
        ),
        avatar = AvatarPalette(fixed = darkAvatarFixed, accent = 0xFF00FF9CL, warn = 0xFFFFB020L),
    )

    val CatppuccinMocha = RunnerThemeSpec(
        id = "catppuccin-mocha",
        label = "Catppuccin Mocha",
        isLight = false,
        bg = 0xFF1E1E2EL,
        panel = 0xFF313244L,
        raised = 0xFF45475AL,
        segSelected = 0xFF45475AL,
        segSelectedBorder = 0xFF5C5F77L,
        line = 0xFF45475AL,
        lineStrong = 0xFF585B70L,
        sidebar = 0xFF181825L,
        sidebarSelected = 0xFF313244L,
        surfaceSelected = 0xFF585B70L,
        fg = 0xFFCDD6F4L,
        fg2 = 0xFFA6ADC8L,
        fg3 = 0xFF6C7086L,
        accent = 0xFFCBA6F7L,
        accentInk = 0xFF1E1E2EL,
        warn = 0xFFF9E2AFL,
        danger = 0xFFF38BA8L,
        info = 0xFF74C7ECL,
        terminal = TerminalThemeColors(
            background = 0xFF1E1E2EL,
            foreground = 0xFFCDD6F4L,
            cursor = 0xFFF5E0DCL,
            cursorAccent = 0xFF1E1E2EL,
            selection = 0xFF585B70L,
            green = 0xFFA6E3A1L,
            yellow = 0xFFF9E2AFL,
            red = 0xFFF38BA8L,
            blue = 0xFF89B4FAL,
            dim = 0xFF6C7086L,
        ),
        avatar = AvatarPalette(fixed = darkAvatarFixed, accent = 0xFFCBA6F7L, warn = 0xFFF9E2AFL),
    )

    val RosePineMoon = RunnerThemeSpec(
        id = "rose-pine-moon",
        label = "Rosé Pine Moon",
        isLight = false,
        bg = 0xFF232136L,
        panel = 0xFF2A273FL,
        raised = 0xFF393552L,
        segSelected = 0xFF3E3A59L,
        segSelectedBorder = 0xFF56526EL,
        line = 0xFF393552L,
        lineStrong = 0xFF56526EL,
        sidebar = 0xFF1B192BL,
        sidebarSelected = 0xFF2A273FL,
        surfaceSelected = 0xFF44415AL,
        fg = 0xFFE0DEF4L,
        fg2 = 0xFF908CAAL,
        fg3 = 0xFF6E6A86L,
        accent = 0xFFEA9A97L,
        accentInk = 0xFF232136L,
        warn = 0xFFF6C177L,
        danger = 0xFFEB6F92L,
        info = 0xFF9CCFD8L,
        terminal = TerminalThemeColors(
            background = 0xFF232136L,
            foreground = 0xFFE0DEF4L,
            cursor = 0xFFE0DEF4L,
            cursorAccent = 0xFF232136L,
            selection = 0xFF44415AL,
            green = 0xFF3E8FB0L,
            yellow = 0xFFF6C177L,
            red = 0xFFEB6F92L,
            blue = 0xFF9CCFD8L,
            dim = 0xFF6E6A86L,
        ),
        avatar = AvatarPalette(fixed = darkAvatarFixed, accent = 0xFFEA9A97L, warn = 0xFFF6C177L),
    )

    val TokyoNight = RunnerThemeSpec(
        id = "tokyo-night",
        label = "Tokyo Night",
        isLight = false,
        bg = 0xFF1A1B26L,
        panel = 0xFF24283BL,
        raised = 0xFF2F3549L,
        segSelected = 0xFF333952L,
        segSelectedBorder = 0xFF474F72L,
        line = 0xFF292E42L,
        lineStrong = 0xFF3B4261L,
        sidebar = 0xFF13151FL,
        sidebarSelected = 0xFF24283BL,
        surfaceSelected = 0xFF3B4261L,
        fg = 0xFFC0CAF5L,
        fg2 = 0xFFA9B1D6L,
        fg3 = 0xFF565F89L,
        accent = 0xFF7AA2F7L,
        accentInk = 0xFF1A1B26L,
        warn = 0xFFE0AF68L,
        danger = 0xFFF7768EL,
        info = 0xFF7DCFFFL,
        terminal = TerminalThemeColors(
            background = 0xFF1A1B26L,
            foreground = 0xFFC0CAF5L,
            cursor = 0xFFC0CAF5L,
            cursorAccent = 0xFF1A1B26L,
            selection = 0xFF283457L,
            green = 0xFF9ECE6AL,
            yellow = 0xFFE0AF68L,
            red = 0xFFF7768EL,
            blue = 0xFF7AA2F7L,
            dim = 0xFF565F89L,
        ),
        avatar = AvatarPalette(fixed = darkAvatarFixed, accent = 0xFF7AA2F7L, warn = 0xFFE0AF68L),
    )

    val GruvboxDark = RunnerThemeSpec(
        id = "gruvbox-dark",
        label = "Gruvbox Dark",
        isLight = false,
        bg = 0xFF282828L,
        panel = 0xFF32302FL,
        raised = 0xFF3C3836L,
        segSelected = 0xFF49433FL,
        segSelectedBorder = 0xFF625850L,
        line = 0xFF3C3836L,
        lineStrong = 0xFF504945L,
        sidebar = 0xFF1D2021L,
        sidebarSelected = 0xFF32302FL,
        surfaceSelected = 0xFF504945L,
        fg = 0xFFEBDBB2L,
        fg2 = 0xFFBDAE93L,
        fg3 = 0xFF928374L,
        accent = 0xFFFE8019L,
        accentInk = 0xFF282828L,
        warn = 0xFFFABD2FL,
        danger = 0xFFFB4934L,
        info = 0xFF83A598L,
        terminal = TerminalThemeColors(
            background = 0xFF282828L,
            foreground = 0xFFEBDBB2L,
            cursor = 0xFFEBDBB2L,
            cursorAccent = 0xFF282828L,
            selection = 0xFF504945L,
            green = 0xFFB8BB26L,
            yellow = 0xFFFABD2FL,
            red = 0xFFFB4934L,
            blue = 0xFF83A598L,
            dim = 0xFF928374L,
        ),
        avatar = AvatarPalette(fixed = darkAvatarFixed, accent = 0xFFFE8019L, warn = 0xFFFABD2FL),
    )

    val SolarizedDark = RunnerThemeSpec(
        id = "solarized-dark",
        label = "Solarized Dark",
        isLight = false,
        bg = 0xFF002B36L,
        panel = 0xFF073642L,
        raised = 0xFF0E4552L,
        segSelected = 0xFF093B46L,
        segSelectedBorder = 0xFF1D5F6FL,
        line = 0xFF0E4552L,
        lineStrong = 0xFF165361L,
        sidebar = 0xFF002029L,
        sidebarSelected = 0xFF073642L,
        surfaceSelected = 0xFF165363L,
        fg = 0xFF93A1A1L,
        fg2 = 0xFF839496L,
        fg3 = 0xFF586E75L,
        accent = 0xFF268BD2L,
        accentInk = 0xFFFFFFFFL,
        warn = 0xFFB58900L,
        danger = 0xFFDC322FL,
        info = 0xFF2AA198L,
        terminal = TerminalThemeColors(
            background = 0xFF002B36L,
            foreground = 0xFF839496L,
            cursor = 0xFF839496L,
            cursorAccent = 0xFF002B36L,
            selection = 0xFF0E4552L,
            green = 0xFF859900L,
            yellow = 0xFFB58900L,
            red = 0xFFDC322FL,
            blue = 0xFF268BD2L,
            dim = 0xFF586E75L,
        ),
        avatar = AvatarPalette(fixed = darkAvatarFixed, accent = 0xFF268BD2L, warn = 0xFFB58900L),
    )

    val RunnerLight = RunnerThemeSpec(
        id = "runner-light",
        label = "Runner Light",
        isLight = true,
        bg = 0xFFE2E4E9L,
        panel = 0xFFF2F3F5L,
        raised = 0xFFE5E7ECL,
        segSelected = 0xFFFFFFFFL,
        segSelectedBorder = 0xFFC2C6CFL,
        line = 0xFFCFD2DAL,
        lineStrong = 0xFFC2C6CFL,
        sidebar = 0xFFD6D9E1L,
        sidebarSelected = 0xFFF2F3F5L,
        surfaceSelected = 0xFFD0D4DDL,
        fg = 0xFF1C1D22L,
        fg2 = 0xFF555863L,
        fg3 = 0xFF7E818EL,
        accent = 0xFF00A66AL,
        accentInk = 0xFFFFFFFFL,
        warn = 0xFFC27C0EL,
        danger = 0xFFD63B57L,
        info = 0xFF0A8FB3L,
        terminal = TerminalThemeColors(
            background = 0xFFECE7DFL,
            foreground = 0xFF575279L,
            cursor = 0xFF00A66AL,
            cursorAccent = 0xFFECE7DFL,
            selection = 0xFFDFDAD9L,
            green = 0xFF008B57L,
            yellow = 0xFFC27C0EL,
            red = 0xFFD63B57L,
            blue = 0xFF286983L,
            dim = 0xFF7E818EL,
        ),
        avatar = AvatarPalette(
            fixed = listOf(
                0xFFB84E12L,
                0xFF7C3AEDL,
                0xFFD02B49L,
                0xFF087896L,
                0xFF457C0DL,
                0xFF2F64E0L,
                0xFFC92A6AL,
                0xFF2C7D41L,
            ),
            accent = 0xFF007E51L,
            warn = 0xFF9A620BL,
        ),
    )

    val CatppuccinLatte = RunnerThemeSpec(
        id = "catppuccin-latte",
        label = "Catppuccin Latte",
        isLight = true,
        bg = 0xFFEFF1F5L,
        panel = 0xFFE6E9EFL,
        raised = 0xFFFFFFFFL,
        segSelected = 0xFFFFFFFFL,
        segSelectedBorder = 0xFFB6BAC8L,
        line = 0xFFCCD0DAL,
        lineStrong = 0xFFBCC0CCL,
        sidebar = 0xFFE6E9EFL,
        sidebarSelected = 0xFFF4F5F8L,
        surfaceSelected = 0xFFDCE0EAL,
        fg = 0xFF4C4F69L,
        fg2 = 0xFF6C6F85L,
        fg3 = 0xFF8C8FA1L,
        accent = 0xFF8839EFL,
        accentInk = 0xFFFFFFFFL,
        warn = 0xFFDF8E1DL,
        danger = 0xFFD20F39L,
        info = 0xFF209FB5L,
        terminal = TerminalThemeColors(
            background = 0xFFEFF1F5L,
            foreground = 0xFF4C4F69L,
            cursor = 0xFFDC8A78L,
            cursorAccent = 0xFFEFF1F5L,
            selection = 0xFFBCC0CCL,
            green = 0xFF40A02BL,
            yellow = 0xFFDF8E1DL,
            red = 0xFFD20F39L,
            blue = 0xFF1E66F5L,
            dim = 0xFF8C8FA1L,
        ),
        avatar = AvatarPalette(
            fixed = listOf(
                0xFFC45313L,
                0xFF7C3AEDL,
                0xFFD63A56L,
                0xFF0980A0L,
                0xFF4A840EL,
                0xFF2F64E0L,
                0xFFC92A6AL,
                0xFF2F8545L,
            ),
            accent = 0xFF8839EFL,
            warn = 0xFFA46815L,
        ),
    )

    val RosePineDawn = RunnerThemeSpec(
        id = "rose-pine-dawn",
        label = "Rosé Pine Dawn",
        isLight = true,
        bg = 0xFFFAF4EDL,
        panel = 0xFFFFFAF3L,
        raised = 0xFFF4EDE8L,
        segSelected = 0xFFFFFFFFL,
        segSelectedBorder = 0xFFC9C1BEL,
        line = 0xFFE8DED7L,
        lineStrong = 0xFFCECACDL,
        sidebar = 0xFFF2E9E1L,
        sidebarSelected = 0xFFF9F5F2L,
        surfaceSelected = 0xFFDFDAD9L,
        fg = 0xFF575279L,
        fg2 = 0xFF797593L,
        fg3 = 0xFF9893A5L,
        accent = 0xFF286983L,
        accentInk = 0xFFFFFFFFL,
        warn = 0xFFC47C18L,
        danger = 0xFFB4637AL,
        info = 0xFF3A7A85L,
        terminal = TerminalThemeColors(
            background = 0xFFF5F1EBL,
            foreground = 0xFF575279L,
            cursor = 0xFF575279L,
            cursorAccent = 0xFFF5F1EBL,
            selection = 0xFFDFDAD9L,
            green = 0xFF286983L,
            yellow = 0xFFEA9D34L,
            red = 0xFFB4637AL,
            blue = 0xFF56949FL,
            dim = 0xFF9893A5L,
        ),
        avatar = AvatarPalette(
            fixed = listOf(
                0xFFBF5113L,
                0xFF7C3AEDL,
                0xFFD43350L,
                0xFF097D9CL,
                0xFF48810EL,
                0xFF2F64E0L,
                0xFFC92A6AL,
                0xFF2E8244L,
            ),
            accent = 0xFF286983L,
            warn = 0xFFA16614L,
        ),
    )

    val TokyoNightDay = RunnerThemeSpec(
        id = "tokyo-night-day",
        label = "Tokyo Night Day",
        isLight = true,
        bg = 0xFFE1E2E7L,
        panel = 0xFFEAEBF0L,
        raised = 0xFFF4F5F8L,
        segSelected = 0xFFFFFFFFL,
        segSelectedBorder = 0xFFA9AFC6L,
        line = 0xFFC4C8DAL,
        lineStrong = 0xFFB4B8CCL,
        sidebar = 0xFFD0D5E3L,
        sidebarSelected = 0xFFEAECF2L,
        surfaceSelected = 0xFFC4C8DAL,
        fg = 0xFF3760BFL,
        fg2 = 0xFF52629EL,
        fg3 = 0xFF848CB5L,
        accent = 0xFF2E7DE9L,
        accentInk = 0xFFFFFFFFL,
        warn = 0xFF8C6C3EL,
        danger = 0xFFF52A65L,
        info = 0xFF007197L,
        terminal = TerminalThemeColors(
            background = 0xFFE1E2E7L,
            foreground = 0xFF3760BFL,
            cursor = 0xFF3760BFL,
            cursorAccent = 0xFFE1E2E7L,
            selection = 0xFFB7C1E3L,
            green = 0xFF587539L,
            yellow = 0xFF8C6C3EL,
            red = 0xFFF52A65L,
            blue = 0xFF2E7DE9L,
            dim = 0xFF848CB5L,
        ),
        avatar = AvatarPalette(
            fixed = listOf(
                0xFFAD4911L,
                0xFF7C3AEDL,
                0xFFC32945L,
                0xFF08708DL,
                0xFF41740DL,
                0xFF265DDFL,
                0xFFC02865L,
                0xFF29753DL,
            ),
            accent = 0xFF1664CEL,
            warn = 0xFF7F6238L,
        ),
    )

    val GruvboxLight = RunnerThemeSpec(
        id = "gruvbox-light",
        label = "Gruvbox Light",
        isLight = true,
        bg = 0xFFFBF1C7L,
        panel = 0xFFF2E5BCL,
        raised = 0xFFF9F5D7L,
        segSelected = 0xFFFFFDF2L,
        segSelectedBorder = 0xFFB8A688L,
        line = 0xFFD5C4A1L,
        lineStrong = 0xFFBDAE93L,
        sidebar = 0xFFEBDBB2L,
        sidebarSelected = 0xFFF6EED5L,
        surfaceSelected = 0xFFD5C4A1L,
        fg = 0xFF3C3836L,
        fg2 = 0xFF665C54L,
        fg3 = 0xFF928374L,
        accent = 0xFFAF3A03L,
        accentInk = 0xFFFFFFFFL,
        warn = 0xFFB57614L,
        danger = 0xFFCC241DL,
        info = 0xFF076678L,
        terminal = TerminalThemeColors(
            background = 0xFFFBF1C7L,
            foreground = 0xFF3C3836L,
            cursor = 0xFF3C3836L,
            cursorAccent = 0xFFFBF1C7L,
            selection = 0xFFD5C4A1L,
            green = 0xFF79740EL,
            yellow = 0xFFB57614L,
            red = 0xFFCC241DL,
            blue = 0xFF076678L,
            dim = 0xFF928374L,
        ),
        avatar = AvatarPalette(
            fixed = listOf(
                0xFFA64610L,
                0xFF7834ECL,
                0xFFBC2742L,
                0xFF086C87L,
                0xFF3E6F0CL,
                0xFF2159DBL,
                0xFFB82761L,
                0xFF28713AL,
            ),
            accent = 0xFFAF3A03L,
            warn = 0xFF89590FL,
        ),
    )

    val SolarizedLight = RunnerThemeSpec(
        id = "solarized-light",
        label = "Solarized Light",
        isLight = true,
        bg = 0xFFFDF6E3L,
        panel = 0xFFEEE8D5L,
        raised = 0xFFFDF9EEL,
        segSelected = 0xFFFFFFFFL,
        segSelectedBorder = 0xFFC4BA9EL,
        line = 0xFFE0D8C0L,
        lineStrong = 0xFFD3CAB1L,
        sidebar = 0xFFEEE8D5L,
        sidebarSelected = 0xFFF7F5ECL,
        surfaceSelected = 0xFFE4DCC4L,
        fg = 0xFF586E75L,
        fg2 = 0xFF657B83L,
        fg3 = 0xFF93A1A1L,
        accent = 0xFF268BD2L,
        accentInk = 0xFFFFFFFFL,
        warn = 0xFFB58900L,
        danger = 0xFFDC322FL,
        info = 0xFF2AA198L,
        terminal = TerminalThemeColors(
            background = 0xFFFDF6E3L,
            foreground = 0xFF657B83L,
            cursor = 0xFF657B83L,
            cursorAccent = 0xFFFDF6E3L,
            selection = 0xFFE4DCC4L,
            green = 0xFF859900L,
            yellow = 0xFFB58900L,
            red = 0xFFDC322FL,
            blue = 0xFF268BD2L,
            dim = 0xFF93A1A1L,
        ),
        avatar = AvatarPalette(
            fixed = listOf(
                0xFFC25213L,
                0xFF7C3AEDL,
                0xFFD53854L,
                0xFF097F9EL,
                0xFF49830EL,
                0xFF2F64E0L,
                0xFFC92A6AL,
                0xFF2F8445L,
            ),
            accent = 0xFF217AB8L,
            warn = 0xFF936F00L,
        ),
    )

    val DARK_THEMES: List<RunnerThemeSpec> = listOf(
        RunnerDark,
        CatppuccinMocha,
        RosePineMoon,
        TokyoNight,
        GruvboxDark,
        SolarizedDark,
    )

    val LIGHT_THEMES: List<RunnerThemeSpec> = listOf(
        RunnerLight,
        CatppuccinLatte,
        RosePineDawn,
        TokyoNightDay,
        GruvboxLight,
        SolarizedLight,
    )

    val ALL: List<RunnerThemeSpec> = DARK_THEMES + LIGHT_THEMES

    private val byId: Map<String, RunnerThemeSpec> = ALL.associateBy { it.id }

    fun findById(id: String): RunnerThemeSpec? = byId[id]

    fun darkById(id: String): RunnerThemeSpec =
        DARK_THEMES.firstOrNull { it.id == id } ?: RunnerDark

    fun lightById(id: String): RunnerThemeSpec =
        LIGHT_THEMES.firstOrNull { it.id == id } ?: RunnerLight

    fun resolve(
        mode: AppearanceMode,
        systemDark: Boolean,
        darkThemeId: String,
        lightThemeId: String,
    ): RunnerThemeSpec {
        val useLight = when (mode) {
            AppearanceMode.Auto -> !systemDark
            AppearanceMode.Light -> true
            AppearanceMode.Dark -> false
        }
        return if (useLight) lightById(lightThemeId) else darkById(darkThemeId)
    }
}

data class RunnerColors(
    val spec: RunnerThemeSpec,
    val bg: Color = Color(spec.bg),
    val panel: Color = Color(spec.panel),
    val raised: Color = Color(spec.raised),
    val segSelected: Color = Color(spec.segSelected),
    val segSelectedBorder: Color = Color(spec.segSelectedBorder),
    val line: Color = Color(spec.line),
    val lineStrong: Color = Color(spec.lineStrong),
    val sidebar: Color = Color(spec.sidebar),
    val sidebarSelected: Color = Color(spec.sidebarSelected),
    val surfaceSelected: Color = Color(spec.surfaceSelected),
    val fg: Color = Color(spec.fg),
    val fg2: Color = Color(spec.fg2),
    val fg3: Color = Color(spec.fg3),
    val accent: Color = Color(spec.accent),
    val accentInk: Color = Color(spec.accentInk),
    val accentTint: Color = Color(spec.accent).copy(alpha = 0.13f),
    val accentBorder: Color = Color(spec.accent).copy(alpha = if (spec.isLight) 0.34f else 0.30f),
    val warn: Color = Color(spec.warn),
    val warnTint: Color = Color(spec.warn).copy(alpha = if (spec.isLight) 0.12f else 0.13f),
    val warnBorder: Color = Color(spec.warn).copy(alpha = if (spec.isLight) 0.30f else 0.32f),
    val danger: Color = Color(spec.danger),
    val dangerTint: Color = Color(spec.danger).copy(alpha = if (spec.isLight) 0.12f else 0.15f),
    val dangerBorder: Color = Color(spec.danger).copy(alpha = 0.32f),
    val info: Color = Color(spec.info),
    val avatarTileBg: Color = if (spec.isLight) Color(spec.fg).copy(alpha = 0.08f) else Color(spec.raised),
    val isLight: Boolean = spec.isLight,
    val accentText: Color = RunnerContrast.ensureContrast(
        color = if (spec.isLight) Color(spec.avatar.accent) else accent,
        reference = accentTint.compositeOver(panel),
        minRatio = 4.6,
        darken = spec.isLight,
    ),
    val accentButtonBg: Color = RunnerContrast.ensureContrast(
        color = if (spec.isLight) Color(spec.avatar.accent) else accent,
        reference = accentInk,
        minRatio = 4.6,
        darken = RunnerContrast.relativeLuminance(accentInk) > 0.5,
    ),
    val dangerText: Color = RunnerContrast.ensureContrast(
        color = danger,
        reference = panel,
        minRatio = 4.6,
        darken = spec.isLight,
    ),
)

internal object RunnerContrast {
    fun relativeLuminance(color: Color): Double {
        fun channel(v: Float): Double {
            val c = v.toDouble().coerceIn(0.0, 1.0)
            return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)
    }

    fun contrastRatio(foreground: Color, background: Color): Double {
        val fg = if (foreground.alpha < 1f) foreground.compositeOver(background) else foreground
        val l1 = relativeLuminance(fg)
        val l2 = relativeLuminance(background)
        val hi = maxOf(l1, l2)
        val lo = minOf(l1, l2)
        return (hi + 0.05) / (lo + 0.05)
    }

    fun ensureContrast(
        color: Color,
        reference: Color,
        minRatio: Double = 4.6,
        darken: Boolean = relativeLuminance(reference) > 0.5,
    ): Color {
        if (contrastRatio(color, reference) >= minRatio) return color
        var current = color
        for (step in 0 until 24) {
            current = if (darken) {
                Color(
                    red = (current.red * 0.92f).coerceIn(0f, 1f),
                    green = (current.green * 0.92f).coerceIn(0f, 1f),
                    blue = (current.blue * 0.92f).coerceIn(0f, 1f),
                    alpha = 1f,
                )
            } else {
                Color(
                    red = (current.red + (1f - current.red) * 0.12f).coerceIn(0f, 1f),
                    green = (current.green + (1f - current.green) * 0.12f).coerceIn(0f, 1f),
                    blue = (current.blue + (1f - current.blue) * 0.12f).coerceIn(0f, 1f),
                    alpha = 1f,
                )
            }
            if (contrastRatio(current, reference) >= minRatio) return current
        }
        return current
    }
}
