package com.pagpa.escolar.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable

/**
 * Tema institucional de PAGPA. Toda pantalla debe estar envuelta en `PagpaTheme { }`.
 *
 * Fuentes de verdad, en este orden:
 *  1. `MaterialTheme.colorScheme / typography / shapes` → para componentes Material 3.
 *  2. `PagpaTheme.colors / spacing / sizes`             → tokens institucionales extra.
 *
 * Los colores dinámicos (Material You) están desactivados a propósito: la app siempre
 * muestra la identidad UNSCH, igual que el sistema web.
 */
@Composable
fun PagpaTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val pagpaColors = if (darkTheme) DarkPagpaColors else LightPagpaColors

    CompositionLocalProvider(
        LocalPagpaColors provides pagpaColors,
        LocalPagpaSpacing provides PagpaSpacing(),
        LocalPagpaSizes provides PagpaSizes(),
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = PagpaTypography,
            shapes = PagpaShapes,
            content = content,
        )
    }
}

/** Acceso a los tokens institucionales: `PagpaTheme.colors.gold`, `PagpaTheme.spacing.lg`… */
object PagpaTheme {
    val colors: PagpaColors
        @Composable @ReadOnlyComposable get() = LocalPagpaColors.current
    val spacing: PagpaSpacing
        @Composable @ReadOnlyComposable get() = LocalPagpaSpacing.current
    val sizes: PagpaSizes
        @Composable @ReadOnlyComposable get() = LocalPagpaSizes.current
}
