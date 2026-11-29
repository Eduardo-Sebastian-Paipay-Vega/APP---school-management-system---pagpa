package com.pagpa.escolar.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.pagpa.escolar.ui.components.PagpaChipRow
import com.pagpa.escolar.ui.components.PagpaModuleCard
import com.pagpa.escolar.ui.components.SyncStatusBar
import com.pagpa.escolar.ui.components.PagpaTextLink
import com.pagpa.escolar.ui.components.PagpaTopBar
import com.pagpa.escolar.ui.theme.PagpaTheme

@Composable
fun HomeScreen(
    modules: List<SchoolModule>,
    onModuleClick: (SchoolModule) -> Unit,
    onLogout: () -> Unit,
    /** Roles del usuario; con más de uno se muestra el selector de rol activo (`X-Active-Role`). */
    roles: List<String> = emptyList(),
    onSelectRole: (String) -> Unit = {},
    /** Primer nombre del usuario para el saludo; `null` muestra "Bienvenido". */
    nombre: String? = null,
    /** Rol principal (p. ej. "SECRETARIA"), se muestra bajo el saludo. */
    rol: String? = null,
    /** `false`: se abrió con el PIN sin conexión. */
    enLinea: Boolean = true,
    onReintentarConexion: () -> Unit = {},
) {
    val spacing = PagpaTheme.spacing

    Scaffold(
        topBar = {
            PagpaTopBar(
                title = "Inicio",
                actions = {
                    IconButton(onClick = onLogout) {
                        Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = "Cerrar sesión")
                    }
                },
            )
        },
    ) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = PagpaTheme.sizes.avatar * 2.6f),
            contentPadding = PaddingValues(horizontal = spacing.screen, vertical = spacing.xl),
            horizontalArrangement = Arrangement.spacedBy(spacing.md),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(spacing.xs),
                    modifier = Modifier.padding(bottom = spacing.sm),
                ) {
                    Text(
                        if (nombre.isNullOrBlank()) "Bienvenido" else "Hola, $nombre",
                        style = MaterialTheme.typography.headlineMedium,
                    )
                    Text(
                        listOfNotNull(rol?.let(::rolLegible), "Elige un módulo para comenzar").joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (roles.size > 1) {
                        PagpaChipRow(roles, rol, ::rolLegible, onSelectRole, modifier = Modifier.padding(top = spacing.sm))
                    }
                    if (!enLinea) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(top = spacing.sm),
                        ) {
                            Icon(Icons.Outlined.CloudOff, contentDescription = null, tint = PagpaTheme.colors.warning)
                            Text(
                                "Sin conexión: todo se guarda en el teléfono y se envía al volver la red.",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                            )
                            PagpaTextLink(text = "Reintentar", onClick = onReintentarConexion)
                        }
                    }
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) { SyncStatusBar() }
            if (modules.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        "Tu rol no tiene módulos disponibles en la app móvil. Usa el sistema web.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(modules) { module ->
                PagpaModuleCard(
                    title = module.title,
                    icon = module.icon,
                    onClick = { onModuleClick(module) },
                )
            }
        }
    }
}

/** "SECRETARIA" → "Secretaria", "DIRECTOR_ACADEMICO" → "Director academico". */
fun rolLegible(rol: String) = rol.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }

@Preview(showBackground = true)
@Composable
private fun HomePreview() {
    PagpaTheme { HomeScreen(modules = SchoolModule.entries, onModuleClick = {}, onLogout = {}, nombre = "Ana", rol = "SECRETARIA") }
}
