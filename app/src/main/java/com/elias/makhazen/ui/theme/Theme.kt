package com.elias.makhazen.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.elias.makhazen.domain.model.ThemePalette

val MakhazenShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp)
)

@Composable
fun MakhazenTheme(
    palette: ThemePalette = ThemePalette.WARM_BROWN,
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    val primary = Color(palette.primaryHex)
    val secondary = Color(palette.secondaryHex)
    val tertiary = Color(palette.tertiaryHex)

    val colorScheme = if (darkTheme) {
        darkColorScheme(
            primary = primary.copy(alpha = 0.85f).compositeOver(Color(0xFFFFD8B8)),
            onPrimary = Color(0xFF281200),
            primaryContainer = primary.copy(alpha = 0.38f),
            onPrimaryContainer = Color(0xFFFFE5CC),
            secondary = secondary.copy(alpha = 0.75f).compositeOver(Color(0xFFCDE9DA)),
            onSecondary = Color(0xFF0A281A),
            tertiary = tertiary,
            background = DarkWarmBackground,
            onBackground = DarkWarmTextPrimary,
            surface = DarkWarmSurface,
            onSurface = DarkWarmTextPrimary,
            surfaceVariant = DarkWarmSurfaceVariant,
            onSurfaceVariant = Color(0xFFD1C3B8),
            error = Color(0xFFF2B8B5)
        )
    } else {
        lightColorScheme(
            primary = primary,
            onPrimary = Color.White,
            primaryContainer = primary.copy(alpha = 0.14f).compositeOver(Color.White),
            onPrimaryContainer = primary,
            secondary = secondary,
            onSecondary = Color.White,
            secondaryContainer = secondary.copy(alpha = 0.14f).compositeOver(Color.White),
            onSecondaryContainer = secondary,
            tertiary = tertiary,
            background = WarmCreamBackground,
            onBackground = WarmTextPrimary,
            surface = WarmCreamSurface,
            onSurface = WarmTextPrimary,
            surfaceVariant = WarmCreamSurfaceVariant,
            onSurfaceVariant = WarmTextSecondary,
            error = StatusError,
            onError = Color.White
        )
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = MakhazenTypography,
        shapes = MakhazenShapes,
        content = content
    )
}

private fun Color.compositeOver(background: Color): Color {
    val a = this.alpha
    return Color(
        red = this.red * a + background.red * (1f - a),
        green = this.green * a + background.green * (1f - a),
        blue = this.blue * a + background.blue * (1f - a),
        alpha = 1f
    )
}
