package com.pagpa.escolar.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.pagpa.escolar.AppContainer
import com.pagpa.escolar.PagpaApplication
import com.pagpa.escolar.data.auth.SessionState
import com.pagpa.escolar.ui.components.TurnstileHost
import com.pagpa.escolar.ui.screens.HomeScreen
import com.pagpa.escolar.ui.screens.LoginRoute
import com.pagpa.escolar.ui.screens.ModuleScreen
import com.pagpa.escolar.ui.screens.SplashScreen
import kotlinx.coroutines.launch

object Routes {
    const val LOGIN = "login"
    const val HOME = "home"
    const val MODULE = "module/{moduleId}"
    fun module(id: String) = "module/$id"
}

/**
 * Raíz de la navegación, gobernada por la sesión:
 *  - Restaurando → splash (renueva la sesión con la cookie guardada).
 *  - Sin sesión → login. Si la sesión vence o se cierra estando dentro, vuelve al login.
 *  - Con sesión → inicio.
 */
@Composable
fun PagpaNavHost() {
    val container = (LocalContext.current.applicationContext as PagpaApplication).container
    val sessionState by container.session.state.collectAsState()

    LaunchedEffect(Unit) {
        if (container.session.state.value == SessionState.Restoring) {
            container.authRepository.restoreSession()
        }
    }

    if (sessionState == SessionState.Restoring) {
        SplashScreen()
        return
    }

    val navController = rememberNavController()
    // Se decide una sola vez, al salir del splash.
    val start = remember { if (sessionState is SessionState.SignedIn) Routes.HOME else Routes.LOGIN }

    // Sesión cerrada o vencida estando dentro de la app → volver al login.
    LaunchedEffect(sessionState) {
        if (sessionState == SessionState.SignedOut &&
            navController.currentDestination?.route != Routes.LOGIN
        ) {
            navController.navigateClearing(Routes.LOGIN)
        }
    }

    PagpaGraph(navController, start, container, sessionState)

    // Verificación Turnstile (WebView) cuando el login o la recuperación de clave la piden.
    container.turnstileWebView?.let { TurnstileHost(it) }
}

@Composable
private fun PagpaGraph(
    navController: NavHostController,
    start: String,
    container: AppContainer,
    sessionState: SessionState,
) {
    val scope = rememberCoroutineScope()

    NavHost(navController = navController, startDestination = start) {
        composable(Routes.LOGIN) {
            LoginRoute(onLoginSuccess = { navController.navigateClearing(Routes.HOME) })
        }
        composable(Routes.HOME) {
            val user = (sessionState as? SessionState.SignedIn)?.user
            HomeScreen(
                nombre = user?.firstName,
                rol = user?.roles?.firstOrNull(),
                onModuleClick = { navController.navigate(Routes.module(it.id)) },
                // El cambio de sesión a SignedOut lleva al login (ver LaunchedEffect arriba).
                onLogout = { scope.launch { container.authRepository.logout() } },
            )
        }
        composable(Routes.MODULE) { entry ->
            ModuleScreen(
                moduleId = entry.arguments?.getString("moduleId").orEmpty(),
                onBack = { navController.popBackStack() }
            )
        }
    }
}

/** Navega y borra todo el historial (no se puede "volver" al login ni al inicio anterior). */
private fun NavHostController.navigateClearing(route: String) {
    navigate(route) {
        popUpTo(graph.id) { inclusive = true }
        launchSingleTop = true
    }
}
