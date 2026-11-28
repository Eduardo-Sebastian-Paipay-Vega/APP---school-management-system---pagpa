package com.pagpa.escolar.data.network

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Sobre común de todas las respuestas del backend (`backend/src/worker/http.ts`):
 * `{ success, data?, error?: { code, message }, timestamp }`.
 */
@Serializable
data class ApiEnvelope<T>(
    val success: Boolean = false,
    val data: T? = null,
    val error: ApiErrorDto? = null,
)

@Serializable
data class ApiErrorDto(
    val code: String = "UNKNOWN",
    val message: String = "",
)

/** JSON tolerante: el backend puede agregar campos nuevos sin romper la app. */
val PagpaJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = false
}

/** Error de API ya traducido a algo que la UI puede mostrar. */
sealed class ApiFailure(open val userMessage: String) {
    /** El servidor respondió con un error (`code` del backend, p. ej. UNAUTHENTICATED, RATE_LIMITED). */
    data class Server(val httpStatus: Int, val code: String, override val userMessage: String) : ApiFailure(userMessage)

    /** No hubo respuesta: sin internet, servidor caído o tiempo agotado. */
    data object Network : ApiFailure("No se pudo conectar con el servidor. Revisa tu conexión e inténtalo de nuevo.")

    /** Respuesta inesperada (JSON inválido, etc.). */
    data object Unexpected : ApiFailure("Ocurrió un error inesperado. Inténtalo de nuevo.")
}

/** Resultado de una operación remota. */
sealed interface ApiResult<out T> {
    data class Ok<T>(val value: T) : ApiResult<T>
    data class Fail(val failure: ApiFailure) : ApiResult<Nothing>
}
