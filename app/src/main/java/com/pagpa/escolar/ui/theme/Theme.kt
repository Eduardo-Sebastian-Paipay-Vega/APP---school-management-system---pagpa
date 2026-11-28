package com.pagpa.escolar.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

private val LightColors = lightColorScheme(
    primary = Azul900,
    secondary = Azul700,
    tertiary = Ambar400,
)

private val DarkColors = darkColorScheme(
    primary = Azul200,
    secondary = Azul200,
    tertiary = Ambar200,
)

@Composable
fun PagpaTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    // Colores dinámicos (Material You) desactivados para mantener la identidad de marca.
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColors
        else -> LightColors
    }

    MaterialTheme(colorScheme = colorScheme, typography = Typography(), content = content)
}
