package com.pagpa.escolar.data.network

import com.pagpa.escolar.data.auth.SessionManager
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Cabeceras de contexto del contrato (§1.1 y §7.1):
 *  - `X-Client-Platform: mobile` en todas las peticiones (también /auth): permite al backend entregar el
 *    refresh token en el cuerpo cuando publique esa variante;
 *  - `X-Tenant-Id` y `X-Active-Role` cuando hay sesión. El backend responde 403 TENANT_MISMATCH si el plantel
 *    no coincide y restringe roles/permisos al rol activo.
 *
 * [withSessionContext] = false para el cliente de /auth (el login no tiene tenant todavía).
 */
class ContextHeadersInterceptor(
    private val session: SessionManager?,
    private val withSessionContext: Boolean = true,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val builder = chain.request().newBuilder().header(CLIENT_PLATFORM, PLATFORM_MOBILE)
        if (withSessionContext) {
            session?.signedIn?.let { s ->
                builder.header(TENANT_ID, s.user.tenantId)
                s.activeRole?.let { builder.header(ACTIVE_ROLE, it) }
            }
        }
        return chain.proceed(builder.build())
    }

    companion object {
        const val CLIENT_PLATFORM = "X-Client-Platform"
        const val PLATFORM_MOBILE = "mobile"
        const val TENANT_ID = "X-Tenant-Id"
        const val ACTIVE_ROLE = "X-Active-Role"
    }
}
