package org.orbo.designkit.theme

import androidx.compose.ui.graphics.Color

// Orbo brand tokens (see .opencode/skills/orbo-design/SKILL.md).
val OrboOffWhite = Color(0xFFF5F3EE)
val OrboBlack = Color(0xFF000000)
val OrboCoral = Color(0xFFFF6B57)

// Derived neutrals for card/surface fills, sampled from the design mockups
// (warm light-grey cards on off-white; dark-grey cards on black). These are
// surface tints only — the three brand colors above are unchanged.
val OrboLightCard = Color(0xFFECE8E1)
val OrboLightSurfaceHigh = Color(0xFFE7E1D8)
val OrboLightSurfaceHighest = Color(0xFFE1DAD0)
val OrboLightSurfaceDim = Color(0xFFE3DDD3)
val OrboDarkCard = Color(0xFF262626)
val OrboDarkSurfaceHigh = Color(0xFF2F2F2F)
val OrboDarkSurfaceHighest = Color(0xFF383838)
val OrboDarkSurfaceLow = Color(0xFF171717)
val OrboDarkSurfaceDim = Color(0xFF1A1A1A)
val OrboDarkSurfaceBright = Color(0xFF2E2E2E)

// Soft coral tints derived from OrboCoral (#FF6B57 mixed into the theme
// background) used only for large background circles - never for text.
val OrboLightCoralTint = Color(0xFFFBE2DD)
val OrboDarkCoralTint = Color(0xFF2B1815)

// Muted text / outlines derived from the foreground tokens.
val OrboOnSurfaceVariantLight = OrboBlack.copy(alpha = 0.62f)
val OrboOutlineLight = OrboBlack.copy(alpha = 0.35f)
val OrboOutlineVariantLight = OrboBlack.copy(alpha = 0.18f)
val OrboOnSurfaceVariantDark = OrboOffWhite.copy(alpha = 0.65f)
val OrboOutlineDark = OrboOffWhite.copy(alpha = 0.40f)
val OrboOutlineVariantDark = OrboOffWhite.copy(alpha = 0.22f)

// Functional error colors (Material defaults; not brand colors).
val OrboErrorLight = Color(0xFFBA1A1A)
val OrboOnErrorLight = Color(0xFFFFFFFF)
val OrboErrorContainerLight = Color(0xFFFFDAD6)
val OrboOnErrorContainerLight = Color(0xFF410002)
val OrboErrorDark = Color(0xFFFFB4AB)
val OrboOnErrorDark = Color(0xFF690005)
val OrboErrorContainerDark = Color(0xFF93000A)
val OrboOnErrorContainerDark = Color(0xFFFFDAD6)
