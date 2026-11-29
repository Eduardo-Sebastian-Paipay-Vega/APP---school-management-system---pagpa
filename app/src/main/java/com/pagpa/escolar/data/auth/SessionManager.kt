package com.pagpa.escolar.data.auth

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Estado de autenticación observable por la UI. */
sealed interface SessionState {
    /** Al arrancar: se está intentando restaurar la sesión guardada. */
    data object Restoring : SessionState
    data object SignedOut : SessionState
    /**
     * Sesión abierta. `online = false`: se desbloqueó con el PIN sin conexión; no hay access token y las
     * operaciones se guardan en el dispositivo hasta que se pueda renovar la sesión.
     * [activeRole]: rol elegido para trabajar; se envía como `X-Active-Role` (contrato §1.1).
     */
    data class SignedIn(val user: AuthUser, val online: Boolean = true, val activeRole: String? = null) : SessionState {
        val features: Set<Feature> get() = Rbac.features(user.roles, activeRole)
        fun can(feature: Feature) = feature in features
    }
}

/**
 * Fuente única de la sesión en memoria. El access token (15 min) solo existe aquí y se pierde
 * al cerrar la app; al reabrirla se renueva con la cookie de refresh guardada cifrada.
 *
 * [roleMemory] recuerda el rol activo elegido entre arranques (cifrado en la app).
 */
class SessionManager(private val roleMemory: RoleMemory = RoleMemory.None) {
    private val _state = MutableStateFlow<SessionState>(SessionState.Restoring)
    val state: StateFlow<SessionState> = _state.asStateFlow()

    @Volatile
    var accessToken: String? = null
        private set

    val currentUser: AuthUser? get() = signedIn?.user
    val signedIn: SessionState.SignedIn? get() = state.value as? SessionState.SignedIn
    val activeRole: String? get() = signedIn?.activeRole

    fun start(session: SessionDto) {
        accessToken = session.accessToken
        val user = session.user.toDomain()
        _state.value = SessionState.SignedIn(user, online = true, activeRole = roleFor(user))
    }

    /** Desbloqueo con PIN sin conexión: se conoce al usuario, pero no hay token hasta reconectar. */
    fun startOffline(user: AuthUser) {
        accessToken = null
        _state.value = SessionState.SignedIn(user, online = false, activeRole = roleFor(user))
    }

    /** Cambia el rol de trabajo (usuarios con varios roles). Ignora roles que el usuario no tiene. */
    fun selectRole(role: String) {
        val current = signedIn ?: return
        if (role !in current.user.roles) return
        roleMemory.save(current.user.id, role)
        _state.value = current.copy(activeRole = role)
    }

    fun end() {
        accessToken = null
        _state.value = SessionState.SignedOut
    }

    private fun roleFor(user: AuthUser): String? =
        roleMemory.load(user.id)?.takeIf { it in user.roles } ?: Rbac.defaultRole(user.roles)
}

/** Dónde se recuerda el rol activo por usuario. */
interface RoleMemory {
    fun load(userId: String): String?
    fun save(userId: String, role: String)

    object None : RoleMemory {
        override fun load(userId: String): String? = null
        override fun save(userId: String, role: String) = Unit
    }
}
