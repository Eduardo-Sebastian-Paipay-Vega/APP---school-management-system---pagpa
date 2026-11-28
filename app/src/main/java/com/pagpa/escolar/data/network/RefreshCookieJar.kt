package com.pagpa.escolar.data.network

import kotlinx.serialization.Serializable
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl

/** Dónde se guarda la cookie (cifrada) entre arranques de la app. */
interface CookieStorage {
    fun load(): String?
    fun save(value: String?)
}

/**
 * Guarda SOLO la cookie `refreshToken` que emite `/api/v1/auth` (httpOnly, 7 días) y la persiste
 * cifrada para poder restaurar la sesión al reabrir la app. Cualquier otra cookie se ignora.
 */
class RefreshCookieJar(private val storage: CookieStorage) : CookieJar {

    @Volatile
    private var cookie: Cookie? = storage.load()?.let { decode(it) }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val refresh = cookies.lastOrNull { it.name == REFRESH_COOKIE } ?: return
        // El servidor borra la cookie enviando una ya vencida (logout / refresh inválido).
        if (refresh.expiresAt <= System.currentTimeMillis() || refresh.value.isEmpty()) {
            clear()
        } else {
            cookie = refresh
            storage.save(encode(refresh))
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val current = cookie ?: return emptyList()
        if (current.expiresAt <= System.currentTimeMillis()) {
            clear()
            return emptyList()
        }
        return if (current.matches(url)) listOf(current) else emptyList()
    }

    /** Hay una sesión guardada que se puede intentar renovar. */
    fun hasRefreshCookie(): Boolean = cookie?.let { it.expiresAt > System.currentTimeMillis() } == true

    fun clear() {
        cookie = null
        storage.save(null)
    }

    @Serializable
    private data class StoredCookie(
        val name: String,
        val value: String,
        val expiresAt: Long,
        val domain: String,
        val path: String,
        val secure: Boolean,
        val httpOnly: Boolean,
        val hostOnly: Boolean,
    )

    private fun encode(c: Cookie): String = PagpaJson.encodeToString(
        StoredCookie.serializer(),
        StoredCookie(c.name, c.value, c.expiresAt, c.domain, c.path, c.secure, c.httpOnly, c.hostOnly),
    )

    private fun decode(raw: String): Cookie? = runCatching {
        val s = PagpaJson.decodeFromString(StoredCookie.serializer(), raw)
        Cookie.Builder()
            .name(s.name)
            .value(s.value)
            .expiresAt(s.expiresAt)
            .path(s.path)
            .apply { if (s.hostOnly) hostOnlyDomain(s.domain) else domain(s.domain) }
            .apply { if (s.secure) secure() }
            .apply { if (s.httpOnly) httpOnly() }
            .build()
    }.getOrNull()

    companion object {
        const val REFRESH_COOKIE = "refreshToken"
    }
}
