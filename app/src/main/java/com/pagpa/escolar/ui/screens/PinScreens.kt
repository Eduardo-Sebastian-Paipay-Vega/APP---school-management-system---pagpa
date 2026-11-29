package com.pagpa.escolar.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Password
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.pagpa.escolar.PagpaApplication
import com.pagpa.escolar.data.security.PinCheck
import com.pagpa.escolar.data.security.PinStore
import com.pagpa.escolar.ui.components.PagpaIconBadge
import com.pagpa.escolar.ui.components.PagpaPinDots
import com.pagpa.escolar.ui.components.PagpaPinPad
import com.pagpa.escolar.ui.components.PagpaTextLink
import com.pagpa.escolar.ui.theme.PagpaTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ════════════════════════════════════════════════════════════════════════════
// Crear PIN (una vez, después del primer inicio de sesión)
// ════════════════════════════════════════════════════════════════════════════

data class PinSetupUiState(
    val confirmando: Boolean = false,
    val digitos: String = "",
    val guardando: Boolean = false,
    val error: String? = null,
)

class PinSetupViewModel(private val pins: PinStore) : ViewModel() {
    private val _state = MutableStateFlow(PinSetupUiState())
    val state: StateFlow<PinSetupUiState> = _state.asStateFlow()
    private val _listo = Channel<Unit>(Channel.CONFLATED)
    val listo = _listo.receiveAsFlow()
    private var primero = ""

    fun digito(d: Char) {
        val s = _state.value
        if (s.guardando || s.digitos.length >= PinStore.MAX_LENGTH) return
        val next = s.digitos + d
        _state.update { it.copy(digitos = next, error = null) }
        if (s.confirmando && next.length == primero.length) confirmar()
    }

    fun borrar() = _state.update { it.copy(digitos = it.digitos.dropLast(1), error = null) }

    /** Paso 1 → 2 (el PIN puede tener 4, 5 o 6 dígitos, por eso se confirma con un botón). */
    fun continuar() {
        val pin = _state.value.digitos
        if (pin.length < PinStore.MIN_LENGTH) return
        if (esPredecible(pin)) {
            _state.update { it.copy(digitos = "", error = "Ese PIN es fácil de adivinar. Elige otro.") }
            return
        }
        primero = pin
        _state.update { PinSetupUiState(confirmando = true) }
    }

    private fun confirmar() {
        val pin = _state.value.digitos
        if (pin != primero) {
            primero = ""
            _state.update { PinSetupUiState(error = "Los PIN no coinciden. Vuelve a crearlo.") }
            return
        }
        _state.update { it.copy(guardando = true) }
        viewModelScope.launch {
            withContext(Dispatchers.Default) { pins.setPin(pin) }
            _listo.send(Unit)
        }
    }

    companion object {
        /** Todos iguales (1111) o consecutivos (1234, 9876). */
        fun esPredecible(pin: String): Boolean {
            if (pin.all { it == pin[0] }) return true
            val pasos = pin.zipWithNext { a, b -> b - a }.toSet()
            return pasos == setOf(1) || pasos == setOf(-1)
        }

        val Factory = viewModelFactory {
            initializer { PinSetupViewModel((this[APPLICATION_KEY] as PagpaApplication).container.pinStore) }
        }
    }
}

@Composable
fun PinSetupRoute(onDone: () -> Unit, viewModel: PinSetupViewModel = viewModel(factory = PinSetupViewModel.Factory)) {
    val state by viewModel.state.collectAsState()
    val alTerminar by rememberUpdatedState(onDone)
    LaunchedEffect(viewModel) { viewModel.listo.collect { alTerminar() } }

    PinLayout(
        icon = Icons.Outlined.Password,
        titulo = if (state.confirmando) "Confirma tu PIN" else "Crea tu PIN de acceso",
        subtitulo = if (state.confirmando) {
            "Escríbelo otra vez."
        } else {
            "De 4 a 6 dígitos. Lo usarás para abrir la app en este teléfono; no se envía a ningún servidor."
        },
        digitos = state.digitos.length,
        totalPuntos = if (state.confirmando) state.digitos.length.coerceAtLeast(PinStore.MIN_LENGTH)
            .coerceAtMost(PinStore.MAX_LENGTH) else PinStore.MAX_LENGTH,
        error = state.error,
        teclado = {
            PagpaPinPad(
                onDigit = viewModel::digito,
                onDelete = viewModel::borrar,
                enabled = !state.guardando,
                onConfirm = if (state.confirmando) null else viewModel::continuar,
                confirmEnabled = state.digitos.length >= PinStore.MIN_LENGTH,
            )
        },
    )
}

// ════════════════════════════════════════════════════════════════════════════
// Desbloquear con PIN (cada vez que se abre la app)
// ════════════════════════════════════════════════════════════════════════════

data class PinUnlockUiState(
    val digitos: String = "",
    val longitud: Int = PinStore.MAX_LENGTH,
    val comprobando: Boolean = false,
    val error: String? = null,
    /** Segundos de espera restantes tras varios errores (0 = puede intentar). */
    val espera: Int = 0,
)

sealed interface PinUnlockEvent {
    data object Desbloqueado : PinUnlockEvent
    /** Demasiados errores: el PIN se borró. */
    data object Borrado : PinUnlockEvent
}

class PinUnlockViewModel(private val pins: PinStore, private val now: () -> Long = System::currentTimeMillis) : ViewModel() {
    private val _state = MutableStateFlow(PinUnlockUiState(longitud = pins.pinLength() ?: PinStore.MAX_LENGTH))
    val state: StateFlow<PinUnlockUiState> = _state.asStateFlow()
    private val _eventos = Channel<PinUnlockEvent>(Channel.BUFFERED)
    val eventos = _eventos.receiveAsFlow()
    private var cuenta: Job? = null

    init {
        pins.lockedUntil()?.let(::esperarHasta)
    }

    fun digito(d: Char) {
        val s = _state.value
        if (s.comprobando || s.espera > 0 || s.digitos.length >= s.longitud) return
        val next = s.digitos + d
        _state.update { it.copy(digitos = next, error = null) }
        if (next.length == s.longitud) comprobar(next)
    }

    fun borrar() = _state.update { if (it.comprobando) it else it.copy(digitos = it.digitos.dropLast(1)) }

    private fun comprobar(pin: String) {
        _state.update { it.copy(comprobando = true) }
        viewModelScope.launch {
            when (val r = withContext(Dispatchers.Default) { pins.verify(pin) }) {
                PinCheck.Ok -> _eventos.send(PinUnlockEvent.Desbloqueado)
                PinCheck.Wiped -> _eventos.send(PinUnlockEvent.Borrado)
                is PinCheck.Locked -> {
                    _state.update { it.copy(digitos = "", comprobando = false) }
                    esperarHasta(r.until)
                }
                is PinCheck.Wrong -> {
                    val aviso = if (r.attemptsBeforeWipe <= PinStore.MAX_ATTEMPTS - PinStore.FREE_ATTEMPTS) {
                        "PIN incorrecto. Te quedan ${r.attemptsBeforeWipe} intentos antes de tener que usar tu contraseña."
                    } else {
                        "PIN incorrecto. Inténtalo de nuevo."
                    }
                    _state.update { it.copy(digitos = "", comprobando = false, error = aviso) }
                    r.lockedUntil?.let(::esperarHasta)
                }
            }
        }
    }

    private fun esperarHasta(until: Long) {
        cuenta?.cancel()
        cuenta = viewModelScope.launch {
            while (true) {
                val restante = ((until - now() + 999) / 1000).toInt()
                if (restante <= 0) break
                _state.update { it.copy(espera = restante) }
                delay(1000)
            }
            _state.update { it.copy(espera = 0) }
        }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer { PinUnlockViewModel((this[APPLICATION_KEY] as PagpaApplication).container.pinStore) }
        }
    }
}

/**
 * Pantalla de bloqueo. "¿Olvidaste tu PIN?" ofrece:
 *  - [onUsarContrasena] (vía A): borrar el PIN y entrar con usuario y contraseña para crear uno nuevo;
 *  - [onRecuperarContrasena] (vía B): además, enviar el correo de recuperación de contraseña.
 */
@Composable
fun PinUnlockRoute(
    nombre: String?,
    onUnlocked: () -> Unit,
    onPinBorrado: () -> Unit,
    onUsarContrasena: () -> Unit,
    onRecuperarContrasena: () -> Unit,
    viewModel: PinUnlockViewModel = viewModel(factory = PinUnlockViewModel.Factory),
) {
    val state by viewModel.state.collectAsState()
    var opciones by remember { mutableStateOf(false) }
    val desbloqueado by rememberUpdatedState(onUnlocked)
    val borrado by rememberUpdatedState(onPinBorrado)

    LaunchedEffect(viewModel) {
        viewModel.eventos.collect {
            when (it) {
                PinUnlockEvent.Desbloqueado -> desbloqueado()
                PinUnlockEvent.Borrado -> borrado()
            }
        }
    }

    PinLayout(
        icon = Icons.Outlined.Lock,
        titulo = if (nombre.isNullOrBlank()) "Ingresa tu PIN" else "Hola, $nombre",
        subtitulo = when {
            state.espera > 0 -> "Demasiados intentos. Espera ${state.espera} s para volver a intentar."
            state.comprobando -> "Comprobando…"
            else -> "Ingresa tu PIN para continuar."
        },
        digitos = state.digitos.length,
        totalPuntos = state.longitud,
        error = state.error,
        teclado = {
            PagpaPinPad(
                onDigit = viewModel::digito,
                onDelete = viewModel::borrar,
                enabled = !state.comprobando && state.espera == 0,
            )
            PagpaTextLink(text = "¿Olvidaste tu PIN?", onClick = { opciones = true })
        },
    )

    if (opciones) {
        AlertDialog(
            onDismissRequest = { opciones = false },
            title = { Text("¿Olvidaste tu PIN?") },
            text = {
                Text(
                    "Se borrará el PIN de este teléfono y cerrarás sesión. Entra con tu usuario y contraseña " +
                        "para crear uno nuevo. Si tampoco recuerdas tu contraseña, te enviaremos un correo para restablecerla.",
                )
            },
            confirmButton = {
                TextButton(onClick = { opciones = false; onUsarContrasena() }) { Text("Usar mi contraseña") }
            },
            dismissButton = {
                TextButton(onClick = { opciones = false; onRecuperarContrasena() }) { Text("No recuerdo mi contraseña") }
            },
        )
    }
}

/** Estructura común: encabezado arriba y teclado en la zona del pulgar. */
@Composable
private fun PinLayout(
    icon: ImageVector,
    titulo: String,
    subtitulo: String,
    digitos: Int,
    totalPuntos: Int,
    error: String?,
    teclado: @Composable () -> Unit,
) {
    val spacing = PagpaTheme.spacing
    // Fondo propio: la ventana es borgoña (cabecera del login) y los puntos/enlaces no se verían.
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = spacing.screen, vertical = spacing.xl),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(top = spacing.xl)) {
            PagpaIconBadge(icon)
            Spacer(Modifier.height(spacing.lg))
            Text(titulo, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Spacer(Modifier.height(spacing.xs))
            Text(
                subtitulo,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            Spacer(Modifier.height(spacing.xl))
            PagpaPinDots(filled = digitos, length = totalPuntos, error = error != null)
            Box(Modifier.height(spacing.xxxl).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (error != null) {
                    Text(
                        error,
                        style = MaterialTheme.typography.bodySmall,
                        color = PagpaTheme.colors.error,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                    )
                }
            }
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) { teclado() }
    }
    }
}

@Preview(showBackground = true, heightDp = 800)
@Composable
private fun PinSetupPreview() {
    PagpaTheme {
        PinLayout(Icons.Outlined.Password, "Crea tu PIN de acceso", "De 4 a 6 dígitos.", 3, 6, null) {
            PagpaPinPad(onDigit = {}, onDelete = {}, onConfirm = {}, confirmEnabled = false)
        }
    }
}
