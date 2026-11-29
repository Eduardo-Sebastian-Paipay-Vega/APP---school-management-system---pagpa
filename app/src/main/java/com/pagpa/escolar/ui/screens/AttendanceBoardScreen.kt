package com.pagpa.escolar.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import com.pagpa.escolar.data.attendance.EstadoAlumno
import com.pagpa.escolar.data.attendance.EstadoAsistencia
import com.pagpa.escolar.data.attendance.MarkResult
import com.pagpa.escolar.data.local.AsistenciaAlumno
import com.pagpa.escolar.data.local.CachedSection
import com.pagpa.escolar.data.local.CachedStudent
import com.pagpa.escolar.ui.components.PagpaStatusPill
import com.pagpa.escolar.ui.components.PagpaTextField
import com.pagpa.escolar.ui.components.PagpaTopBar
import com.pagpa.escolar.ui.components.SectionPicker
import com.pagpa.escolar.ui.components.SyncStatusBar
import com.pagpa.escolar.ui.components.asistenciaColor
import com.pagpa.escolar.ui.components.estadoAlumnoColor
import com.pagpa.escolar.ui.components.rememberContainer
import com.pagpa.escolar.ui.theme.PagpaTheme
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * Asistencia académica (§4): fecha, Nivel → Grado → Sección, búsqueda por apellido o DNI y marcado rápido
 * de los 5 estados. Todo se guarda primero en el teléfono y se envía con la cola.
 */
@Composable
fun AttendanceBoardRoute(onBack: () -> Unit, puedeJustificar: Boolean, onOpenStudent: (String) -> Unit) {
    val container = rememberContainer()
    val scope = rememberCoroutineScope()
    val spacing = PagpaTheme.spacing
    val snackbar = remember { SnackbarHostState() }
    val tenant = container.session.currentUser?.tenantId
    val hoy = remember { container.clock.today() }

    var fecha by rememberSaveable { mutableStateOf(hoy) }
    var nivel by rememberSaveable { mutableStateOf<String?>(null) }
    var grado by rememberSaveable { mutableStateOf<Int?>(null) }
    var seccionId by rememberSaveable { mutableStateOf<String?>(null) }
    var busqueda by rememberSaveable { mutableStateOf("") }
    var justificar by remember { mutableStateOf<Pair<CachedStudent, String>?>(null) }

    val sections by remember(tenant) { tenant?.let(container.academicAttendance::sections) ?: flowOf(emptyList()) }
        .collectAsState(emptyList())
    val seccion = sections.firstOrNull { it.id == seccionId }
    val students by remember(tenant, seccionId) {
        if (tenant == null || seccionId == null) flowOf(emptyList()) else container.academicAttendance.students(tenant, seccionId)
    }.collectAsState(emptyList())
    val registros by remember(tenant, fecha) { tenant?.let { container.academicAttendance.attendance(it, fecha) } ?: flowOf(emptyList()) }
        .collectAsState(emptyList())
    val porMatricula = remember(registros) { registros.filter { it.matriculaId != null }.associateBy { it.matriculaId!! } }

    // Al elegir sección o fecha, traer del servidor lo más reciente (si hay red); lo local sigue visible.
    LaunchedEffect(seccionId, fecha) {
        if (container.connectivity.online.value) container.academicAttendance.refresh(seccionId, fecha)
    }

    val filtro = busqueda.trim()
    val visibles = students.filter {
        filtro.isEmpty() || it.nombreCompleto.contains(filtro, ignoreCase = true) ||
            (filtro.all(Char::isDigit) && it.documentoUltimos4?.let { d -> filtro.endsWith(d) || d.endsWith(filtro) } == true)
    }

    fun marcar(s: CachedStudent, estado: String, obs: String?) {
        scope.launch {
            when (val r = container.academicAttendance.mark(s.matriculaId, fecha, estado, obs, puedeJustificar)) {
                is MarkResult.Invalid -> snackbar.showSnackbar(r.message)
                is MarkResult.Saved -> r.estadoAlumno?.takeIf { it != s.estadoAsistencia && it != EstadoAlumno.ACTIVO }?.let {
                    snackbar.showSnackbar("${s.nombres}: ${EstadoAlumno.etiqueta(it)}")
                }
            }
        }
    }

    Scaffold(
        topBar = { PagpaTopBar(title = "Asistencia", onBack = onBack) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(horizontal = spacing.screen, vertical = spacing.sm),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            item { SyncStatusBar() }
            item {
                DateSelector(fecha, hoy, onChange = { fecha = it })
            }
            item {
                SectionPicker(
                    sections = sections, selected = seccion, onSelect = { seccionId = it?.id },
                    nivel = nivel, onNivel = { nivel = it }, grado = grado, onGrado = { grado = it },
                )
            }
            if (seccion != null) {
                item {
                    PagpaTextField(
                        value = busqueda, onValueChange = { busqueda = it },
                        label = "Buscar por apellido o DNI", leadingIcon = Icons.Outlined.Search,
                    )
                }
                item { SectionSummary(seccion, students, porMatricula, fecha, onRestPresent = {
                    scope.launch {
                        val n = container.academicAttendance.markRestPresent(seccion.id, fecha)
                        snackbar.showSnackbar(if (n == 0) "Todos ya tienen registro." else "$n alumnos marcados presentes.")
                    }
                }) }
                if (visibles.isEmpty()) {
                    item {
                        Text(
                            if (students.isEmpty()) "No hay alumnos descargados para esta sección." else "Sin resultados para \"$filtro\".",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(visibles, key = { it.matriculaId }) { s ->
                    StudentAttendanceRow(
                        student = s,
                        registro = porMatricula[s.matriculaId],
                        puedeJustificar = puedeJustificar,
                        onMark = { estado ->
                            if (estado in EstadoAsistencia.JUSTIFICADOS) justificar = s to estado else marcar(s, estado, null)
                        },
                        onOpen = { onOpenStudent(s.matriculaId) },
                    )
                }
            }
        }
    }

    justificar?.let { (s, estado) ->
        ReasonDialog(
            titulo = "${EstadoAsistencia.etiqueta(estado)} · ${s.nombres}",
            etiqueta = "Motivo de la justificación",
            onDismiss = { justificar = null },
            onConfirm = { motivo -> justificar = null; marcar(s, estado, motivo) },
        )
    }
}

@Composable
private fun DateSelector(fecha: String, hoy: String, onChange: (String) -> Unit) {
    val d = LocalDate.parse(fecha)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        IconButton(onClick = { onChange(d.minusDays(1).toString()) }) {
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, contentDescription = "Día anterior")
        }
        Text(
            if (fecha == hoy) "Hoy · $fecha" else fecha,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = { onChange(d.plusDays(1).toString()) }, enabled = fecha < hoy) {
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = "Día siguiente")
        }
    }
}

@Composable
private fun SectionSummary(
    seccion: CachedSection,
    students: List<CachedStudent>,
    registros: Map<String, AsistenciaAlumno>,
    fecha: String,
    onRestPresent: () -> Unit,
) {
    val spacing = PagpaTheme.spacing
    val marcados = students.count { registros.containsKey(it.matriculaId) }
    val porEstado = students.mapNotNull { registros[it.matriculaId]?.estado }.groupingBy { it }.eachCount()
    Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        Text(
            "${students.size} alumnos · $marcados con registro el $fecha" + (seccion.tutorNombre?.let { " · Tutor: $it" } ?: ""),
            style = MaterialTheme.typography.bodyMedium,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
            EstadoAsistencia.TODOS.forEach { e ->
                porEstado[e]?.let { PagpaStatusPill("${EstadoAsistencia.etiqueta(e)}: $it", asistenciaColor(e)) }
            }
        }
        if (marcados < students.size) {
            OutlinedButton(onClick = onRestPresent, modifier = Modifier.heightIn(min = PagpaTheme.sizes.touchTarget)) {
                Text("Marcar presentes a los ${students.size - marcados} restantes")
            }
        }
    }
}

@Composable
private fun StudentAttendanceRow(
    student: CachedStudent,
    registro: AsistenciaAlumno?,
    puedeJustificar: Boolean,
    onMark: (String) -> Unit,
    onOpen: () -> Unit,
) {
    val spacing = PagpaTheme.spacing
    Card(
        onClick = onOpen,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(spacing.md), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                Column(Modifier.weight(1f)) {
                    Text(student.nombreCompleto, style = MaterialTheme.typography.titleSmall)
                    Text(
                        listOfNotNull(
                            registro?.let { EstadoAsistencia.etiqueta(it.estado) + (it.horaRegistro?.let { h -> " · ${h.take(5)}" } ?: "") }
                                ?: "Sin registro",
                            registro?.let { if (it.syncStatus == "synced") null else "pendiente de envío" },
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = registro?.let { asistenciaColor(it.estado) } ?: MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (student.estadoAsistencia != EstadoAlumno.ACTIVO) {
                    PagpaStatusPill(EstadoAlumno.etiqueta(student.estadoAsistencia), estadoAlumnoColor(student.estadoAsistencia))
                }
            }
            val estados = if (puedeJustificar) EstadoAsistencia.TODOS else EstadoAsistencia.TODOS - EstadoAsistencia.JUSTIFICADOS
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.xs), modifier = Modifier.fillMaxWidth()) {
                estados.forEach { e ->
                    val activo = registro?.estado == e
                    val color = asistenciaColor(e)
                    FilledTonalButton(
                        onClick = { onMark(e) },
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = if (activo) color else MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = if (activo) PagpaTheme.colors.onBrand else MaterialTheme.colorScheme.onSurface,
                        ),
                        contentPadding = PaddingValues(horizontal = spacing.xs),
                        modifier = Modifier.weight(1f).heightIn(min = PagpaTheme.sizes.touchTarget),
                    ) { Text(SHORT[e] ?: e, style = MaterialTheme.typography.labelLarge) }
                }
            }
        }
    }
}

/** Diálogo con motivo obligatorio (5–500 caracteres, como `PATCH /attendance/:id/justify`). */
@Composable
fun ReasonDialog(titulo: String, etiqueta: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit, confirmar: String = "Guardar") {
    var motivo by rememberSaveable { mutableStateOf("") }
    val valido = motivo.trim().length in 5..500
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(titulo) },
        text = {
            PagpaTextField(
                value = motivo, onValueChange = { motivo = it.take(500) }, label = etiqueta,
                isError = motivo.isNotEmpty() && !valido,
                supportingText = "Obligatorio, mínimo 5 caracteres.",
            )
        },
        confirmButton = { TextButton(onClick = { onConfirm(motivo.trim()) }, enabled = valido) { Text(confirmar) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/** Etiquetas cortas de los botones de marcado rápido (caben 5 en una fila). */
private val SHORT = mapOf(
    EstadoAsistencia.PRESENTE to "P",
    EstadoAsistencia.TARDANZA_INJUSTIFICADA to "T",
    EstadoAsistencia.TARDANZA_JUSTIFICADA to "TJ",
    EstadoAsistencia.FALTA_INJUSTIFICADA to "F",
    EstadoAsistencia.FALTA_JUSTIFICADA to "FJ",
)
