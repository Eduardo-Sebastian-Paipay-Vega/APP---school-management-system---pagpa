@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.pagpa.escolar.ui.screens

import android.os.SystemClock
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PersonSearch
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import com.pagpa.escolar.BuildConfig
import com.pagpa.escolar.data.gate.DniLookupResult
import com.pagpa.escolar.data.gate.GateCard
import com.pagpa.escolar.data.gate.GateScanResult
import com.pagpa.escolar.data.gate.GateTone
import com.pagpa.escolar.data.gate.TipoEvento
import com.pagpa.escolar.data.gate.VisitorForm
import com.pagpa.escolar.data.local.FlujoPuerta
import com.pagpa.escolar.data.local.VisitanteExterno
import com.pagpa.escolar.ui.components.PagpaEmptyState
import com.pagpa.escolar.ui.components.PagpaPrimaryButton
import com.pagpa.escolar.ui.components.PagpaStatusPill
import com.pagpa.escolar.ui.components.PagpaTextField
import com.pagpa.escolar.ui.components.PagpaTopBar
import com.pagpa.escolar.ui.components.QrCameraPanel
import com.pagpa.escolar.ui.components.SyncStatusBar
import com.pagpa.escolar.ui.components.asistenciaColor
import com.pagpa.escolar.ui.components.gateToneColors
import com.pagpa.escolar.ui.components.rememberContainer
import com.pagpa.escolar.ui.components.rememberScanFeedback
import com.pagpa.escolar.ui.components.syncLabel
import com.pagpa.escolar.ui.theme.PagpaTheme
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/** Control de puerta (§2): escáner QR, visitantes con DNI e historial del día. */
@Composable
fun GateRoute(onBack: () -> Unit, puedeVisitantes: Boolean) {
    var tab by rememberSaveable { mutableStateOf(0) }
    val tabs = buildList {
        add("Escanear" to Icons.Outlined.Badge)
        if (puedeVisitantes) add("Visitantes" to Icons.Outlined.PersonSearch)
        add("Historial" to Icons.Outlined.History)
    }
    Scaffold(topBar = { PagpaTopBar(title = "Control de puerta", onBack = onBack) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            PrimaryTabRow(selectedTabIndex = tab.coerceIn(0, tabs.lastIndex)) {
                tabs.forEachIndexed { i, (titulo, _) ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(titulo) })
                }
            }
            SyncStatusBar(Modifier.padding(horizontal = PagpaTheme.spacing.screen, vertical = PagpaTheme.spacing.sm))
            when (tabs.getOrNull(tab)?.first) {
                "Visitantes" -> VisitorsTab()
                "Historial" -> HistoryTab()
                else -> ScanTab()
            }
        }
    }
}

@Composable
private fun ScanTab() {
    val container = rememberContainer()
    val scope = rememberCoroutineScope()
    val feedback = rememberScanFeedback()
    val spacing = PagpaTheme.spacing
    var tipo by rememberSaveable { mutableStateOf(TipoEvento.INGRESO) }
    var card by remember { mutableStateOf<GateCard?>(null) }
    var procesando by remember { mutableStateOf(false) }
    var ultimo by remember { mutableStateOf("" to 0L) }

    val onCodigo: (String) -> Unit = onCodigo@{ raw ->
        val ahora = SystemClock.elapsedRealtime()
        // La cámara entrega el mismo QR muchas veces por segundo: una lectura por carné cada 3 s.
        if (procesando || (raw == ultimo.first && ahora - ultimo.second < REPEAT_MS)) return@onCodigo
        ultimo = raw to ahora
        procesando = true
        scope.launch {
            // Fase 1 (local, < 150 ms): validar contra el padrón en SQLite y mostrar el color.
            when (val r = container.gateRepository.scan(raw, tipo)) {
                GateScanResult.InvalidFormat -> {
                    feedback(false)
                    card = GateCard("Código no reconocido", null, container.clock.hourNow(), tipo, GateTone.RED,
                        "No es un carné institucional PAGPA.", false)
                    procesando = false
                }
                is GateScanResult.Rejected -> {
                    feedback(false)
                    card = r.card
                    procesando = false
                }
                is GateScanResult.Recorded -> {
                    feedback(true)
                    card = r.card
                    procesando = false
                    // Fase 2: confirmación del servidor (si hay red). Si no, queda pendiente en la cola.
                    if (container.connectivity.online.value) {
                        container.gateRepository.confirm(r)?.let { confirmada ->
                            if (card == r.card) card = confirmada
                        }
                    }
                }
            }
        }
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(spacing.md),
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = spacing.screen, vertical = spacing.sm),
    ) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf(TipoEvento.INGRESO to "Ingreso", TipoEvento.SALIDA to "Salida").forEachIndexed { i, (valor, texto) ->
                SegmentedButton(
                    selected = tipo == valor,
                    onClick = { tipo = valor; card = null },
                    shape = SegmentedButtonDefaults.itemShape(i, 2),
                    modifier = Modifier.heightIn(min = PagpaTheme.sizes.touchTarget),
                ) { Text(texto) }
            }
        }
        val frame = card?.let { gateToneColors(it.tone).first }
        QrCameraPanel(onCodigo = onCodigo, procesando = procesando, frameColor = frame)
        card?.let { ResultCard(it) } ?: Text(
            "Acerca el carné QR al recuadro. El resultado aparece al instante, aun sin conexión.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // Solo en compilaciones debug (emulador sin cámara real); no existe en la app publicada.
        if (BuildConfig.DEBUG) DebugCodeEntry(onCodigo)
    }
}

@Composable
private fun DebugCodeEntry(onCodigo: (String) -> Unit) {
    var codigo by rememberSaveable { mutableStateOf("") }
    PagpaTextField(value = codigo, onValueChange = { codigo = it.trim() }, label = "Código QR (solo pruebas, debug)")
    PagpaPrimaryButton(text = "Enviar código", enabled = codigo.isNotEmpty(), onClick = { onCodigo(codigo) })
}

@Composable
private fun ResultCard(card: GateCard) {
    val (fondo, texto) = gateToneColors(card.tone)
    val spacing = PagpaTheme.spacing
    Card(
        colors = CardDefaults.cardColors(containerColor = fondo, contentColor = texto),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Assertive },
    ) {
        Column(Modifier.padding(spacing.lg), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
            Text(card.titulo, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
            card.detalle?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            Text(card.mensaje, style = MaterialTheme.typography.bodyLarge)
            Text(
                "${if (card.tipoEvento == TipoEvento.SALIDA) "Salida" else "Ingreso"} · ${card.hora}" +
                    if (card.pendiente) " · pendiente de envío" else "",
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

@Composable
private fun VisitorsTab() {
    val container = rememberContainer()
    val scope = rememberCoroutineScope()
    val spacing = PagpaTheme.spacing
    val tenant = container.session.currentUser?.tenantId
    val dentro by remember(tenant) { tenant?.let(container.gateRepository::visitorsInside) ?: flowOf(emptyList()) }
        .collectAsState(emptyList())

    var dni by rememberSaveable { mutableStateOf("") }
    var nombres by rememberSaveable { mutableStateOf("") }
    var motivo by rememberSaveable { mutableStateOf("") }
    var autoriza by rememberSaveable { mutableStateOf("") }
    var area by rememberSaveable { mutableStateOf("") }
    var lookup by remember { mutableStateOf<DniLookupResult?>(null) }
    var consultando by remember { mutableStateOf(false) }
    var mensaje by remember { mutableStateOf<String?>(null) }
    val dniValido = DNI_REGEX.matches(dni)

    LazyColumn(
        contentPadding = PaddingValues(horizontal = spacing.screen, vertical = spacing.sm),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Text("Registrar visitante", style = MaterialTheme.typography.titleMedium)
        }
        item {
            PagpaTextField(
                value = dni,
                onValueChange = { v ->
                    dni = v.filter(Char::isDigit).take(8)
                    lookup = null; mensaje = null
                },
                label = "DNI (8 dígitos)",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                isError = dni.isNotEmpty() && !dniValido,
                supportingText = if (dni.isNotEmpty() && !dniValido) "El DNI debe tener exactamente 8 dígitos." else null,
            )
        }
        item {
            PagpaPrimaryButton(
                text = "Consultar DNI",
                enabled = dniValido,
                loading = consultando,
                onClick = {
                    consultando = true
                    scope.launch {
                        val r = container.gateRepository.lookupDni(dni)
                        lookup = r
                        if (r is DniLookupResult.Verified) nombres = r.data.nombreCompleto
                        consultando = false
                    }
                },
            )
        }
        lookup?.let { r ->
            item {
                val (texto, color) = when (r) {
                    is DniLookupResult.Verified -> "Verificado en RENIEC" to PagpaTheme.colors.success
                    DniLookupResult.NotFound -> "DNI no encontrado: verifica el documento físico" to MaterialTheme.colorScheme.error
                    DniLookupResult.InvalidDni -> "DNI no válido" to MaterialTheme.colorScheme.error
                    // El motivo técnico (sin red, endpoint aún no publicado) queda en el registro, no en pantalla.
                    is DniLookupResult.Unavailable ->
                        "No se pudo verificar en RENIEC. Revisa el DNI físico; el ingreso quedará pendiente de verificación." to PagpaTheme.colors.gold
                }
                PagpaStatusPill(texto, color)
            }
        }
        item {
            PagpaTextField(
                value = nombres, onValueChange = { nombres = it }, label = "Nombres completos",
                enabled = lookup !is DniLookupResult.Verified,
            )
        }
        item { PagpaTextField(value = motivo, onValueChange = { motivo = it }, label = "Motivo de la visita") }
        item { PagpaTextField(value = autoriza, onValueChange = { autoriza = it }, label = "Persona que autoriza (opcional)") }
        item { PagpaTextField(value = area, onValueChange = { area = it }, label = "Área de destino (opcional)") }
        mensaje?.let { item { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary) } }
        item {
            PagpaPrimaryButton(
                text = "Registrar ingreso",
                enabled = dniValido && nombres.isNotBlank() && motivo.isNotBlank() && lookup != null &&
                    lookup !is DniLookupResult.NotFound && lookup !is DniLookupResult.InvalidDni,
                onClick = {
                    val r = lookup ?: return@PagpaPrimaryButton
                    scope.launch {
                        container.gateRepository.registerVisitor(
                            VisitorForm(dni, nombres.trim(), motivo.trim(), autoriza.trim().ifBlank { null }, area.trim().ifBlank { null }), r,
                        ).onSuccess {
                            mensaje = "Ingreso de ${nombres.trim()} registrado."
                            dni = ""; nombres = ""; motivo = ""; autoriza = ""; area = ""; lookup = null
                        }.onFailure { mensaje = it.message }
                    }
                },
            )
        }
        item {
            Text("Visitantes dentro (${dentro.size})", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = spacing.md))
        }
        if (dentro.isEmpty()) {
            item { Text("No hay visitantes dentro del plantel.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        items(dentro, key = { it.localUuid }) { v -> VisitorRow(v) { scope.launch { container.gateRepository.registerVisitorExit(v.localUuid) } } }
    }
}

@Composable
private fun VisitorRow(v: VisitanteExterno, onSalida: () -> Unit) {
    val spacing = PagpaTheme.spacing
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(spacing.md), horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
            Column(Modifier.weight(1f)) {
                Text(v.nombresCompletos, style = MaterialTheme.typography.titleSmall)
                Text("DNI ****${v.dniUltimos4} · ingresó ${v.horaIngreso.take(5)}", style = MaterialTheme.typography.bodySmall)
                Text(v.motivoVisita, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = onSalida, modifier = Modifier.heightIn(min = PagpaTheme.sizes.touchTarget)) { Text("Registrar salida") }
        }
    }
}

@Composable
private fun HistoryTab() {
    val container = rememberContainer()
    val spacing = PagpaTheme.spacing
    val tenant = container.session.currentUser?.tenantId
    val hoy = remember { container.clock.today() }
    val eventos by remember(tenant) { tenant?.let { container.gateRepository.events(it, hoy) } ?: flowOf(emptyList()) }
        .collectAsState(emptyList())
    if (eventos.isEmpty()) {
        PagpaEmptyState(Icons.Outlined.History, "Sin movimientos hoy", "Las lecturas de puerta del día aparecerán aquí.")
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(horizontal = spacing.screen, vertical = spacing.sm),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        items(eventos, key = { it.localUuid }) { e -> EventRow(e) }
    }
}

@Composable
private fun EventRow(e: FlujoPuerta) {
    val spacing = PagpaTheme.spacing
    Row(
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = PagpaTheme.sizes.touchTarget)
            .padding(vertical = spacing.xs),
    ) {
        Text(e.horaRegistro.take(5), style = MaterialTheme.typography.titleSmall)
        Column(Modifier.weight(1f)) {
            Text(e.titular ?: "Carné ${e.tipoPersona}", style = MaterialTheme.typography.bodyMedium)
            Text(
                listOfNotNull(if (e.tipoEvento == TipoEvento.SALIDA) "Salida" else "Ingreso", e.metodoVerificacion, e.detalle).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // Una lectura que el servidor (o el padrón local) rechazó se distingue de una pendiente de envío.
        if (e.validacion.startsWith("RECHAZADA")) {
            PagpaStatusPill("Rechazado", MaterialTheme.colorScheme.error)
        } else {
            val color = when (e.syncStatus) {
                "synced" -> asistenciaColor("PRESENTE")
                "pending" -> PagpaTheme.colors.info
                else -> MaterialTheme.colorScheme.error
            }
            PagpaStatusPill(syncLabel(e.syncStatus), color)
        }
    }
}

private val DNI_REGEX = Regex("^\\d{8}$")
private const val REPEAT_MS = 3_000L
