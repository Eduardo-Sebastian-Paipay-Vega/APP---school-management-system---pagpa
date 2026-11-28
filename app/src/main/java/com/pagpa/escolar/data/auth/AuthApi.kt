package com.pagpa.escolar.data.auth

import com.pagpa.escolar.data.network.ApiEnvelope
import retrofit2.Call
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST

/** Endpoints de `/api/v1/auth` del Worker (backend/src/worker/auth/routes.ts). */
interface AuthApi {

    @POST("api/v1/auth/login")
    suspend fun login(@Body body: LoginRequest): Response<ApiEnvelope<SessionDto>>

    /** Usa la cookie httpOnly `refreshToken`; rota la cookie y entrega un nuevo access token. */
    @POST("api/v1/auth/refresh-token")
    suspend fun refresh(): Response<ApiEnvelope<SessionDto>>

    /** Versión bloqueante para el `Authenticator` de OkHttp (corre en un hilo de red). */
    @POST("api/v1/auth/refresh-token")
    fun refreshBlocking(): Call<ApiEnvelope<SessionDto>>

    @POST("api/v1/auth/forgot-password")
    suspend fun forgotPassword(@Body body: ForgotPasswordRequest): Response<ApiEnvelope<MessageDto>>

    @GET("api/v1/auth/me")
    suspend fun me(@Header("Authorization") bearer: String): Response<ApiEnvelope<MeDto>>

    @POST("api/v1/auth/logout")
    suspend fun logout(@Header("Authorization") bearer: String): Response<ApiEnvelope<MessageDto>>
}

@kotlinx.serialization.Serializable
data class MeDto(val user: UserDto)
