package com.pagpa.escolar.data.auth

import com.pagpa.escolar.data.network.ApiFailure
import com.pagpa.escolar.data.network.ApiResult
import com.pagpa.escolar.data.network.RefreshCookieJar
import com.pagpa.escolar.data.network.apiCall
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Casos de uso de autenticación contra `/api/v1/auth`.
 * Mantiene sincronizados la sesión en memoria ([SessionManager]) y la cookie de refresh ([RefreshCookieJar]).
 */
class AuthRepository(
    private val api: AuthApi,
    private val session: SessionManager,
    private val cookies: RefreshCookieJar,
    private val turnstile: TurnstileTokenProvider,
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
                session.start(r.value)
                ApiResult.Ok(r.value.user.toDomain())
            }
            is ApiResult.Fail -> r
        }
    }

    /**
     * Al abrir la app: si hay cookie de refresh guardada, renueva la sesión sin pedir clave.
     * Sin red se queda en "cerrada" pero conserva la cookie para reintentar en el próximo arranque.
     */
    suspend fun restoreSession() {
        if (!cookies.hasRefreshCookie()) {
            session.end()
            return
        }
        when (val r = refresh()) {
            is ApiResult.Ok -> Unit
            is ApiResult.Fail -> session.end()
        }
    }

    /** Renueva el access token. Serializado para que varias llamadas 401 simultáneas hagan un solo refresh. */
    suspend fun refresh(): ApiResult<SessionDto> = refreshMutex.withLock {
        when (val r = apiCall { api.refresh() }) {
            is ApiResult.Ok -> {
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

    /** Cierra la sesión en el servidor (revoca el refresh) y siempre limpia el estado local. */
    suspend fun logout() {
        session.accessToken?.let { token -> apiCall { api.logout("Bearer $token") } }
        cookies.clear()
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
