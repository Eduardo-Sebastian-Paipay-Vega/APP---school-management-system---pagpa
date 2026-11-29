package com.pagpa.escolar

import android.content.Context
import com.pagpa.escolar.data.attendance.AcademicAttendanceRepository
import com.pagpa.escolar.data.attendance.AttendanceApi
import com.pagpa.escolar.data.attendance.EncryptedFileQueueStorage
import com.pagpa.escolar.data.attendance.PendingAttendanceQueue
import com.pagpa.escolar.data.attendance.StudentStatusUpdater
import com.pagpa.escolar.data.audit.AuditLogger
import com.pagpa.escolar.data.auth.AccountStore
import com.pagpa.escolar.data.auth.AuthApi
import com.pagpa.escolar.data.auth.AuthRepository
import com.pagpa.escolar.data.auth.RoleMemory
import com.pagpa.escolar.data.auth.SessionManager
import com.pagpa.escolar.data.auth.StaticTurnstileTokenProvider
import com.pagpa.escolar.data.auth.TurnstileTokenProvider
import com.pagpa.escolar.data.auth.WebViewTurnstileTokenProvider
import com.pagpa.escolar.data.gate.GateRepository
import com.pagpa.escolar.data.local.DeviceIdentity
import com.pagpa.escolar.data.local.FieldCipher
import com.pagpa.escolar.data.local.LocalClock
import com.pagpa.escolar.data.local.Outbox
import com.pagpa.escolar.data.local.PagpaDatabase
import com.pagpa.escolar.data.network.BearerInterceptor
import com.pagpa.escolar.data.network.ContextHeadersInterceptor
import com.pagpa.escolar.data.network.CookieStorage
import com.pagpa.escolar.data.network.PagpaJson
import com.pagpa.escolar.data.network.RefreshCookieJar
import com.pagpa.escolar.data.network.TokenAuthenticator
import com.pagpa.escolar.data.remote.AcademicsApi
import com.pagpa.escolar.data.remote.AttendanceRecordsApi
import com.pagpa.escolar.data.remote.GateApi
import com.pagpa.escolar.data.remote.GradesApi
import com.pagpa.escolar.data.remote.ObservationsApi
import com.pagpa.escolar.data.remote.SyncApi
import com.pagpa.escolar.data.reports.ReportExporter
import com.pagpa.escolar.data.reports.ReportRepository
import com.pagpa.escolar.data.security.PinStore
import com.pagpa.escolar.data.security.SecretStorage
import com.pagpa.escolar.data.security.SecureStore
import com.pagpa.escolar.data.students.StudentRecordRepository
import com.pagpa.escolar.data.sync.ConnectivityObserver
import com.pagpa.escolar.data.sync.LegacyQueueMigrator
import com.pagpa.escolar.data.sync.SyncCoordinator
import com.pagpa.escolar.data.sync.SyncEngine
import com.pagpa.escolar.data.sync.SyncWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.HttpUrl.Companion.toHttpUrl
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

    private val appContext = context.applicationContext
    private val secureStore = SecureStore(context)

    /** Alcance de la app para sincronizaciones que no dependen de una pantalla. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val secrets = object : SecretStorage {
        override fun get(key: String) = secureStore.get(key)
        override fun put(key: String, value: String?) = secureStore.put(key, value)
    }

    /** PIN local de acceso rápido (nunca sale del teléfono). */
    val pinStore = PinStore(secrets)

    private val accountStore = AccountStore(secrets)

    val session = SessionManager(object : RoleMemory {
        override fun load(userId: String) = secrets.get("active_role:$userId")
        override fun save(userId: String, role: String) = secrets.put("active_role:$userId", role)
    })

    private val cookieJar = RefreshCookieJar(object : CookieStorage {
        override fun load() = secureStore.get(KEY_REFRESH_COOKIE)
        override fun save(value: String?) = secureStore.put(KEY_REFRESH_COOKIE, value)
    })

    private val apiBaseUrl = BuildConfig.API_BASE_URL.toHttpUrl()

    private val logging = HttpLoggingInterceptor().apply {
        // En debug se registran solo método, URL y código; nunca cuerpos ni cabeceras (contraseñas, tokens).
        level = if (BuildConfig.DEBUG) HttpLoggingInterceptor.Level.BASIC else HttpLoggingInterceptor.Level.NONE
    }

    /** Cliente base: cookie de refresh, `X-Client-Platform` y tiempos de espera. Lo usan los endpoints de /auth. */
    private val baseClient = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .addInterceptor(ContextHeadersInterceptor(session, withSessionContext = false))
        .addInterceptor(logging)
        .build()

    private fun retrofit(client: OkHttpClient) = Retrofit.Builder()
        .baseUrl(BuildConfig.API_BASE_URL)
        .client(client)
        .addConverterFactory(PagpaJson.asConverterFactory("application/json".toMediaType()))
        .build()

    private val authApi: AuthApi = retrofit(baseClient).create(AuthApi::class.java)

    /**
     * Retrofit para los módulos: Bearer + `X-Tenant-Id` + `X-Active-Role`, y renovación del token ante un 401.
     */
    val api: Retrofit = retrofit(
        baseClient.newBuilder()
            .addInterceptor(ContextHeadersInterceptor(session))
            .addInterceptor(BearerInterceptor(session))
            .authenticator(TokenAuthenticator(session, { authApi }, cookieJar, apiBaseUrl))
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

    // ── Local-First (contrato §3) ─────────────────────────────────────────

    val database: PagpaDatabase = PagpaDatabase.build(context)
    val clock = LocalClock()
    private val device = DeviceIdentity(secrets)
    private val cipher = object : FieldCipher {
        override fun encrypt(plain: String) = secureStore.encrypt(plain)
        override fun decrypt(stored: String) = secureStore.decrypt(stored)
    }
    private val outbox = Outbox(database, cipher, device, clock)
    val auditLogger = AuditLogger(database, outbox, clock)
    private val statusUpdater = StudentStatusUpdater(database, auditLogger, outbox, clock)

    val authRepository = AuthRepository(
        api = authApi,
        session = session,
        cookies = cookieJar,
        turnstile = turnstile,
        accounts = accountStore,
        pin = pinStore,
        apiBaseUrl = apiBaseUrl,
        audit = auditLogger.authAudit(),
    )

    private val attendanceApi = api.create(AttendanceApi::class.java)
    private val recordsApi = api.create(AttendanceRecordsApi::class.java)
    private val academicsApi = api.create(AcademicsApi::class.java)

    val connectivity = ConnectivityObserver(context)

    val syncEngine = SyncEngine(
        db = database,
        outbox = outbox,
        session = session,
        syncApi = api.create(SyncApi::class.java),
        attendanceApi = attendanceApi,
        recordsApi = recordsApi,
        academicsApi = academicsApi,
        clock = clock,
        refreshSession = { authRepository.refresh() },
    )

    val sync = SyncCoordinator(syncEngine, appScope) { SyncWorker.schedule(appContext) }

    /** Cola cifrada de la versión 0.1, solo para migrarla a SQLite. */
    val legacyMigrator = LegacyQueueMigrator(
        PendingAttendanceQueue(EncryptedFileQueueStorage(context, secureStore)), database, outbox,
    )

    val gateRepository = GateRepository(
        db = database, outbox = outbox, audit = auditLogger, session = session, attendanceApi = attendanceApi,
        gateApi = api.create(GateApi::class.java), cipher = cipher, clock = clock, onCaptured = sync::captured,
    )

    val academicAttendance = AcademicAttendanceRepository(
        db = database, outbox = outbox, audit = auditLogger, status = statusUpdater, session = session,
        engine = syncEngine, clock = clock, onCaptured = sync::captured,
    )

    val studentRecords = StudentRecordRepository(
        db = database, outbox = outbox, audit = auditLogger, status = statusUpdater, session = session,
        gradesApi = api.create(GradesApi::class.java), observationsApi = api.create(ObservationsApi::class.java),
        recordsApi = recordsApi, clock = clock, onCaptured = sync::captured,
    )

    val reportExporter = ReportExporter(context)
    val reports = ReportRepository(database, auditLogger, session, clock) { reportExporter.workDir }

    /** Llamadas de `/attendance/internships` (practicantes). */
    val internshipApi: AttendanceRecordsApi get() = recordsApi

    init {
        connectivity.onReconnect { sync.syncNow() }
        SyncWorker.schedulePeriodic(appContext)
    }

    private companion object {
        const val KEY_REFRESH_COOKIE = "refresh_cookie"
    }
}
