package com.pagpa.escolar.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/*
 * Radios del sistema web: `--radius: 0.75rem` (12dp) como radio base.
 * Botones con forma de píldora (9999px en el web).
 */
internal val PagpaShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),    // chips, inputs pequeños
    medium = RoundedCornerShape(12.dp),  // --radius: tarjetas, campos de texto
    large = RoundedCornerShape(14.dp),   // tarjetas destacadas
    extraLarge = RoundedCornerShape(24.dp), // hojas inferiores, diálogos
)

/** Forma de píldora para botones (border-radius: 9999px en el web). */
val PillShape = RoundedCornerShape(percent = 50)
