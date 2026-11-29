package com.pagpa.escolar.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Escala de espaciado en múltiplos de 4dp (equivale a la escala de Tailwind: 1 = 4px).
 * Uso: `PagpaTheme.spacing.lg`. No usar valores sueltos de dp para márgenes y separaciones.
 */
@Immutable
data class PagpaSpacing(
    val xxs: Dp = 2.dp,
    val xs: Dp = 4.dp,
    val sm: Dp = 8.dp,
    val md: Dp = 12.dp,
    val lg: Dp = 16.dp,
    val xl: Dp = 24.dp,
    val xxl: Dp = 32.dp,
    val xxxl: Dp = 48.dp,
    /** Margen lateral estándar de pantalla. */
    val screen: Dp = 20.dp,
)

/** Tamaños estándar de componentes. */
@Immutable
data class PagpaSizes(
    val buttonHeight: Dp = 52.dp,
    /** Área táctil mínima (accesibilidad). */
    val touchTarget: Dp = 48.dp,
    /** Contenedor del escudo institucional. */
    val logo: Dp = 76.dp,
    val iconSm: Dp = 20.dp,
    val iconMd: Dp = 24.dp,
    val iconLg: Dp = 32.dp,
    val iconXl: Dp = 56.dp,
    val avatar: Dp = 56.dp,
    /** Alto del área de la verificación Turnstile (el desafío interactivo puede crecer). */
    val challenge: Dp = 320.dp,
    /** Tecla del teclado de PIN (cómoda para el pulgar). */
    val pinKey: Dp = 72.dp,
    /** Punto indicador de cada dígito del PIN. */
    val pinDot: Dp = 14.dp,
    /** Visor de la cámara del escáner QR. */
    val scanner: Dp = 280.dp,
)

internal val LocalPagpaSpacing = staticCompositionLocalOf { PagpaSpacing() }
internal val LocalPagpaSizes = staticCompositionLocalOf { PagpaSizes() }
