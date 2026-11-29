package com.pagpa.escolar.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.pagpa.escolar.data.network.ApiResult
import com.pagpa.escolar.data.network.apiCall
import com.pagpa.escolar.data.remote.InternshipCheckInRequest
import com.pagpa.escolar.data.remote.InternshipDto
import com.pagpa.escolar.ui.components.PagpaPrimaryButton
import com.pagpa.escolar.ui.components.PagpaStatusPill
import com.pagpa.escolar.ui.components.PagpaTopBar
import com.pagpa.escolar.ui.components.rememberContainer
import com.pagpa.escolar.ui.theme.PagpaTheme
import kotlinx.coroutines.launch

/**
 * Practicante SSU (§1.3): registro de ingreso con el tutor asignado y el historial de horas.
 * Requiere conexión: el contrato no define cola offline para `/attendance/internships/check-in`.
 */
@Composable
fun InternshipRoute(onBack: () -> Unit) {
    val container = rememberContainer()
    val scope = rememberCoroutineScope()
    val spacing = PagpaTheme.spacing
    var registros by remember { mutableStateOf<List<InternshipDto>>(emptyList()) }
    var mensaje by remember { mutableStateOf<String?>(null) }
    var cargando by remember { mutableStateOf(false) }

    suspend fun cargar() {
        when (val r = apiCall { container.internshipApi.internships() }) {
            is ApiResult.Ok -> registros = r.value.sortedByDescending { it.fecha }
            is ApiResult.Fail -> mensaje = r.failure.userMessage
        }
    }
    LaunchedEffect(Unit) { cargar() }

    val tutor = registros.firstOrNull { it.tutorDocenteId != null }
    val hoy = container.clock.today()
    val yaIngreso = registros.any { it.fecha == hoy }

    Scaffold(topBar = { PagpaTopBar(title = "Prácticas SSU", onBack = onBack) }) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(horizontal = spacing.screen, vertical = spacing.md),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            item {
                Text(
                    "Horas acumuladas: ${"%.1f".format(registros.sumOf { it.horasComputadas })}",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            item {
                PagpaPrimaryButton(
                    text = if (yaIngreso) "Ingreso de hoy registrado" else "Registrar ingreso",
                    enabled = tutor != null && !yaIngreso,
                    loading = cargando,
                    onClick = {
                        val t = tutor?.tutorDocenteId ?: return@PagpaPrimaryButton
                        cargando = true
                        scope.launch {
                            mensaje = when (val r = apiCall {
                                container.internshipApi.internshipCheckIn(InternshipCheckInRequest(t, container.clock.hourNow(), fecha = hoy))
                            }) {
                                is ApiResult.Ok -> "Ingreso registrado. Tu tutor lo validará."
                                is ApiResult.Fail -> r.failure.userMessage
                            }
                            cargar()
                            cargando = false
                        }
                    },
                )
                if (tutor == null) {
                    Text(
                        "Aún no tienes un tutor asignado en tus registros. Coordinación debe asignarlo desde el sistema web.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            mensaje?.let { item { Text(it, style = MaterialTheme.typography.bodyMedium) } }
            items(registros, key = { it.id }) { r ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(spacing.md), horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                        Column(Modifier.weight(1f)) {
                            Text(r.fecha, style = MaterialTheme.typography.titleSmall)
                            Text(
                                listOfNotNull(r.horaIngreso?.take(5), r.horaSalida?.take(5)).joinToString(" – ") +
                                    " · ${"%.1f".format(r.horasComputadas)} h",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            listOfNotNull(r.tutorNombres, r.tutorApellido).joinToString(" ").ifBlank { null }?.let {
                                Text("Tutor: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        val color = when (r.estadoValidacion) {
                            "VALIDADO", "APROBADO" -> PagpaTheme.colors.success
                            "RECHAZADO" -> MaterialTheme.colorScheme.error
                            else -> PagpaTheme.colors.gold
                        }
                        PagpaStatusPill(r.estadoValidacion.lowercase().replaceFirstChar { it.uppercase() }, color)
                    }
                }
            }
        }
    }
}
