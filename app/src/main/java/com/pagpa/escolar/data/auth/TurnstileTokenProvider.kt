package com.pagpa.escolar.data.auth

/**
 * Obtiene el token de Cloudflare Turnstile que exige el backend en login y recuperación
 * (`requireTurnstile` en backend/src/worker/security/turnstile.ts).
 *
 * PENDIENTE (producción): el backend valida que el token venga de un hostname de
 * TURNSTILE_HOSTNAMES (pagpa.org). La app nativa necesitará mostrar el widget en un WebView
 * servido desde ese dominio, o que el backend acepte otro mecanismo para clientes móviles.
 * Mientras tanto, en debug se usa el token de prueba público de Cloudflare.
 */
fun interface TurnstileTokenProvider {
    /** Devuelve el token, o `null` si no hay forma de obtenerlo. */
    suspend fun token(action: String): String?
}

/** Token fijo (debug: `XXXX.DUMMY.TOKEN.XXXX`, válido solo con la clave secreta de prueba). */
class StaticTurnstileTokenProvider(private val value: String) : TurnstileTokenProvider {
    override suspend fun token(action: String): String? = value.takeIf { it.isNotBlank() }
}
