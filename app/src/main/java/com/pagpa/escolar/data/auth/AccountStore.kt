package com.pagpa.escolar.data.auth

import com.pagpa.escolar.data.network.PagpaJson
import com.pagpa.escolar.data.security.SecretStorage

/**
 * Perfil de la última cuenta que inició sesión en el dispositivo (nombre, usuario, roles), cifrado.
 * Permite mostrar la pantalla de PIN, trabajar sin conexión y precargar el usuario al volver a pedir
 * la contraseña. No contiene tokens ni contraseñas.
 */
class AccountStore(private val storage: SecretStorage) {

    fun save(user: UserDto) = storage.put(KEY, PagpaJson.encodeToString(UserDto.serializer(), user))

    fun load(): AuthUser? = storage.get(KEY)?.let {
        runCatching { PagpaJson.decodeFromString(UserDto.serializer(), it).toDomain() }.getOrNull()
    }

    fun clear() = storage.put(KEY, null)

    private companion object {
        const val KEY = "account_profile"
    }
}
