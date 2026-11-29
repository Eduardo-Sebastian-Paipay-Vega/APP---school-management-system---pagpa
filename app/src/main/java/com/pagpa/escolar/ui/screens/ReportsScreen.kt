package com.pagpa.escolar.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.pagpa.escolar.data.reports.GeneratedReport
import com.pagpa.escolar.data.reports.ReportFilters
import com.pagpa.escolar.data.reports.ReportFormat
import com.pagpa.escolar.data.reports.ReportType
import com.pagpa.escolar.ui.components.PagpaChipRow
import com.pagpa.escolar.ui.components.PagpaPrimaryButton
import com.pagpa.escolar.ui.components.PagpaSecondaryButton
import com.pagpa.escolar.ui.components.PagpaTopBar
import com.pagpa.escolar.ui.components.SectionPicker
import com.pagpa.escolar.ui.components.rememberContainer
import com.pagpa.escolar.ui.theme.PagpaTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** Reportes institucionales (§6.2) en .xlsx o .csv: "Guardar en dispositivo" y "Compartir". */
@Composable
fun ReportsRoute(onBack: () -> Unit, puedeAuditoria: Boolean, puedePuerta: Boolean) {
    val container = rememberContainer()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val spacing = PagpaTheme.spacing
    val tenant = container.session.currentUser?.tenantId
    val hoy = remember { container.clock.today() }

    val tipos = ReportType.entries.filter {
        when (it) {
            ReportType.AUDIT -> puedeAuditoria
            ReportType.GATE_FLOW -> puedePuerta
            ReportType.ATTENDANCE -> true
        }
    }
    var tipo by rememberSaveable { mutableStateOf(tipos.first()) }
    var formato by rememberSaveable { mutableStateOf(ReportFormat.XLSX) }
    var fecha by rememberSaveable { mutableStateOf(hoy) }
    var nivel by rememberSaveable { mutableStateOf<String?>(null) }
    var grado by rememberSaveable { mutableStateOf<Int?>(null) }
    var seccionId by rememberSaveable { mutableStateOf<String?>(null) }
    var generando by remember { mutableStateOf(false) }
    var reporte by remember { mutableStateOf<GeneratedReport?>(null) }
    var mensaje by remember { mutableStateOf<String?>(null) }

    val sections by remember(tenant) { tenant?.let(container.academicAttendance::sections) ?: flowOf(emptyList()) }
        .collectAsState(emptyList())

    Scaffold(topBar = { PagpaTopBar(title = "Reportes", onBack = onBack) }) { padding ->
        Column(
            verticalArrangement = Arrangement.spacedBy(spacing.md),
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = spacing.screen, vertical = spacing.md),
        ) {
            Text("Tipo de reporte", style = MaterialTheme.typography.titleSmall)
            PagpaChipRow(tipos, tipo, { it.titulo }, { tipo = it; reporte = null })
            Text("Formato", style = MaterialTheme.typography.titleSmall)
            PagpaChipRow(ReportFormat.entries, formato, { if (it == ReportFormat.XLSX) "Excel (.xlsx)" else "CSV (.csv)" }, { formato = it; reporte = null })
            Text("Fecha", style = MaterialTheme.typography.titleSmall)
            val opcionesFecha = (0L..6L).map { LocalDate.parse(hoy).minusDays(it).toString() }
            PagpaChipRow(opcionesFecha, fecha, { if (it == hoy) "Hoy" else it.substring(5) }, { fecha = it; reporte = null })
            if (tipo == ReportType.ATTENDANCE) {
                Text("Sección", style = MaterialTheme.typography.titleSmall)
                SectionPicker(
                    sections = sections, selected = sections.firstOrNull { it.id == seccionId },
                    onSelect = { seccionId = it?.id; reporte = null },
                    nivel = nivel, onNivel = { nivel = it }, grado = grado, onGrado = { grado = it },
                )
            }
            PagpaPrimaryButton(
                text = "Generar reporte",
                loading = generando,
                enabled = tipo != ReportType.ATTENDANCE || seccionId != null,
                onClick = {
                    generando = true; mensaje = null
                    scope.launch {
                        container.reports.generate(tipo, formato, ReportFilters(fecha, seccionId))
                            .onSuccess { reporte = it }
                            .onFailure { mensaje = it.message ?: "No se pudo generar el reporte." }
                        generando = false
                    }
                },
            )
            reporte?.let { r ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    shape = MaterialTheme.shapes.large,
                ) {
                    Column(Modifier.padding(spacing.md), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                        Text(r.filename, style = MaterialTheme.typography.titleSmall)
                        Text("${r.rows} filas", style = MaterialTheme.typography.bodySmall)
                        PagpaPrimaryButton(text = "Guardar en dispositivo", onClick = {
                            scope.launch {
                                val res = withContext(Dispatchers.IO) { container.reportExporter.saveToDevice(r) }
                                mensaje = res.fold({ "Guardado en: $it" }, { "No se pudo guardar: ${it.message}" })
                            }
                        })
                        PagpaSecondaryButton(text = "Compartir", onClick = {
                            context.startActivity(container.reportExporter.shareIntent(r))
                        })
                    }
                }
            }
            mensaje?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}
