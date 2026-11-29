package com.pagpa.escolar.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import com.pagpa.escolar.data.local.CachedSection
import com.pagpa.escolar.ui.theme.PagpaTheme

/**
 * Filtros en cascada Nivel → Grado → Sección (§4.1). Solo muestra las secciones que el servidor entregó
 * para el rol (un docente ve únicamente su carga). Si queda una sola opción, se elige sola.
 */
@Composable
fun SectionPicker(
    sections: List<CachedSection>,
    selected: CachedSection?,
    onSelect: (CachedSection?) -> Unit,
    modifier: Modifier = Modifier,
    nivel: String?,
    onNivel: (String?) -> Unit,
    grado: Int?,
    onGrado: (Int?) -> Unit,
) {
    val niveles = sections.map { it.nivel }.distinct().sortedBy(::ordenNivel)
    val grados = sections.filter { it.nivel == nivel }.map { it.grado }.distinct().sorted()
    val secciones = sections.filter { it.nivel == nivel && it.grado == grado }.sortedBy { it.seccion }

    LaunchedEffect(niveles) { if (nivel == null && niveles.size == 1) onNivel(niveles.first()) }
    LaunchedEffect(nivel, grados) { if (nivel != null && grado == null && grados.size == 1) onGrado(grados.first()) }
    LaunchedEffect(grado, secciones) { if (grado != null && selected == null && secciones.size == 1) onSelect(secciones.first()) }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(PagpaTheme.spacing.xs)) {
        if (sections.isEmpty()) {
            Text(
                "No hay secciones descargadas. Conéctate y pulsa \"Sincronizar ahora\".",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        PagpaChipRow(niveles, nivel, ::nivelLegible, { onNivel(it); onGrado(null); onSelect(null) })
        if (nivel != null) PagpaChipRow(grados, grado, { gradoLegible(nivel, it) }, { onGrado(it); onSelect(null) })
        if (grado != null) PagpaChipRow(secciones, selected, { "Sección ${it.seccion}" }, { onSelect(it) })
    }
}

fun nivelLegible(nivel: String) = nivel.lowercase().replaceFirstChar { it.uppercase() }

fun gradoLegible(nivel: String, grado: Int) = if (nivel.uppercase() == "INICIAL") "$grado años" else "$grado°"

private fun ordenNivel(nivel: String) = when (nivel.uppercase()) {
    "INICIAL" -> 0
    "PRIMARIA" -> 1
    "SECUNDARIA" -> 2
    else -> 3
}
