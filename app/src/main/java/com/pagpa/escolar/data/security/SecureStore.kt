package com.pagpa.escolar.data.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Almacén de texto cifrado con AES-256-GCM. La clave vive en el Android Keystore (no se puede
 * extraer del dispositivo) y solo los datos cifrados se guardan en SharedPreferences.
 *
 * Se usa para el refresh token, el hash del PIN, el perfil guardado y la cola de asistencia offline. El access token NUNCA se persiste: vive solo en memoria
 * (recomendación de AUDITORIA_ARQUITECTURA_WEB_MOBILE_OFFLINE.md §9).
 */
class SecureStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Escribe de forma síncrona (`commit`): un contador de intentos no se puede perder matando la app. */
    fun put(key: String, value: String?) {
        if (value == null) {
            prefs.edit().remove(key).commit()
            return
        }
        prefs.edit().putString(key, encrypt(value)).commit()
    }

    fun get(key: String): String? {
        val stored = prefs.getString(key, null) ?: return null
        return decrypt(stored) ?: run {
            // Clave rotada o dato corrupto: se descarta y el usuario vuelve a iniciar sesión.
            put(key, null)
            null
        }
    }

    /** Cifra un texto con la clave del Keystore. Resultado: Base64(IV + datos cifrados). */
    fun encrypt(value: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, secretKey()) }
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv + encrypted, Base64.NO_WRAP)
    }

    /** Descifra lo producido por [encrypt]; `null` si la clave cambió o el dato está dañado. */
    fun decrypt(stored: String): String? = try {
        val packed = Base64.decode(stored, Base64.NO_WRAP)
        val iv = packed.copyOfRange(0, IV_BYTES)
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(TAG_BITS, iv))
        }
        String(cipher.doFinal(packed, IV_BYTES, packed.size - IV_BYTES), Charsets.UTF_8)
    } catch (_: Exception) {
        null
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE).apply {
            init(
                KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
        }.generateKey()
    }

    private companion object {
        const val PREFS_NAME = "pagpa_secure"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "pagpa_session_key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}
