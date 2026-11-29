package com.pagpa.escolar.ui.navigation

import android.os.SystemClock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.pagpa.escolar.AppContainer
import com.pagpa.escolar.PagpaApplication
import com.pagpa.escolar.data.auth.Feature
import com.pagpa.escolar.data.auth.Rbac
import com.pagpa.escolar.data.auth.SessionState
import com.pagpa.escolar.data.local.operator
import com.pagpa.escolar.ui.components.TurnstileHost
import com.pagpa.escolar.ui.screens.AttendanceBoardRoute
import com.pagpa.escolar.ui.screens.GateRoute
import com.pagpa.escolar.ui.screens.HomeScreen
import com.pagpa.escolar.ui.screens.InternshipRoute
import com.pagpa.escolar.ui.screens.LoginRoute
import com.pagpa.escolar.ui.screens.PinSetupRoute
import com.pagpa.escolar.ui.screens.PinUnlockRoute
import com.pagpa.escolar.ui.screens.ReportsRoute
import com.pagpa.escolar.ui.screens.SchoolModule
import com.pagpa.escolar.ui.screens.SplashScreen
import com.pagpa.escolar.ui.screens.StudentRecordRoute
import com.pagpa.escolar.ui.screens.StudentsRoute
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

object Routes {
    const val LOGIN = "login"
    const val PIN_SETUP = "pin/crear"
    const val HOME = "home"
    const val GATE = "puerta"
    const val ATTENDANCE = "asistencia"
    const val STUDENTS = "alumnos"
    const val FAMILY = "familia"
    const val INTERNSHIP = "practicas"
    const val REPORTS = "reportes"
    const val STUDENT = "alumno/{matriculaId}"
    fun student(matriculaId: String) = "alumno/$matriculaId"

    fun of(module: SchoolModule) = when (module) {
        SchoolModule.PUERTA -> GATE
        SchoolModule.ASISTENCIA -> ATTENDANCE
        SchoolModule.ALUMNOS -> STUDENTS
        SchoolModule.FAMILIA -> FAMILY
        SchoolModule.PRACTICAS -> INTERNSHIP
        SchoolModule.REPORTES -> REPORTS
    }
}

/** Tiempo en segundo plano tras el cual se vuelve a pedir el PIN. */
private const val RELOCK_AFTER_MS = 5 * 60_000L

/** Qué mostrar en el login cuando se llega desde el PIN. */
private data class LoginHint(val usuario: String, val aviso: String?, val recuperar: Boolean = false)

/**
 * Raíz de la navegación:
 *  1. Con PIN registrado, primero la pantalla de PIN (al abrir la app y al volver tras [RELOCK_AFTER_MS]).
 *     Mientras tanto la sesión se restaura en segundo plano; sin red se entra en modo sin conexión.
 *  2. Restaurando → splash. Sin sesión → login. Con sesión → crear PIN (si falta) o inicio.
 *  3. Si la sesión vence o se cierra estando dentro, vuelve al login (el PIN se conserva salvo al cerrar sesión).
 */
@Composable
fun PagpaNavHost() {
    val container = (LocalContext.current.applicationContext as PagpaApplication).container
    val sessionState by container.session.state.collectAsState()
    val hasPin by container.pinStore.hasPin.collectAsState()
    val scope = rememberCoroutineScope()

    var bloqueada by rememberSaveable {
        mutableStateOf(container.pinStore.hasPin.value && container.authRepository.savedAccount() != null)
    }
    var hint by remember { mutableStateOf<LoginHint?>(null) }

    LaunchedEffect(Unit) {
        if (container.session.state.value == SessionState.Restoring) {
            container.authRepository.restoreSession(allowOffline = container.pinStore.hasPin.value)
        }
    }

    // Volver a pedir el PIN si la app estuvo en segundo plano más de 5 minutos.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        var enFondoDesde = 0L
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> enFondoDesde = SystemClock.elapsedRealtime()
                Lifecycle.Event.ON_START -> if (enFondoDesde > 0 &&
                    SystemClock.elapsedRealtime() - enFondoDesde > RELOCK_AFTER_MS &&
                    container.pinStore.hasPin.value && container.session.state.value is SessionState.SignedIn
                ) bloqueada = true
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Al entrar: migrar la cola antigua (v0.1) a SQLite y, con conexión, enviar lo pendiente y bajar el padrón.
    val signedUserId = (sessionState as? SessionState.SignedIn)?.user?.id
    val signedOnline = (sessionState as? SessionState.SignedIn)?.online == true
    LaunchedEffect(signedUserId, signedOnline) {
        if (signedUserId == null) return@LaunchedEffect
        hint = null
        container.session.operator()?.let { runCatching { container.legacyMigrator.migrate(it) } }
        if (signedOnline) container.sync.syncNow()
    }

    if (bloqueada) {
        val cuenta = container.authRepository.savedAccount()
        // Olvidó el PIN o lo bloqueó: se borra todo lo local y se entra con usuario y contraseña.
        val reiniciar = { aviso: String, recuperar: Boolean ->
            val usuario = cuenta?.username.orEmpty()
            scope.launch {
                container.authRepository.logout()
                hint = LoginHint(usuario, aviso, recuperar)
                bloqueada = false
            }
            Unit
        }
        PinUnlockRoute(
            nombre = cuenta?.firstName,
            onUnlocked = {
                bloqueada = false
                scope.launch { container.authRepository.recordUnlock() }
            },
            onPinBorrado = { reiniciar("Demasiados intentos. Por seguridad, ingresa con tu usuario y contraseña.", false) },
            onUsarContrasena = { reiniciar("Ingresa con tu contraseña para crear un PIN nuevo.", false) },
            onRecuperarContrasena = { reiniciar("", true) },
        )
        container.turnstileWebView?.let { TurnstileHost(it) }
        return
    }

    if (sessionState == SessionState.Restoring) {
        SplashScreen()
        return
    }

    val navController = rememberNavController()
    // Se decide una sola vez, al salir del splash.
    val start = remember {
        when {
            sessionState !is SessionState.SignedIn -> Routes.LOGIN
            hasPin -> Routes.HOME
            else -> Routes.PIN_SETUP
        }
    }

    // Sesión cerrada o vencida estando dentro de la app → volver al login.
    LaunchedEffect(sessionState) {
        if (sessionState == SessionState.SignedOut &&
            navController.currentDestination?.route != Routes.LOGIN
        ) {
            navController.navigateClearing(Routes.LOGIN)
        }
    }

    PagpaGraph(navController, start, container, sessionState, hint?.takeIf { sessionState == SessionState.SignedOut })

    // Verificación Turnstile (WebView) cuando el login o la recuperación de clave la piden.
    container.turnstileWebView?.let { TurnstileHost(it) }
}

@Composable
private fun PagpaGraph(
    navController: NavHostController,
    start: String,
    container: AppContainer,
    sessionState: SessionState,
    hint: LoginHint?,
) {
    val scope = rememberCoroutineScope()

    NavHost(navController = navController, startDestination = start) {
        composable(Routes.LOGIN) {
            // Sin hint pero con PIN: la sesión del servidor venció (30 min sin uso); el PIN se conserva.
            val guardada = container.authRepository.savedAccount()
            val vencida = hint == null && guardada != null && container.pinStore.hasPin.value
            LoginRoute(
                onLoginSuccess = {
                    navController.navigateClearing(if (container.pinStore.hasPin.value) Routes.HOME else Routes.PIN_SETUP)
                },
                usuarioInicial = hint?.usuario ?: guardada?.username.orEmpty(),
                aviso = hint?.aviso?.takeIf { it.isNotBlank() }
                    ?: if (vencida) "Tu sesión se cerró por inactividad. Ingresa tu contraseña; tu PIN se mantiene." else null,
                recuperarAlAbrir = hint?.recuperar == true,
            )
        }
        composable(Routes.PIN_SETUP) {
            PinSetupRoute(onDone = { navController.navigateClearing(Routes.HOME) })
        }
        composable(Routes.HOME) {
            val signedIn = sessionState as? SessionState.SignedIn
            val user = signedIn?.user
            var confirmarSalida by remember { mutableStateOf(false) }
            HomeScreen(
                modules = SchoolModule.visibleFor(signedIn?.features.orEmpty()),
                nombre = user?.firstName,
                rol = signedIn?.activeRole ?: user?.roles?.firstOrNull(),
                roles = user?.roles.orEmpty(),
                onSelectRole = { container.session.selectRole(it) },
                enLinea = signedIn?.online != false,
                onReintentarConexion = { scope.launch { container.authRepository.restoreSession(allowOffline = true) } },
                onModuleClick = { module -> navController.navigate(Routes.of(module)) },
                onLogout = { confirmarSalida = true },
            )
            if (confirmarSalida) {
                var pendientes by remember { mutableStateOf(0) }
                LaunchedEffect(user?.id) { pendientes = user?.let { container.syncEngine.pendingCount(it.id).first() } ?: 0 }
                AlertDialog(
                    onDismissRequest = { confirmarSalida = false },
                    title = { Text("¿Cerrar sesión?") },
                    text = {
                        Text(
                            buildString {
                                append("Se borrará tu PIN de este teléfono y tendrás que ingresar con tu contraseña.")
                                if (pendientes > 0) {
                                    append(" Tienes $pendientes registros sin enviar: se conservan en el teléfono y se enviarán cuando vuelvas a entrar con esta cuenta.")
                                }
                            },
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            confirmarSalida = false
                            // El cambio de sesión a SignedOut lleva al login (ver LaunchedEffect arriba).
                            scope.launch { container.authRepository.logout() }
                        }) { Text("Cerrar sesión") }
                    },
                    dismissButton = { TextButton(onClick = { confirmarSalida = false }) { Text("Cancelar") } },
                )
            }
        }
        val signedIn = sessionState as? SessionState.SignedIn
        val can: (Feature) -> Boolean = { signedIn?.can(it) == true }
        val back: () -> Unit = { navController.popBackStack() }
        val openStudent: (String) -> Unit = { navController.navigate(Routes.student(it)) }
        composable(Routes.GATE) {
            if (can(Feature.GATE_SCAN)) GateRoute(onBack = back, puedeVisitantes = can(Feature.GATE_VISITORS)) else Denied(back)
        }
        composable(Routes.ATTENDANCE) {
            if (can(Feature.ACADEMIC_ATTENDANCE)) {
                AttendanceBoardRoute(onBack = back, puedeJustificar = can(Feature.JUSTIFY_ATTENDANCE), onOpenStudent = openStudent)
            } else Denied(back)
        }
        composable(Routes.STUDENTS) {
            if (can(Feature.STUDENT_RECORDS)) StudentsRoute(onBack = back, onOpen = openStudent) else Denied(back)
        }
        composable(Routes.FAMILY) {
            if (can(Feature.FAMILY_VIEW)) StudentsRoute(onBack = back, onOpen = openStudent, titulo = "Mis estudiantes") else Denied(back)
        }
        composable(Routes.STUDENT) { entry ->
            // Familia/alumno: solo lectura (notas publicadas y observaciones visibles para el apoderado).
            val familia = Rbac.isFamilyScope(signedIn?.activeRole) || !can(Feature.STUDENT_RECORDS)
            if (can(Feature.STUDENT_RECORDS) || can(Feature.FAMILY_VIEW)) {
                StudentRecordRoute(
                    matriculaId = entry.arguments?.getString("matriculaId").orEmpty(),
                    onBack = back,
                    soloLectura = familia,
                    puedeCambiarEstado = can(Feature.STUDENT_RECORDS) && can(Feature.ACADEMIC_ATTENDANCE),
                    puedeCambiarMatricula = can(Feature.ENROLLMENT_STATUS),
                    puedeVerNotas = can(Feature.GRADES_READ),
                    puedeVerObservaciones = can(Feature.OBSERVATIONS_READ),
                    puedeEscribirObservaciones = can(Feature.OBSERVATIONS_WRITE),
                )
            } else Denied(back)
        }
        composable(Routes.INTERNSHIP) {
            if (can(Feature.INTERNSHIP)) InternshipRoute(onBack = back) else Denied(back)
        }
        composable(Routes.REPORTS) {
            if (can(Feature.EXPORT_REPORTS)) {
                ReportsRoute(onBack = back, puedeAuditoria = can(Feature.AUDIT_REPORT), puedePuerta = can(Feature.GATE_SCAN))
            } else Denied(back)
        }
    }
}

/** Ruta abierta sin permiso para el rol activo (p. ej. tras cambiar de rol): se vuelve atrás. */
@Composable
private fun Denied(onBack: () -> Unit) {
    LaunchedEffect(Unit) { onBack() }
}

/** Navega y borra todo el historial (no se puede "volver" al login ni al inicio anterior). */
private fun NavHostController.navigateClearing(route: String) {
    navigate(route) {
        popUpTo(graph.id) { inclusive = true }
        launchSingleTop = true
    }
}
