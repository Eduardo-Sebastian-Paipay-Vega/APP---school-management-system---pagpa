package com.pagpa.escolar.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.pagpa.escolar.PagpaApplication
import com.pagpa.escolar.data.auth.AuthRepository
import com.pagpa.escolar.data.network.ApiResult
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Estado visible del login. */
data class LoginUiState(
    val cargando: Boolean = false,
    val recuperando: Boolean = false,
    /** Error de credenciales o de servicio; se muestra bajo el campo de contraseña. */
    val error: String? = null,
)

/** Eventos de una sola vez (navegar, mostrar un aviso). */
sealed interface LoginEvent {
    data object Exito : LoginEvent
    data class Mensaje(val texto: String) : LoginEvent
}

class LoginViewModel(private val auth: AuthRepository) : ViewModel() {

    private val _state = MutableStateFlow(LoginUiState())
    val state: StateFlow<LoginUiState> = _state.asStateFlow()

    private val _eventos = Channel<LoginEvent>(Channel.BUFFERED)
    val eventos = _eventos.receiveAsFlow()

    fun ingresar(usuario: String, clave: String) {
        if (_state.value.cargando || usuario.isBlank() || clave.isBlank()) return
        _state.update { it.copy(cargando = true, error = null) }
        viewModelScope.launch {
            when (val r = auth.login(usuario, clave)) {
                is ApiResult.Ok -> {
                    _state.update { it.copy(cargando = false) }
                    _eventos.send(LoginEvent.Exito)
                }
                is ApiResult.Fail -> _state.update { it.copy(cargando = false, error = r.failure.userMessage) }
            }
        }
    }

    fun recuperarClave(usuario: String) {
        if (_state.value.recuperando) return
        if (usuario.isBlank()) {
            _eventos.trySend(LoginEvent.Mensaje("Escribe tu usuario o DNI para recuperar tu contraseña."))
            return
        }
        _state.update { it.copy(recuperando = true) }
        viewModelScope.launch {
            val texto = when (val r = auth.forgotPassword(usuario)) {
                is ApiResult.Ok -> r.value.ifBlank { "Si la cuenta existe, recibirás instrucciones en tu correo." }
                is ApiResult.Fail -> r.failure.userMessage
            }
            _state.update { it.copy(recuperando = false) }
            _eventos.send(LoginEvent.Mensaje(texto))
        }
    }

    /** Al editar un campo, el error anterior deja de aplicar. */
    fun limpiarError() {
        if (_state.value.error != null) _state.update { it.copy(error = null) }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as PagpaApplication
                LoginViewModel(app.container.authRepository)
            }
        }
    }
}
