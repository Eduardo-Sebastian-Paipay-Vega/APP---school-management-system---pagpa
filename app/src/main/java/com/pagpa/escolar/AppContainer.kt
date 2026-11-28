package com.pagpa.escolar

import android.content.Context
import com.pagpa.escolar.data.auth.AuthApi
import com.pagpa.escolar.data.auth.AuthRepository
import com.pagpa.escolar.data.auth.SessionManager
import com.pagpa.escolar.data.auth.StaticTurnstileTokenProvider
import com.pagpa.escolar.data.auth.TurnstileTokenProvider
import com.pagpa.escolar.data.auth.WebViewTurnstileTokenProvider
import com.pagpa.escolar.data.network.BearerInterceptor
import com.pagpa.escolar.data.network.CookieStorage
import com.pagpa.escolar.data.network.PagpaJson
import com.pagpa.escolar.data.network.RefreshCookieJar
import com.pagpa.escolar.data.network.TokenAuthenticator
import com.pagpa.escolar.data.security.SecureStore
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit

/**
 * Contenedor de dependencias de la app (inyección manual, sin framework).
 * Una sola instancia, creada en [PagpaApplication].
 */
class AppContainer(context: Context) {

    private val secureStore = SecureStore(context)

    val session = SessionManager()

    private val cookieJar = RefreshCookieJar(object : CookieStorage {
        override fun load() = secureStore.get(KEY_REFRESH_COOKIE)
        override fun save(value: String?) = secureStore.put(KEY_REFRESH_COOKIE, value)
    })

    private val logging = HttpLoggingInterceptor().apply {
        // En debug se registran solo método, URL y código; nunca cuerpos ni cabeceras (contraseñas, tokens).
        level = if (BuildConfig.DEBUG) HttpLoggingInterceptor.Level.BASIC else HttpLoggingInterceptor.Level.NONE
    }

    /** Cliente base: cookie de refresh y tiempos de espera. Lo usan los endpoints de /auth. */
    private val baseClient = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .addInterceptor(logging)
        .build()

    private fun retrofit(client: OkHttpClient) = Retrofit.Builder()
        .baseUrl(BuildConfig.API_BASE_URL)
        .client(client)
        .addConverterFactory(PagpaJson.asConverterFactory("application/json".toMediaType()))
        .build()

    private val authApi: AuthApi = retrofit(baseClient).create(AuthApi::class.java)

    /**
     * Retrofit para los módulos (alumnos, notas…): agrega el Bearer y renueva el token ante un 401.
     * Uso: `container.api.create(AlumnosApi::class.java)`.
     */
    val api: Retrofit = retrofit(
        baseClient.newBuilder()
            .addInterceptor(BearerInterceptor(session))
            .authenticator(TokenAuthenticator(session, { authApi }, cookieJar))
            .build()
    )

    /**
     * Turnstile con el widget real en un WebView (`TurnstileHost` lo muestra). `null` si la compilación
     * usa un token fijo de prueba (`-Ppagpa.turnstileTestToken=...`).
     */
    val turnstileWebView: WebViewTurnstileTokenProvider? =
        if (BuildConfig.TURNSTILE_TEST_TOKEN.isBlank()) WebViewTurnstileTokenProvider(BuildConfig.TURNSTILE_PAGE_URL) else null

    private val turnstile: TurnstileTokenProvider =
        turnstileWebView ?: StaticTurnstileTokenProvider(BuildConfig.TURNSTILE_TEST_TOKEN)

    val authRepository = AuthRepository(
        api = authApi,
        session = session,
        cookies = cookieJar,
        turnstile = turnstile,
    )

    private companion object {
        const val KEY_REFRESH_COOKIE = "refresh_cookie"
    }
}
