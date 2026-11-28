package com.pagpa.escolar.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.pagpa.escolar.R

/*
 * Tipografía institucional, igual que el sistema web (app/layout.tsx):
 *  - Inter  → texto (`--font-sans`)
 *  - Outfit → títulos (`--font-heading`)
 * Ambas son fuentes variables incluidas en res/font (licencia OFL, ver docs/licenses).
 */

@OptIn(ExperimentalTextApi::class)
private fun variableFamily(resId: Int, vararg weights: FontWeight) = FontFamily(
    weights.map { w ->
        Font(
            resId = resId,
            weight = w,
            variationSettings = FontVariation.Settings(FontVariation.weight(w.weight)),
        )
    }
)

private val Weights = arrayOf(
    FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold,
)

/** Inter: cuerpo de texto, etiquetas, campos y botones. */
val InterFamily: FontFamily = variableFamily(R.font.inter_variable, *Weights)

/** Outfit: títulos y cifras destacadas. */
val OutfitFamily: FontFamily = variableFamily(R.font.outfit_variable, *Weights)

private fun heading(size: Int, line: Int, weight: FontWeight = FontWeight.SemiBold) =
    TextStyle(fontFamily = OutfitFamily, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp)

private fun body(size: Int, line: Int, weight: FontWeight = FontWeight.Normal, tracking: Double = 0.0) =
    TextStyle(
        fontFamily = InterFamily,
        fontWeight = weight,
        fontSize = size.sp,
        lineHeight = line.sp,
        letterSpacing = tracking.sp,
    )

internal val PagpaTypography = Typography(
    displayLarge = heading(48, 56, FontWeight.Bold),
    displayMedium = heading(40, 48, FontWeight.Bold),
    displaySmall = heading(34, 42, FontWeight.Bold),
    headlineLarge = heading(30, 38),
    headlineMedium = heading(26, 34),
    headlineSmall = heading(22, 30),
    titleLarge = heading(20, 28),
    titleMedium = body(16, 24, FontWeight.SemiBold),
    titleSmall = body(14, 20, FontWeight.SemiBold),
    bodyLarge = body(16, 24),
    bodyMedium = body(14, 20),
    bodySmall = body(12, 16),
    labelLarge = body(14, 20, FontWeight.SemiBold, 0.1),
    labelMedium = body(12, 16, FontWeight.Medium, 0.4),
    labelSmall = body(11, 16, FontWeight.Medium, 0.5),
)
