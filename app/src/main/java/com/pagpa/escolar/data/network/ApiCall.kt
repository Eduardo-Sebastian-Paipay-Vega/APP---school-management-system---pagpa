package com.pagpa.escolar.data.network

import kotlinx.coroutines.CancellationException
import retrofit2.Response
import java.io.IOException

/**
 * Ejecuta una llamada Retrofit y la convierte en [ApiResult], leyendo el sobre de error
 * del backend cuando la respuesta no es 2xx. Nunca lanza excepciones (salvo cancelación).
 */
suspend fun <T> apiCall(block: suspend () -> Response<ApiEnvelope<T>>): ApiResult<T> = try {
    val response = block()
    val body = response.body()
    if (response.isSuccessful && body?.success == true && body.data != null) {
        ApiResult.Ok(body.data)
    } else {
        ApiResult.Fail(response.toFailure())
    }
} catch (e: CancellationException) {
    throw e
} catch (_: IOException) {
    ApiResult.Fail(ApiFailure.Network)
} catch (_: Exception) {
    ApiResult.Fail(ApiFailure.Unexpected)
}

/** Lee `{ error: { code, message } }` del cuerpo de error; si no se puede, usa un mensaje genérico. */
fun Response<*>.toFailure(): ApiFailure {
    val raw = runCatching { errorBody()?.string() }.getOrNull()
    val error = raw?.let {
        runCatching { PagpaJson.decodeFromString(ApiEnvelope.serializer(ApiErrorDto.serializer()), it).error }.getOrNull()
    }
    val message = error?.message?.takeIf { it.isNotBlank() } ?: defaultMessage(code())
    return ApiFailure.Server(httpStatus = code(), code = error?.code ?: "HTTP_${code()}", userMessage = message)
}

private fun defaultMessage(status: Int) = when (status) {
    401 -> "Tu sesión no es válida. Inicia sesión nuevamente."
    403 -> "No tienes permiso para realizar esta acción."
    429 -> "Demasiados intentos. Espera un momento e inténtalo de nuevo."
    in 500..599 -> "El servicio no está disponible en este momento. Inténtalo más tarde."
    else -> "No se pudo completar la solicitud."
}
