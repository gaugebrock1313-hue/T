package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private val KindredDarkColorScheme = darkColorScheme(
    primary = CoralRoseDark,
    onPrimary = DeepPlum,
    primaryContainer = Color(0xFF5A182B),
    onPrimaryContainer = Color(0xFFFFD9DF),
    secondary = VerifiedEmerald,
    onSecondary = DeepPlum,
    secondaryContainer = Color(0xFF103F3B),
    onSecondaryContainer = VerifiedEmeraldLight,
    tertiary = ChampagneGold,
    onTertiary = DeepPlum,
    background = DeepPlum,
    onBackground = InkOnDark,
    surface = PlumSurface,
    onSurface = InkOnDark,
    surfaceVariant = PlumContainer,
    onSurfaceVariant = InkMutedOnDark,
    outline = OutlineDark,
    error = ErrorCrimsonDark
)

private val KindredLightColorScheme = lightColorScheme(
    primary = CoralRose,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE5EB),
    onPrimaryContainer = Color(0xFF590D22),
    secondary = VerifiedEmerald,
    onSecondary = Color.White,
    secondaryContainer = VerifiedEmeraldLight,
    onSecondaryContainer = Color(0xFF073B36),
    tertiary = ChampagneGold,
    onTertiary = DeepPlum,
    background = WarmIvory,
    onBackground = InkPrimary,
    surface = WarmCard,
    onSurface = InkPrimary,
    surfaceVariant = WarmSand,
    onSurfaceVariant = InkSecondary,
    outline = OutlineWarm,
    error = ErrorCrimson
)

val KindredShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun KindredTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> KindredDarkColorScheme
        else -> KindredLightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = KindredTypography,
        shapes = KindredShapes,
        content = content
    )
}
