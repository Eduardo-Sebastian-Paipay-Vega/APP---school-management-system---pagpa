package com.pagpa.escolar.data.auth

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** Resultado de pedir un token de Cloudflare Turnstile. */
sealed interface TurnstileOutcome {
    data class Token(val value: String) : TurnstileOutcome
    /** El usuario cerró la verificación. */
    data object Cancelled : TurnstileOutcome
    /** El widget falló (sin red, WebView no compatible, error de Cloudflare…). */
    data class Failed(val reason: String) : TurnstileOutcome
    /** Esta compilación no tiene cómo obtener tokens. */
    data object NotConfigured : TurnstileOutcome
}

/**
 * Entrega el token Turnstile que exige el backend en login y recuperación de contraseña.
 * `action` debe coincidir con `requireTurnstile(action)` del backend ("login", "forgot_password").
 */
fun interface TurnstileTokenProvider {
    suspend fun token(action: String): TurnstileOutcome
}

/** Token fijo (pruebas locales con la clave de prueba de Cloudflare, y tests). Vacío = no configurado. */
class StaticTurnstileTokenProvider(private val value: String) : TurnstileTokenProvider {
    override suspend fun token(action: String): TurnstileOutcome =
        if (value.isBlank()) TurnstileOutcome.NotConfigured else TurnstileOutcome.Token(value)
}

/**
 * Obtiene el token con el widget real, cargado en un WebView desde la página `/movil/turnstile` del sitio
 * (así el token sale emitido para el dominio que valida el backend).
 *
 * Esta clase solo coordina: publica la solicitud en [pending] y espera la respuesta. La UI
 * (`TurnstileHost`) muestra el WebView mientras haya una solicitud y llama a [complete].
 */
class WebViewTurnstileTokenProvider(
    /** URL absoluta de la página puente, sin parámetros. */
    val pageUrl: String,
    private val timeoutMillis: Long = 3 * 60_000L,
) : TurnstileTokenProvider {

    class Request internal constructor(val action: String, val url: String) {
        internal val result = CompletableDeferred<TurnstileOutcome>()
    }

    private val _pending = MutableStateFlow<Request?>(null)
    /** Solicitud en curso, o `null`. La UI muestra la verificación mientras no sea `null`. */
    val pending: StateFlow<Request?> = _pending.asStateFlow()

    private val mutex = Mutex()

    override suspend fun token(action: String): TurnstileOutcome = mutex.withLock {
        val request = Request(action, "$pageUrl?action=$action")
        _pending.value = request
        try {
            withTimeoutOrNull(timeoutMillis) { request.result.await() } ?: TurnstileOutcome.Failed("timeout")
        } finally {
            _pending.compareAndSet(request, null)
        }
    }

    /** La UI informa el resultado; las llamadas posteriores para la misma solicitud se ignoran. */
    fun complete(request: Request, outcome: TurnstileOutcome) {
        if (request.result.complete(outcome)) _pending.compareAndSet(request, null)
    }
}
