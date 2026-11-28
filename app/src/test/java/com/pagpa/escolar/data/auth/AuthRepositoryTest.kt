package com.pagpa.escolar.data.auth

import com.pagpa.escolar.data.network.ApiFailure
import com.pagpa.escolar.data.network.ApiResult
import com.pagpa.escolar.data.network.BearerInterceptor
import com.pagpa.escolar.data.network.CookieStorage
import com.pagpa.escolar.data.network.PagpaJson
import com.pagpa.escolar.data.network.RefreshCookieJar
import com.pagpa.escolar.data.network.TokenAuthenticator
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/** Pruebas del flujo de sesión contra un servidor falso que imita /api/v1/auth del Worker. */
class AuthRepositoryTest {

    private lateinit var server: MockWebServer
    private lateinit var storage: MemoryStorage
    private lateinit var cookies: RefreshCookieJar
    private lateinit var session: SessionManager
    private lateinit var client: OkHttpClient
    private lateinit var api: AuthApi
    private lateinit var repo: AuthRepository

    private class MemoryStorage : CookieStorage {
        var value: String? = null
        override fun load() = value
        override fun save(value: String?) { this.value = value }
    }

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        storage = MemoryStorage()
        cookies = RefreshCookieJar(storage)
        session = SessionManager()
        client = OkHttpClient.Builder().cookieJar(cookies).build()
        api = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .client(client)
            .addConverterFactory(PagpaJson.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(AuthApi::class.java)
        repo = AuthRepository(api, session, cookies, StaticTurnstileTokenProvider("XXXX.DUMMY.TOKEN.XXXX"))
    }

    @After
    fun tearDown() = server.shutdown()

    private fun sessionJson(token: String, name: String = "Ana Quispe") = """
        {"success":true,"data":{"user":{"id":"u1","tenantId":"t1","username":"ana","fullName":"$name",
        "email":null,"roles":["SECRETARIA"],"permissions":["users:read"],"extra":"ignorado"},
        "accessToken":"$token","expiresIn":900},"timestamp":"2026-11-28T00:00:00Z"}
    """.trimIndent()

    private fun refreshCookie(value: String = "r1") =
        "refreshToken=$value; Max-Age=604800; Path=/api/v1/auth; HttpOnly; SameSite=Strict"

    @Test
    fun `login correcto inicia sesion, guarda la cookie y envia el token de Turnstile`() = runTest {
        server.enqueue(MockResponse().setBody(sessionJson("a1")).addHeader("Set-Cookie", refreshCookie()))

        val result = repo.login("  ana  ", "Clave1234")

        assertTrue(result is ApiResult.Ok)
        assertEquals("Ana", (result as ApiResult.Ok).value.firstName)
        assertEquals("a1", session.accessToken)
        assertTrue(session.state.value is SessionState.SignedIn)
        assertTrue(cookies.hasRefreshCookie())
        assertNotNull("la cookie debe persistirse", storage.value)

        val body = server.takeRequest().body.readUtf8()
        assertTrue(body.contains("\"identifier\":\"ana\""))
        assertTrue(body.contains("\"turnstileToken\":\"XXXX.DUMMY.TOKEN.XXXX\""))
    }

    @Test
    fun `credenciales incorrectas devuelven el mensaje del backend`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(401).setBody(
                """{"success":false,"error":{"code":"UNAUTHENTICATED","message":"Usuario o contraseña incorrectos."}}"""
            )
        )

        val result = repo.login("ana", "mala")

        val failure = (result as ApiResult.Fail).failure as ApiFailure.Server
        assertEquals("UNAUTHENTICATED", failure.code)
        assertEquals("Usuario o contraseña incorrectos.", failure.userMessage)
        assertNull(session.accessToken)
    }

    @Test
    fun `servidor caido se reporta como error de red`() = runTest {
        server.shutdown()
        val result = repo.login("ana", "Clave1234")
        assertEquals(ApiFailure.Network, (result as ApiResult.Fail).failure)
    }

    @Test
    fun `restaurar sesion usa la cookie guardada tras reiniciar la app`() = runTest {
        server.enqueue(MockResponse().setBody(sessionJson("a1")).addHeader("Set-Cookie", refreshCookie("r1")))
        repo.login("ana", "Clave1234")
        server.takeRequest()

        // "Reinicio": memoria vacía, pero la cookie cifrada sigue en el almacenamiento.
        val session2 = SessionManager()
        val cookies2 = RefreshCookieJar(storage)
        val client2 = client.newBuilder().cookieJar(cookies2).build()
        val api2 = Retrofit.Builder().baseUrl(server.url("/")).client(client2)
            .addConverterFactory(PagpaJson.asConverterFactory("application/json".toMediaType()))
            .build().create(AuthApi::class.java)
        val repo2 = AuthRepository(api2, session2, cookies2, StaticTurnstileTokenProvider("t"))

        server.enqueue(MockResponse().setBody(sessionJson("a2")).addHeader("Set-Cookie", refreshCookie("r2")))
        repo2.restoreSession()

        val request = server.takeRequest()
        assertEquals("/api/v1/auth/refresh-token", request.path)
        assertEquals("refreshToken=r1", request.getHeader("Cookie"))
        assertEquals("a2", session2.accessToken)
    }

    @Test
    fun `sin cookie guardada no se llama al servidor y queda sin sesion`() = runTest {
        repo.restoreSession()
        assertEquals(0, server.requestCount)
        assertEquals(SessionState.SignedOut, session.state.value)
    }

    @Test
    fun `refresh rechazado borra la cookie`() = runTest {
        server.enqueue(MockResponse().setBody(sessionJson("a1")).addHeader("Set-Cookie", refreshCookie()))
        repo.login("ana", "Clave1234")
        server.enqueue(
            MockResponse().setResponseCode(401)
                .setBody("""{"success":false,"error":{"code":"UNAUTHENTICATED","message":"Inicie sesión nuevamente."}}""")
        )

        repo.restoreSession()

        assertFalse(cookies.hasRefreshCookie())
        assertNull(storage.value)
        assertEquals(SessionState.SignedOut, session.state.value)
    }

    @Test
    fun `logout avisa al servidor con el Bearer y limpia todo`() = runTest {
        server.enqueue(MockResponse().setBody(sessionJson("a1")).addHeader("Set-Cookie", refreshCookie()))
        repo.login("ana", "Clave1234")
        server.takeRequest()
        server.enqueue(MockResponse().setBody("""{"success":true,"data":{"message":"Sesión cerrada."}}"""))

        repo.logout()

        val request = server.takeRequest()
        assertEquals("/api/v1/auth/logout", request.path)
        assertEquals("Bearer a1", request.getHeader("Authorization"))
        assertFalse(cookies.hasRefreshCookie())
        assertEquals(SessionState.SignedOut, session.state.value)
    }

    @Test
    fun `un 401 en un modulo renueva el token y reintenta una vez`() = runTest {
        server.enqueue(MockResponse().setBody(sessionJson("viejo")).addHeader("Set-Cookie", refreshCookie()))
        repo.login("ana", "Clave1234")
        server.takeRequest()

        val modulos = client.newBuilder()
            .addInterceptor(BearerInterceptor(session))
            .authenticator(TokenAuthenticator(session, { api }, cookies))
            .build()
        server.enqueue(MockResponse().setResponseCode(401))                         // token vencido
        server.enqueue(MockResponse().setBody(sessionJson("nuevo")).addHeader("Set-Cookie", refreshCookie("r2")))
        server.enqueue(MockResponse().setBody("""{"success":true,"data":[]}"""))     // reintento OK

        val response = modulos.newCall(Request.Builder().url(server.url("/api/v1/students")).build()).execute()

        assertEquals(200, response.code)
        assertEquals("Bearer viejo", server.takeRequest().getHeader("Authorization"))
        assertEquals("/api/v1/auth/refresh-token", server.takeRequest().path)
        assertEquals("Bearer nuevo", server.takeRequest().getHeader("Authorization"))
        assertEquals("nuevo", session.accessToken)
    }

    @Test
    fun `verificacion cancelada no llama al servidor`() = runTest {
        val webView = WebViewTurnstileTokenProvider("https://pagpa.org/movil/turnstile")
        val repo2 = AuthRepository(api, session, cookies, webView)

        val login = async { repo2.login("ana", "Clave1234") }
        val request = webView.pending.first { it != null }!!
        assertEquals("https://pagpa.org/movil/turnstile?action=login", request.url)
        webView.complete(request, TurnstileOutcome.Cancelled)

        val failure = (login.await() as ApiResult.Fail).failure as ApiFailure.Server
        assertEquals("TURNSTILE_CANCELLED", failure.code)
        assertNull(webView.pending.value)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `token del WebView se envia al backend`() = runTest {
        val webView = WebViewTurnstileTokenProvider("https://pagpa.org/movil/turnstile")
        val repo2 = AuthRepository(api, session, cookies, webView)
        server.enqueue(MockResponse().setBody(sessionJson("a1")).addHeader("Set-Cookie", refreshCookie()))

        val login = async { repo2.forgotPassword("ana").let { repo2.login("ana", "Clave1234") } }
        val forgot = webView.pending.first { it != null }!!
        assertEquals("forgot_password", forgot.action)
        webView.complete(forgot, TurnstileOutcome.Failed("network"))
        val loginReq = webView.pending.first { it != null && it !== forgot }!!
        webView.complete(loginReq, TurnstileOutcome.Token("tok-real"))

        assertTrue(login.await() is ApiResult.Ok)
        assertEquals(1, server.requestCount) // forgot falló antes de llamar al servidor
        assertTrue(server.takeRequest().body.readUtf8().contains("\"turnstileToken\":\"tok-real\""))
    }
}
