package com.dmgallery.campfire.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val CampfireDarkColorScheme = darkColorScheme(
    primary = RedPrimary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF3b1111),
    onPrimaryContainer = Color(0xFFFFDAD6),
    secondary = Silver,
    onSecondary = DarkGray,
    secondaryContainer = SurfaceVariantDark,
    onSecondaryContainer = TextLight,
    tertiary = RedAccent,
    background = DarkGray,
    onBackground = TextLight,
    surface = SurfaceDark,
    onSurface = TextLight,
    surfaceVariant = SurfaceVariantDark,
    onSurfaceVariant = SilverLight,
    outline = SilverDark
)

@Composable
fun CampfireTheme(
    darkTheme: Boolean = true,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = CampfireDarkColorScheme,
        typography = Typography,
        content = content
    )
}
