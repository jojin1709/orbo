package org.orbo.launcher.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

// Orbo design: fixed brand palette (no dynamic color), 8dp corners everywhere
// (no pill search bar/cards), coral for shapes/handles — never for body text
// on off-white. See .opencode/skills/orbo-design/SKILL.md.
private val OrboShapes =
    Shapes(
        extraSmall = RoundedCornerShape(8.dp),
        small = RoundedCornerShape(8.dp),
        medium = RoundedCornerShape(8.dp),
        large = RoundedCornerShape(8.dp),
        extraLarge = RoundedCornerShape(8.dp),
    )

private val LightColorScheme =
    lightColorScheme(
        primary = OrboCoral,
        onPrimary = OrboBlack,
        primaryContainer = OrboCoral,
        onPrimaryContainer = OrboBlack,
        secondary = OrboBlack,
        onSecondary = OrboOffWhite,
        secondaryContainer = OrboLightCard,
        onSecondaryContainer = OrboBlack,
        tertiary = OrboCoral,
        onTertiary = OrboBlack,
        tertiaryContainer = OrboLightCard,
        onTertiaryContainer = OrboBlack,
        error = OrboErrorLight,
        onError = OrboOnErrorLight,
        errorContainer = OrboErrorContainerLight,
        onErrorContainer = OrboOnErrorContainerLight,
        background = OrboOffWhite,
        onBackground = OrboBlack,
        surface = OrboOffWhite,
        onSurface = OrboBlack,
        surfaceVariant = OrboLightCard,
        onSurfaceVariant = OrboOnSurfaceVariantLight,
        outline = OrboOutlineLight,
        outlineVariant = OrboOutlineVariantLight,
        scrim = OrboBlack,
        inverseSurface = OrboBlack,
        inverseOnSurface = OrboOffWhite,
        inversePrimary = OrboCoral,
        surfaceDim = OrboLightSurfaceDim,
        surfaceBright = OrboOffWhite,
        surfaceContainerLowest = OrboOffWhite,
        surfaceContainerLow = OrboLightCard,
        surfaceContainer = OrboLightCard,
        surfaceContainerHigh = OrboLightSurfaceHigh,
        surfaceContainerHighest = OrboLightSurfaceHighest,
    )

private val DarkColorScheme =
    darkColorScheme(
        primary = OrboCoral,
        onPrimary = OrboBlack,
        primaryContainer = OrboCoral,
        onPrimaryContainer = OrboBlack,
        secondary = OrboOffWhite,
        onSecondary = OrboBlack,
        secondaryContainer = OrboDarkCard,
        onSecondaryContainer = OrboOffWhite,
        tertiary = OrboCoral,
        onTertiary = OrboBlack,
        tertiaryContainer = OrboDarkCard,
        onTertiaryContainer = OrboOffWhite,
        error = OrboErrorDark,
        onError = OrboOnErrorDark,
        errorContainer = OrboErrorContainerDark,
        onErrorContainer = OrboOnErrorContainerDark,
        background = OrboBlack,
        onBackground = OrboOffWhite,
        surface = OrboBlack,
        onSurface = OrboOffWhite,
        surfaceVariant = OrboDarkCard,
        onSurfaceVariant = OrboOnSurfaceVariantDark,
        outline = OrboOutlineDark,
        outlineVariant = OrboOutlineVariantDark,
        scrim = OrboBlack,
        inverseSurface = OrboOffWhite,
        inverseOnSurface = OrboBlack,
        inversePrimary = OrboCoral,
        surfaceDim = OrboDarkSurfaceDim,
        surfaceBright = OrboDarkSurfaceBright,
        surfaceContainerLowest = OrboBlack,
        surfaceContainerLow = OrboDarkSurfaceLow,
        surfaceContainer = OrboDarkCard,
        surfaceContainerHigh = OrboDarkSurfaceHigh,
        surfaceContainerHighest = OrboDarkSurfaceHighest,
    )

@Composable
fun OrboTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
        typography = Typography,
        shapes = OrboShapes,
        content = content,
    )
}
