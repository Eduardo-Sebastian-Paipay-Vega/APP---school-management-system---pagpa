package com.pagpa.escolar.data.auth

import com.pagpa.escolar.data.network.ApiFailure
import com.pagpa.escolar.data.network.ApiResult
import com.pagpa.escolar.data.network.RefreshCookieJar
import com.pagpa.escolar.data.network.apiCall
import com.pagpa.escolar.data.security.PinStore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl

/**
 * Casos de uso de autenticación contra `/api/v1/auth`.
 * Mantiene sincronizados la sesión en memoria ([SessionManager]) y la cookie de refresh ([RefreshCookieJar]).
 */
class AuthRepository(
    private val api: AuthApi,
    private val session: SessionManager,
    private val cookies: RefreshCookieJar,
    private val turnstile: TurnstileTokenProvider,
    /** Perfil guardado de la cuenta del dispositivo (PIN y modo sin conexión). `null` en pruebas que no lo usan. */
    private val accounts: AccountStore? = null,
    private val pin: PinStore? = null,
    /** URL base del API: para adoptar un `refreshToken` que llegue en el cuerpo (cliente móvil). */
    private val apiBaseUrl: HttpUrl? = null,
    /** Auditoría local de MOBILE_LOGIN / SESSION_UNLOCK / MOBILE_LOGOUT (contrato §4.2). */
    private val audit: AuthAudit? = null,
) {
    private val refreshMutex = Mutex()

    /** Inicia sesión con usuario, correo o DNI. */
    suspend fun login(identifier: String, password: String): ApiResult<AuthUser> {
        val token = when (val t = turnstile.token(ACTION_LOGIN)) {
            is TurnstileOutcome.Token -> t.value
            else -> return ApiResult.Fail(t.toFailure())
        }
        return when (val r = apiCall { api.login(LoginRequest(identifier.trim(), password, turnstileToken = token)) }) {
            is ApiResult.Ok -> {
                // Otra persona entra en este teléfono: el PIN anterior no debe abrir su cuenta.
                if (accounts?.load()?.id?.let { it != r.value.user.id } == true) pin?.clear()
                accounts?.save(r.value.user)
                adoptBodyRefreshToken(r.value)
                session.start(r.value)
                audit?.record(AuthAudit.LOGIN, r.value.user.toDomain(), session.activeRole)
                ApiResult.Ok(r.value.user.toDomain())
            }
            is ApiResult.Fail -> r
        }
    }

    /**
     * Al abrir la app: si hay cookie de refresh guardada, renueva la sesión sin pedir clave.
     *
     * Sin red: con [allowOffline] (el usuario ya se desbloqueó con su PIN) entra en modo sin conexión con
     * el perfil guardado; si no, queda "cerrada" pero conserva la cookie para reintentar. Si el servidor
     * rechaza la sesión (venció por inactividad o se revocó) se vuelve al login; el PIN se conserva.
     */
    suspend fun restoreSession(allowOffline: Boolean = false) {
        if (!cookies.hasRefreshCookie()) {
            session.end()
            return
        }
        when (val r = refresh()) {
            is ApiResult.Ok -> Unit
            is ApiResult.Fail -> {
                val saved = accounts?.load()
                if (allowOffline && r.failure !is ApiFailure.Server && saved != null) session.startOffline(saved)
                else session.end()
            }
        }
    }

    /** El usuario se desbloqueó con su PIN (con o sin red): se audita SESSION_UNLOCK. */
    suspend fun recordUnlock() {
        session.currentUser?.let { audit?.record(AuthAudit.UNLOCK, it, session.activeRole) }
    }

    private fun adoptBodyRefreshToken(dto: SessionDto) {
        val token = dto.refreshToken ?: return
        apiBaseUrl?.let { cookies.adoptBodyToken(token, it) }
    }

    /** Cuenta guardada en el dispositivo (para precargar el usuario o mostrar su nombre). */
    fun savedAccount(): AuthUser? = accounts?.load()

    /** Renueva el access token. Serializado para que varias llamadas 401 simultáneas hagan un solo refresh. */
    suspend fun refresh(): ApiResult<SessionDto> = refreshMutex.withLock {
        when (val r = apiCall { api.refresh() }) {
            is ApiResult.Ok -> {
                accounts?.save(r.value.user)
                adoptBodyRefreshToken(r.value)
                session.start(r.value)
                r
            }
            is ApiResult.Fail -> {
                if (r.failure is ApiFailure.Server) cookies.clear() // refresh inválido o revocado
                r
            }
        }
    }

    /** Envía el correo de recuperación. El backend responde igual exista o no la cuenta. */
    suspend fun forgotPassword(identifier: String): ApiResult<String> {
        val token = when (val t = turnstile.token(ACTION_FORGOT)) {
            is TurnstileOutcome.Token -> t.value
            else -> return ApiResult.Fail(t.toFailure())
        }
        return when (val r = apiCall { api.forgotPassword(ForgotPasswordRequest(identifier.trim(), turnstileToken = token)) }) {
            is ApiResult.Ok -> ApiResult.Ok(r.value.message)
            is ApiResult.Fail -> r
        }
    }

    /**
     * Cierra la sesión en el servidor (revoca el refresh) y siempre limpia el estado local, incluidos el PIN
     * y el perfil guardado. También es el "olvidé mi PIN": luego hay que entrar con usuario y contraseña.
     * Las asistencias sin sincronizar NO se borran: se envían cuando esa misma cuenta vuelva a entrar.
     */
    suspend fun logout() {
        session.currentUser?.let { audit?.record(AuthAudit.LOGOUT, it, session.activeRole) }
        session.accessToken?.let { token -> apiCall { api.logout("Bearer $token") } }
        cookies.clear()
        pin?.clear()
        accounts?.clear()
        session.end()
    }

    private companion object {
        const val ACTION_LOGIN = "login"
        const val ACTION_FORGOT = "forgot_password"

        /** Errores locales de Turnstile (httpStatus 0: no hubo llamada al backend). */
        fun TurnstileOutcome.toFailure(): ApiFailure = when (this) {
            TurnstileOutcome.Cancelled -> ApiFailure.Server(
                0, "TURNSTILE_CANCELLED", "Completa la verificación de seguridad para continuar.",
            )
            is TurnstileOutcome.Failed -> ApiFailure.Server(
                0, "TURNSTILE_FAILED",
                "No se pudo completar la verificación de seguridad. Revisa tu conexión e inténtalo de nuevo.",
            )
            TurnstileOutcome.NotConfigured, is TurnstileOutcome.Token -> ApiFailure.Server(
                0, "TURNSTILE_NOT_CONFIGURED",
                "La verificación de seguridad aún no está disponible en esta versión de la app.",
            )
        }
    }
}

/** Registro de eventos de sesión en la auditoría local. */
fun interface AuthAudit {
    suspend fun record(accion: String, user: AuthUser, rolActivo: String?)

    companion object {
        const val LOGIN = "MOBILE_LOGIN"
        const val UNLOCK = "SESSION_UNLOCK"
        const val LOGOUT = "MOBILE_LOGOUT"
    }
}
