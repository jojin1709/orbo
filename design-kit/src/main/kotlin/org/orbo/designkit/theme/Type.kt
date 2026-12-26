package org.orbo.designkit.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import org.orbo.designkit.R

// Manrope variable font, bundled in design-kit res/font/manrope_variable.ttf.
// OFL licence: design-kit res/raw/manrope_ofl.txt (Copyright 2018 The Manrope Project Authors).
// Variable fonts need API 26+ (our minSdk is 26). Each weight is a separate
// Font entry pinning the 'wght' axis via variationSettings.
@OptIn(ExperimentalTextApi::class)
val ManropeFontFamily: FontFamily =
    FontFamily(
        Font(
            R.font.manrope_variable,
            FontWeight.Normal,
            variationSettings = FontVariation.Settings(FontVariation.weight(400)),
        ),
        Font(
            R.font.manrope_variable,
            FontWeight.Medium,
            variationSettings = FontVariation.Settings(FontVariation.weight(500)),
        ),
        Font(
            R.font.manrope_variable,
            FontWeight.SemiBold,
            variationSettings = FontVariation.Settings(FontVariation.weight(600)),
        ),
        Font(
            R.font.manrope_variable,
            FontWeight.Bold,
            variationSettings = FontVariation.Settings(FontVariation.weight(700)),
        ),
        Font(
            R.font.manrope_variable,
            FontWeight.ExtraBold,
            variationSettings = FontVariation.Settings(FontVariation.weight(800)),
        ),
    )

private fun manrope(
    weight: FontWeight,
    size: Int,
    lineHeight: Int,
    letterSpacing: Float = 0f,
) =
    TextStyle(
        fontFamily = ManropeFontFamily,
        fontWeight = weight,
        fontSize = size.sp,
        lineHeight = lineHeight.sp,
        letterSpacing = letterSpacing.sp,
    )

val Typography =
    Typography(
        displayLarge = manrope(FontWeight.ExtraBold, 57, 64),
        displayMedium = manrope(FontWeight.ExtraBold, 45, 52),
        displaySmall = manrope(FontWeight.Bold, 36, 44),
        headlineLarge = manrope(FontWeight.ExtraBold, 32, 40),
        headlineMedium = manrope(FontWeight.Bold, 28, 36),
        headlineSmall = manrope(FontWeight.Bold, 24, 32),
        titleLarge = manrope(FontWeight.Bold, 22, 28),
        titleMedium = manrope(FontWeight.SemiBold, 16, 24, 0.15f),
        titleSmall = manrope(FontWeight.SemiBold, 14, 20, 0.1f),
        bodyLarge = manrope(FontWeight.Normal, 16, 24, 0.5f),
        bodyMedium = manrope(FontWeight.Normal, 14, 20, 0.25f),
        bodySmall = manrope(FontWeight.Normal, 12, 16, 0.4f),
        labelLarge = manrope(FontWeight.SemiBold, 14, 20, 0.1f),
        labelMedium = manrope(FontWeight.SemiBold, 12, 16, 0.5f),
        labelSmall = manrope(FontWeight.SemiBold, 11, 16, 0.5f),
    )
