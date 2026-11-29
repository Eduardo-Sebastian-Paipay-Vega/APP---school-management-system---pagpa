@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.pagpa.escolar.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.pagpa.escolar.data.attendance.EstadoAlumno
import com.pagpa.escolar.data.attendance.EstadoAsistencia
import com.pagpa.escolar.data.local.CachedStudent
import com.pagpa.escolar.data.local.ObservacionEstudiante
import com.pagpa.escolar.data.students.CategoriaObservacion
import com.pagpa.escolar.data.students.RefreshResult
import com.pagpa.escolar.data.students.SeveridadObservacion
import com.pagpa.escolar.data.sync.gradoSeccionTexto
import com.pagpa.escolar.ui.components.PagpaChipRow
import com.pagpa.escolar.ui.components.PagpaEmptyState
import com.pagpa.escolar.ui.components.PagpaPrimaryButton
import com.pagpa.escolar.ui.components.PagpaStatusPill
import com.pagpa.escolar.ui.components.PagpaTextField
import com.pagpa.escolar.ui.components.PagpaTopBar
import com.pagpa.escolar.ui.components.SyncStatusBar
import com.pagpa.escolar.ui.components.asistenciaColor
import com.pagpa.escolar.ui.components.estadoAlumnoColor
import com.pagpa.escolar.ui.components.rememberContainer
import com.pagpa.escolar.ui.components.syncLabel
import com.pagpa.escolar.ui.theme.PagpaTheme
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/** Padrón de alumnos (o hijos vinculados en la vista familiar), con búsqueda por apellido o DNI. */
@Composable
fun StudentsRoute(onBack: () -> Unit, onOpen: (String) -> Unit, titulo: String = "Alumnos") {
    val container = rememberContainer()
    val spacing = PagpaTheme.spacing
    val tenant = container.session.currentUser?.tenantId
    var busqueda by rememberSaveable { mutableStateOf("") }
    val students by remember(tenant) { tenant?.let { container.academicAttendance.students(it, null) } ?: flowOf(emptyList()) }
        .collectAsState(emptyList())
    val filtro = busqueda.trim()
    val visibles = students.filter {
        filtro.isEmpty() || it.nombreCompleto.contains(filtro, ignoreCase = true) ||
            (filtro.all(Char::isDigit) && it.documentoUltimos4 != null && filtro.endsWith(it.documentoUltimos4))
    }

    Scaffold(topBar = { PagpaTopBar(title = titulo, onBack = onBack) }) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(horizontal = spacing.screen, vertical = spacing.sm),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            item { SyncStatusBar() }
            if (students.size > 1) {
                item {
                    PagpaTextField(value = busqueda, onValueChange = { busqueda = it }, label = "Buscar por apellido o DNI", leadingIcon = Icons.Outlined.Search)
                }
            }
            if (students.isEmpty()) {
                item {
                    PagpaEmptyState(Icons.Outlined.Groups, "Sin alumnos descargados", "Conéctate y pulsa \"Sincronizar ahora\" para descargar el padrón.")
                }
            }
            items(visibles, key = { it.matriculaId }) { s ->
                Card(
                    onClick = { onOpen(s.matriculaId) },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(spacing.md), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                        Column(Modifier.weight(1f)) {
                            Text(s.nombreCompleto, style = MaterialTheme.typography.titleSmall)
                            Text(gradoSeccionTexto(s.nivel, s.grado, s.seccion), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        PagpaStatusPill(EstadoAlumno.etiqueta(s.estadoAsistencia), estadoAlumnoColor(s.estadoAsistencia))
                    }
                }
            }
        }
    }
}

/**
 * Expediente (§5): Datos y Estado · Calificaciones · Observaciones. [soloLectura] = familia/alumno: solo notas
 * publicadas y observaciones con `visible_apoderado = 1`, sin formularios.
 */
@Composable
fun StudentRecordRoute(
    matriculaId: String,
    onBack: () -> Unit,
    soloLectura: Boolean,
    puedeCambiarEstado: Boolean,
    puedeCambiarMatricula: Boolean,
    puedeVerNotas: Boolean,
    puedeVerObservaciones: Boolean,
    puedeEscribirObservaciones: Boolean,
) {
    val container = rememberContainer()
    val repo = container.studentRecords
    val snackbar = remember { SnackbarHostState() }
    val student by remember(matriculaId) { repo.student(matriculaId) }.collectAsState(null)
    var tab by rememberSaveable { mutableStateOf(0) }
    val tabs = buildList {
        add("Datos y estado")
        if (puedeVerNotas) add("Calificaciones")
        if (puedeVerObservaciones) add("Observaciones")
    }

    Scaffold(
        topBar = { PagpaTopBar(title = student?.nombres ?: "Expediente", onBack = onBack) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val s = student
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (s == null) {
                PagpaEmptyState(Icons.Outlined.Groups, "Alumno no disponible", "Este alumno no está en el padrón descargado.")
                return@Column
            }
            PrimaryTabRow(selectedTabIndex = tab.coerceIn(0, tabs.lastIndex)) {
                tabs.forEachIndexed { i, t -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) }) }
            }
            when (tabs.getOrNull(tab)) {
                "Calificaciones" -> GradesTab(s, soloPublicadas = soloLectura)
                "Observaciones" -> ObservationsTab(s, soloVisibles = soloLectura, puedeEscribir = puedeEscribirObservaciones && !soloLectura, snackbar)
                else -> DataTab(s, puedeCambiarEstado && !soloLectura, puedeCambiarMatricula, snackbar)
            }
        }
    }
}

@Composable
private fun DataTab(s: CachedStudent, puedeCambiar: Boolean, puedeMatricula: Boolean, snackbar: SnackbarHostState) {
    val container = rememberContainer()
    val scope = rememberCoroutineScope()
    val spacing = PagpaTheme.spacing
    val asistencia by remember(s.matriculaId) { container.studentRecords.attendance(s.matriculaId) }.collectAsState(emptyList())
    var nuevo by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(s.matriculaId) { container.studentRecords.refreshAttendance(s) }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = spacing.screen, vertical = spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                Text(s.nombreCompleto, style = MaterialTheme.typography.titleLarge)
                Text(gradoSeccionTexto(s.nivel, s.grado, s.seccion), style = MaterialTheme.typography.bodyMedium)
                listOfNotNull(
                    s.documentoUltimos4?.let { "${s.tipoDocumento ?: "DNI"} ****$it" },
                    s.codigoSiagie?.let { "SIAGIE $it" },
                    "Matrícula ${s.estadoMatricula.lowercase()}",
                    if (s.carneActivo) "Carné activo" else "Sin carné activo",
                ).forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                Text("Estado:", style = MaterialTheme.typography.titleSmall)
                PagpaStatusPill(EstadoAlumno.etiqueta(s.estadoAsistencia), estadoAlumnoColor(s.estadoAsistencia))
            }
            s.estadoMotivo?.let { Text("Motivo: $it", style = MaterialTheme.typography.bodySmall) }
        }
        if (puedeCambiar) {
            item {
                Text("Cambiar estado", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = spacing.sm))
                val opciones = EstadoAlumno.TODOS.filter { it != s.estadoAsistencia && (puedeMatricula || it != EstadoAlumno.TRASLADADO) }
                PagpaChipRow(opciones, null, EstadoAlumno::etiqueta, { nuevo = it })
            }
        }
        item { Text("Asistencia reciente", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = spacing.md)) }
        if (asistencia.isEmpty()) item { Text("Sin registros.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(asistencia, key = { it.localUuid }) { a ->
            Row(Modifier.fillMaxWidth().heightIn(min = PagpaTheme.sizes.touchTarget), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                Text(a.fecha, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                a.horaRegistro?.let { Text(it.take(5), style = MaterialTheme.typography.bodySmall) }
                PagpaStatusPill(EstadoAsistencia.etiqueta(a.estado), asistenciaColor(a.estado))
            }
        }
    }

    nuevo?.let { estado ->
        ReasonDialog(
            titulo = "Cambiar a: ${EstadoAlumno.etiqueta(estado)}",
            etiqueta = "Motivo del cambio",
            onDismiss = { nuevo = null },
            onConfirm = { motivo ->
                nuevo = null
                scope.launch {
                    container.studentRecords.changeStatus(s, estado, motivo, puedeMatricula)
                        .onSuccess { snackbar.showSnackbar("Estado actualizado. Se enviará con la sincronización.") }
                        .onFailure { snackbar.showSnackbar(it.message ?: "No se pudo cambiar el estado.") }
                }
            },
        )
    }
}

@Composable
private fun GradesTab(s: CachedStudent, soloPublicadas: Boolean) {
    val container = rememberContainer()
    val spacing = PagpaTheme.spacing
    val notas by remember(s.matriculaId, soloPublicadas) { container.studentRecords.grades(s.matriculaId, soloPublicadas) }.collectAsState(emptyList())
    var estado by remember { mutableStateOf<RefreshResult?>(null) }
    LaunchedEffect(s.matriculaId) { estado = container.studentRecords.refreshGrades(s) }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = spacing.screen, vertical = spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
        modifier = Modifier.fillMaxSize(),
    ) {
        when (val e = estado) {
            RefreshResult.Offline -> item { Text("Sin conexión: se muestran las notas guardadas en el teléfono.", style = MaterialTheme.typography.bodySmall) }
            is RefreshResult.Failed -> item { Text(e.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            else -> Unit
        }
        if (notas.isEmpty()) {
            item { Text(if (soloPublicadas) "Aún no hay calificaciones publicadas." else "Sin calificaciones registradas.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        notas.groupBy { it.periodoNombre to it.cursoNombre }.forEach { (clave, lista) ->
            item(key = "${clave.first}|${clave.second}") {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(spacing.md), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                        Text("${clave.second} · ${clave.first}", style = MaterialTheme.typography.titleSmall)
                        lista.forEach { g ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                                Text(g.evaluacionNombre, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                Text(
                                    listOfNotNull(g.notaVigesimal?.let { "%.1f".format(it) }, g.notaLiteral).joinToString(" · ").ifBlank { "—" },
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                if (!g.publicada) PagpaStatusPill("Borrador", PagpaTheme.colors.gray500)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ObservationsTab(s: CachedStudent, soloVisibles: Boolean, puedeEscribir: Boolean, snackbar: SnackbarHostState) {
    val container = rememberContainer()
    val scope = rememberCoroutineScope()
    val spacing = PagpaTheme.spacing
    val lista by remember(s.estudianteId, soloVisibles) { container.studentRecords.observations(s.estudianteId, soloVisibles) }.collectAsState(emptyList())
    var nueva by remember { mutableStateOf(false) }
    LaunchedEffect(s.estudianteId) { container.studentRecords.refreshObservations(s) }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = spacing.screen, vertical = spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (puedeEscribir) item { PagpaPrimaryButton(text = "Nueva observación", onClick = { nueva = true }) }
        if (lista.isEmpty()) item { Text("Sin observaciones.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(lista, key = { it.localUuid }) { o -> ObservationItem(o, mostrarVisibilidad = !soloVisibles) }
    }

    if (nueva) {
        ObservationDialog(
            onDismiss = { nueva = false },
            onSave = { cat, sev, texto, visible ->
                scope.launch {
                    container.studentRecords.addObservation(s, cat, sev, texto, visible)
                        .onSuccess { nueva = false; snackbar.showSnackbar("Observación guardada.") }
                        .onFailure { snackbar.showSnackbar(it.message ?: "No se pudo guardar.") }
                }
            },
        )
    }
}

@Composable
private fun ObservationItem(o: ObservacionEstudiante, mostrarVisibilidad: Boolean) {
    val spacing = PagpaTheme.spacing
    val sevColor = when (o.severidad) {
        "GRAVE" -> MaterialTheme.colorScheme.error
        "MODERADO" -> PagpaTheme.colors.gold
        "LEVE" -> PagpaTheme.colors.info
        else -> PagpaTheme.colors.gray500
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(spacing.md), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                PagpaStatusPill(CategoriaObservacion.etiqueta(o.categoria), PagpaTheme.colors.info)
                PagpaStatusPill(SeveridadObservacion.etiqueta(o.severidad), sevColor)
            }
            Text(o.comentario, style = MaterialTheme.typography.bodyMedium)
            Text(
                listOfNotNull(
                    rememberContainer().clock.localDate(o.createdAt), o.autorNombre ?: o.autorRol,
                    if (mostrarVisibilidad) (if (o.visibleApoderado) "visible para la familia" else "solo personal") else null,
                    if (o.syncStatus != "synced") syncLabel(o.syncStatus) else null,
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ObservationDialog(onDismiss: () -> Unit, onSave: (String, String, String, Boolean) -> Unit) {
    var categoria by rememberSaveable { mutableStateOf(CategoriaObservacion.TODAS.first()) }
    var severidad by rememberSaveable { mutableStateOf(SeveridadObservacion.TODAS.first()) }
    var texto by rememberSaveable { mutableStateOf("") }
    var visible by rememberSaveable { mutableStateOf(false) }
    val spacing = PagpaTheme.spacing
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nueva observación") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                Text("Categoría", style = MaterialTheme.typography.labelLarge)
                PagpaChipRow(CategoriaObservacion.TODAS, categoria, CategoriaObservacion::etiqueta, { categoria = it })
                Text("Severidad", style = MaterialTheme.typography.labelLarge)
                PagpaChipRow(SeveridadObservacion.TODAS, severidad, SeveridadObservacion::etiqueta, { severidad = it })
                PagpaTextField(value = texto, onValueChange = { texto = it.take(2000) }, label = "Observación", supportingText = "Mínimo 5 caracteres.")
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = PagpaTheme.sizes.touchTarget)) {
                    Text("Visible para la familia", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Switch(checked = visible, onCheckedChange = { visible = it })
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(categoria, severidad, texto, visible) }, enabled = texto.trim().length >= 5) { Text("Guardar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}
