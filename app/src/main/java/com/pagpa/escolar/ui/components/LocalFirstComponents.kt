package com.pagpa.escolar.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import com.pagpa.escolar.AppContainer
import com.pagpa.escolar.PagpaApplication
import com.pagpa.escolar.data.attendance.EstadoAlumno
import com.pagpa.escolar.data.attendance.EstadoAsistencia
import com.pagpa.escolar.data.gate.GateTone
import com.pagpa.escolar.data.sync.SyncReport
import com.pagpa.escolar.ui.theme.PagpaTheme
import kotlinx.coroutines.flow.flowOf

/** Contenedor de dependencias desde cualquier composable. */
@Composable
fun rememberContainer(): AppContainer {
    val context = LocalContext.current
    return remember(context) { (context.applicationContext as PagpaApplication).container }
}

/**
 * Indicador de sincronización (§3.4): registros pendientes, los que esperan un endpoint del web, conexión y
 * el botón "Sincronizar ahora". Nunca oculta pendientes: el número siempre está a la vista.
 */
@Composable
fun SyncStatusBar(modifier: Modifier = Modifier) {
    val container = rememberContainer()
    val userId = container.session.currentUser?.id
    val pending by remember(userId) { userId?.let(container.syncEngine::pendingCount) ?: flowOf(0) }.collectAsState(0)
    val attention by remember(userId) { userId?.let(container.syncEngine::attentionCount) ?: flowOf(0) }.collectAsState(0)
    val waiting by remember(userId) { userId?.let(container.syncEngine::waitingForWebCount) ?: flowOf(0) }.collectAsState(0)
    val online by container.connectivity.online.collectAsState()
    val running by container.syncEngine.running.collectAsState()
    val last by container.syncEngine.lastReport.collectAsState()

    val colors = PagpaTheme.colors
    val spacing = PagpaTheme.spacing
    // Lo que espera un endpoint que la Web aún no publica no es un fallo de envío: se cuenta aparte.
    val porEnviar = (pending - waiting).coerceAtLeast(0)
    val (icon, tint, texto) = when {
        !online -> Triple(Icons.Outlined.CloudOff, colors.warning, "Sin conexión · ${registros(pending)} por enviar")
        attention > 0 -> Triple(Icons.Outlined.ErrorOutline, colors.error, "${registros(attention)} con conflicto o error")
        porEnviar > 0 -> Triple(Icons.Outlined.CloudUpload, colors.info, "${registros(porEnviar)} por enviar")
        else -> Triple(Icons.Outlined.CloudDone, colors.success, "Todo enviado")
    }
    val detalle = buildList {
        if (online && attention > 0 && porEnviar > 0) add("${registros(porEnviar)} por enviar")
        if (waiting > 0 && online) {
            add("${registros(waiting)} ${if (waiting == 1) "queda" else "quedan"} guardado${if (waiting == 1) "" else "s"} hasta que el servidor web ${if (waiting == 1) "lo" else "los"} acepte")
        }
        if (last is SyncReport.NeedsLogin) add("Ingresa con tu contraseña para enviar")
    }.joinToString(" · ")

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            modifier = Modifier
                .padding(start = spacing.md, end = spacing.xs)
                .heightIn(min = PagpaTheme.sizes.touchTarget)
                .semantics { liveRegion = LiveRegionMode.Polite },
        ) {
            if (running) {
                CircularProgressIndicator(strokeWidth = spacing.xxs, modifier = Modifier.size(PagpaTheme.sizes.iconSm))
            } else {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(PagpaTheme.sizes.iconSm))
            }
            Column(Modifier.weight(1f).padding(vertical = spacing.xs)) {
                Text(texto, style = MaterialTheme.typography.bodyMedium)
                if (detalle.isNotEmpty()) {
                    Text(detalle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (last is SyncReport.NeedsLogin) {
                // La sesión del servidor venció (30 min sin uso): al login conservando PIN y pendientes.
                TextButton(
                    onClick = { container.session.end() },
                    modifier = Modifier.heightIn(min = PagpaTheme.sizes.touchTarget),
                ) { Text("Iniciar sesión") }
            } else {
                TextButton(
                    onClick = { container.sync.syncNow() },
                    enabled = online && !running,
                    modifier = Modifier.heightIn(min = PagpaTheme.sizes.touchTarget),
                ) { Text("Sincronizar ahora") }
            }
        }
    }
}

/** Color de fondo y de texto de un resultado de puerta (verde/ámbar/rojo). */
@Composable
fun gateToneColors(tone: GateTone): Pair<Color, Color> {
    val c = PagpaTheme.colors
    return when (tone) {
        GateTone.GREEN -> c.success to c.onBrand
        GateTone.AMBER -> c.gold to c.onGold
        GateTone.RED -> MaterialTheme.colorScheme.error to MaterialTheme.colorScheme.onError
    }
}

/** Color semántico de un estado de asistencia diaria. */
@Composable
fun asistenciaColor(estado: String): Color {
    val c = PagpaTheme.colors
    return when (estado) {
        EstadoAsistencia.PRESENTE -> c.success
        EstadoAsistencia.TARDANZA_INJUSTIFICADA -> c.gold
        EstadoAsistencia.TARDANZA_JUSTIFICADA, EstadoAsistencia.FALTA_JUSTIFICADA -> c.info
        EstadoAsistencia.FALTA_INJUSTIFICADA -> MaterialTheme.colorScheme.error
        else -> c.gray500
    }
}

/** Color semántico del estado general del alumno (§4.3). */
@Composable
fun estadoAlumnoColor(estado: String): Color {
    val c = PagpaTheme.colors
    return when (estado) {
        EstadoAlumno.ACTIVO -> c.success
        EstadoAlumno.TARDANZA_REITERADA -> c.gold
        EstadoAlumno.FALTA_INJUSTIFICADA, EstadoAlumno.SUSPENDIDO -> MaterialTheme.colorScheme.error
        EstadoAlumno.JUSTIFICADO -> c.info
        else -> c.gray500
    }
}

/** Etiqueta pequeña con punto de color (estado, sincronización). */
@Composable
fun PagpaStatusPill(text: String, color: Color, modifier: Modifier = Modifier) {
    val spacing = PagpaTheme.spacing
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
        modifier = modifier
            .clip(MaterialTheme.shapes.small)
            .background(color.copy(alpha = PILL_ALPHA))
            .padding(horizontal = spacing.sm, vertical = spacing.xxs),
    ) {
        Surface(color = color, shape = MaterialTheme.shapes.extraSmall, modifier = Modifier.size(spacing.sm)) {}
        Text(text, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold))
    }
}

/** Fila desplazable de chips de una sola selección (Nivel → Grado → Sección, tipo de reporte…). */
@Composable
fun <T> PagpaChipRow(
    options: List<T>,
    selected: T?,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = PagpaTheme.spacing
    Row(
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
    ) {
        options.forEach { option ->
            FilterChip(
                selected = option == selected,
                onClick = { onSelect(option) },
                label = { Text(label(option)) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
                modifier = Modifier.heightIn(min = PagpaTheme.sizes.touchTarget),
            )
        }
    }
}

private fun registros(n: Int) = if (n == 1) "1 registro" else "$n registros"

/** Texto de sincronización de un registro: "Enviado", "Pendiente", "Conflicto", "Error". */
fun syncLabel(status: String) = when (status) {
    "synced" -> "Enviado"
    "conflict" -> "Conflicto"
    "error" -> "Error"
    else -> "Pendiente"
}

private const val PILL_ALPHA = 0.18f
