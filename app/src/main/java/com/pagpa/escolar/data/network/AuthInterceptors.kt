package com.pagpa.escolar.data.network

import com.pagpa.escolar.data.auth.AuthApi
import com.pagpa.escolar.data.auth.SessionManager
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route

/** Agrega `Authorization: Bearer <accessToken>` a las peticiones de los módulos (no a /auth). */
class BearerInterceptor(private val session: SessionManager) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val token = session.accessToken
        val request = if (token != null && chain.request().header(AUTHORIZATION) == null) {
            chain.request().newBuilder().header(AUTHORIZATION, "Bearer $token").build()
        } else {
            chain.request()
        }
        return chain.proceed(request)
    }
}

/**
 * Ante un 401, renueva el access token con la cookie de refresh y reintenta UNA vez.
 * Si la renovación falla, cierra la sesión (la UI vuelve al login).
 */
class TokenAuthenticator(
    private val session: SessionManager,
    private val authApi: () -> AuthApi,
    private val cookies: RefreshCookieJar,
    /** Para adoptar un `refreshToken` devuelto en el cuerpo (cliente móvil, contrato §1.1). */
    private val apiBaseUrl: okhttp3.HttpUrl? = null,
) : Authenticator {

    override fun authenticate(route: Route?, response: Response): Request? {
        if (response.request.header(RETRIED) != null) return null // ya se reintentó
        val failedToken = response.request.header(AUTHORIZATION)?.removePrefix("Bearer ")

        val newToken = synchronized(this) {
            val current = session.accessToken
            // Otro hilo ya renovó mientras esperábamos.
            if (current != null && current != failedToken) return@synchronized current
            val result = runCatching { authApi().refreshBlocking().execute() }.getOrNull()
            val body = result?.body()
            if (result?.isSuccessful == true && body?.success == true && body.data != null) {
                body.data.refreshToken?.let { t -> apiBaseUrl?.let { cookies.adoptBodyToken(t, it) } }
                session.start(body.data)
                body.data.accessToken
            } else {
                cookies.clear()
                session.end()
                null
            }
        } ?: return null

        return response.request.newBuilder()
            .header(AUTHORIZATION, "Bearer $newToken")
            .header(RETRIED, "1")
            .build()
    }

    private companion object {
        const val RETRIED = "X-Pagpa-Retried"
    }
}

private const val AUTHORIZATION = "Authorization"
