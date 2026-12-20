package com.savefordidine.app.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

/** The three themes of DESIGN.md, with the same values as web/src/index.css. */
enum class Look(
    val page: Color,
    val ink: Color,
    val muted: Color,
    val line: Color,
    val bar: Color,
    val barInk: Color,
    val brand: Color,
    val select: Color,
    val selectInk: Color,
    val danger: Color,
    val control: Dp,
    val card: Dp,
) {
    TURQUOISE(
        Color(0xFFEAF7F6), Color(0xFF12343B), Color(0xFF48656B), Color(0xFFC3DCDC), Color(0xFF0C5C6B),
        Color(0xFFE4F6F5), Color(0xFFB8324F), Color(0xFFF5C542), Color(0xFF12343B), Color(0xFFA3262A), 9.dp, 12.dp,
    ),
    GARDEN(
        Color(0xFFF3F6EE), Color(0xFF1F3628), Color(0xFF52665A), Color(0xFFCDDAC6), Color(0xFFF3F6EE),
        Color(0xFF23402F), Color(0xFFB23A5A), Color(0xFFDCE9D3), Color(0xFF1F3628), Color(0xFFA3262A), 22.dp, 8.dp,
    ),
    ALBUM(
        Color(0xFFF0B9C3), Color(0xFF1D2B53), Color(0xFF3F4A70), Color(0xFFD98D9C), Color(0xFFF0B9C3),
        Color(0xFF1D2B53), Color(0xFF1D2B53), Color(0xFF1D2B53), Color(0xFFFFFFFF), Color(0xFF8A1526), 6.dp, 3.dp,
    ),
    ;

    /** As the server knows it. */
    val id = name.lowercase()

    companion object {
        fun of(id: String?) = entries.find { it.id == id } ?: TURQUOISE
    }
}

val LocalLook = staticCompositionLocalOf { Look.TURQUOISE }

@Composable
fun AppTheme(look: Look = Look.TURQUOISE, content: @Composable () -> Unit) {
    val colors = lightColorScheme(
        primary = look.brand,
        onPrimary = Color.White,
        primaryContainer = look.select,
        onPrimaryContainer = look.selectInk,
        secondary = look.ink,
        onSecondary = Color.White,
        secondaryContainer = look.select,
        onSecondaryContainer = look.selectInk,
        background = look.page,
        onBackground = look.ink,
        surface = look.page,
        onSurface = look.ink,
        surfaceVariant = Color.White,
        onSurfaceVariant = look.muted,
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color.White,
        surfaceContainer = Color.White,
        surfaceContainerHigh = Color.White,
        surfaceContainerHighest = Color.White,
        inverseSurface = look.ink,
        inverseOnSurface = Color.White,
        inversePrimary = look.select,
        outline = look.muted,
        outlineVariant = look.line,
        error = look.danger,
    )
    val shapes = Shapes(
        extraSmall = RoundedCornerShape(look.control),
        small = RoundedCornerShape(look.control),
        medium = RoundedCornerShape(look.card),
        large = RoundedCornerShape(look.card),
    )
    CompositionLocalProvider(LocalLook provides look) { MaterialTheme(colors, shapes = shapes, content = content) }
}

/** The clock and the battery of Android stay readable on this colour, at the top of the screen. */
@Composable
fun StatusIcons(behind: Color) {
    val window = LocalActivity.current?.window ?: return
    val view = LocalView.current
    DisposableEffect(window, behind) {
        val bars = WindowCompat.getInsetsController(window, view)
        val before = bars.isAppearanceLightStatusBars
        bars.isAppearanceLightStatusBars = behind.luminance() > 0.4f
        onDispose { bars.isAppearanceLightStatusBars = before }
    }
}
