package com.pagpa.escolar.data.auth

import kotlinx.serialization.Serializable

/** Cuerpo de `POST /api/v1/auth/login` (loginSchema en backend/src/worker/auth/routes.ts). */
@Serializable
data class LoginRequest(
    val identifier: String,
    val password: String,
    val codigoModular: String? = null,
    val turnstileToken: String? = null,
)

/** Cuerpo de `POST /api/v1/auth/forgot-password`. */
@Serializable
data class ForgotPasswordRequest(
    val identifier: String,
    val codigoModular: String? = null,
    val turnstileToken: String? = null,
)

/** `SessionData` del backend: `{ user, accessToken, expiresIn }`. */
@Serializable
data class SessionDto(
    val user: UserDto,
    val accessToken: String,
    val expiresIn: Int = 900,
)

/** `UserPayload` (backend/src/worker/auth/types.ts). */
@Serializable
data class UserDto(
    val id: String,
    val tenantId: String,
    val username: String,
    val fullName: String,
    val email: String? = null,
    val roles: List<String> = emptyList(),
    val permissions: List<String> = emptyList(),
)

@Serializable
data class MessageDto(val message: String = "")

/** Usuario autenticado, tal como lo usa la app. */
data class AuthUser(
    val id: String,
    val username: String,
    val fullName: String,
    val email: String?,
    val roles: List<String>,
    val permissions: Set<String>,
) {
    /** Primer nombre para saludos ("Hola, Ana"). */
    val firstName: String get() = fullName.trim().substringBefore(' ').ifBlank { username }

    fun hasPermission(permission: String) = permission in permissions
}

internal fun UserDto.toDomain() = AuthUser(
    id = id,
    username = username,
    fullName = fullName,
    email = email,
    roles = roles,
    permissions = permissions.toSet(),
)
