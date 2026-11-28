package com.pagpa.escolar.data.auth

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Estado de autenticación observable por la UI. */
sealed interface SessionState {
    /** Al arrancar: se está intentando restaurar la sesión guardada. */
    data object Restoring : SessionState
    data object SignedOut : SessionState
    data class SignedIn(val user: AuthUser) : SessionState
}

/**
 * Fuente única de la sesión en memoria. El access token (15 min) solo existe aquí y se pierde
 * al cerrar la app; al reabrirla se renueva con la cookie de refresh guardada cifrada.
 */
class SessionManager {
    private val _state = MutableStateFlow<SessionState>(SessionState.Restoring)
    val state: StateFlow<SessionState> = _state.asStateFlow()

    @Volatile
    var accessToken: String? = null
        private set

    val currentUser: AuthUser? get() = (state.value as? SessionState.SignedIn)?.user

    fun start(session: SessionDto) {
        accessToken = session.accessToken
        _state.value = SessionState.SignedIn(session.user.toDomain())
    }

    fun end() {
        accessToken = null
        _state.value = SessionState.SignedOut
    }
}
