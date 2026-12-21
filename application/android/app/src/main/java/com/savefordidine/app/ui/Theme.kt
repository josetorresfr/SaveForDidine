package com.savefordidine.app.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.savefordidine.app.R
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
    val font: Int,
) {
    TURQUOISE(
        Color(0xFFEAF7F6), Color(0xFF12343B), Color(0xFF48656B), Color(0xFFC3DCDC), Color(0xFF0C5C6B),
        Color(0xFFE4F6F5), Color(0xFFB8324F), Color(0xFFF5C542), Color(0xFF12343B), Color(0xFFA3262A), 9.dp, 12.dp, R.font.figtree,
    ),
    GARDEN(
        Color(0xFFF3F6EE), Color(0xFF1F3628), Color(0xFF52665A), Color(0xFFCDDAC6), Color(0xFFF3F6EE),
        Color(0xFF23402F), Color(0xFFB23A5A), Color(0xFFDCE9D3), Color(0xFF1F3628), Color(0xFFA3262A), 22.dp, 8.dp, R.font.nunito_sans,
    ),
    ALBUM(
        Color(0xFFF0B9C3), Color(0xFF1D2B53), Color(0xFF3F4A70), Color(0xFFD98D9C), Color(0xFFF0B9C3),
        Color(0xFF1D2B53), Color(0xFF1D2B53), Color(0xFF1D2B53), Color(0xFFFFFFFF), Color(0xFF8A1526), 6.dp, 3.dp, R.font.outfit,
    ),
    ;

    /** The words of the brand colour: white, except on a light one. */
    val brandInk get() = if (brand.luminance() > 0.4f) ink else Color.White

    val title get() = when (this) {
        TURQUOISE -> R.string.theme_turquoise
        GARDEN -> R.string.theme_garden
        ALBUM -> R.string.theme_album
    }

    val hint get() = when (this) {
        TURQUOISE -> R.string.theme_turquoise_hint
        GARDEN -> R.string.theme_garden_hint
        ALBUM -> R.string.theme_album_hint
    }

    /** As the server knows it. */
    val id = name.lowercase()

    companion object {
        fun of(id: String?) = entries.find { it.id == id } ?: TURQUOISE
    }
}

val LocalLook = staticCompositionLocalOf { Look.TURQUOISE }

/** One family for everything, at the weights of DESIGN.md. Variable fonts: one file for all weights. */
@OptIn(ExperimentalTextApi::class)
private fun Look.family() = FontFamily(
    listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold).map {
        Font(font, it, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight)))
    },
)

/** Sizes 24, 20, 16 and 14, as on the website. */
private fun typography(family: FontFamily): Typography {
    val base = Typography()
    fun TextStyle.as_(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) =
        copy(fontFamily = family, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = 0.sp)
    return Typography(
        headlineMedium = base.headlineMedium.as_(24, 32, FontWeight.SemiBold),
        headlineSmall = base.headlineSmall.as_(24, 32, FontWeight.SemiBold),
        titleLarge = base.titleLarge.as_(20, 28, FontWeight.SemiBold),
        titleMedium = base.titleMedium.as_(16, 22, FontWeight.SemiBold),
        titleSmall = base.titleSmall.as_(14, 20, FontWeight.SemiBold),
        bodyLarge = base.bodyLarge.as_(16, 24),
        bodyMedium = base.bodyMedium.as_(14, 20),
        bodySmall = base.bodySmall.as_(14, 20),
        labelLarge = base.labelLarge.as_(16, 22, FontWeight.Medium),
        labelMedium = base.labelMedium.as_(14, 20, FontWeight.Medium),
        labelSmall = base.labelSmall.as_(14, 20, FontWeight.Medium),
    )
}

@Composable
fun AppTheme(look: Look = Look.TURQUOISE, content: @Composable () -> Unit) {
    val colors = lightColorScheme(
        primary = look.brand,
        onPrimary = look.brandInk,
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
    val type = remember(look) { typography(look.family()) }
    CompositionLocalProvider(LocalLook provides look) {
        MaterialTheme(colors, shapes = shapes, typography = type, content = content)
    }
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
