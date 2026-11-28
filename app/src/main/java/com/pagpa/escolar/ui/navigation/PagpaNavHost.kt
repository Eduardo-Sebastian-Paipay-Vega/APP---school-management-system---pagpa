package com.pagpa.escolar.ui.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.pagpa.escolar.ui.screens.HomeScreen
import com.pagpa.escolar.ui.screens.LoginScreen
import com.pagpa.escolar.ui.screens.ModuleScreen

object Routes {
    const val LOGIN = "login"
    const val HOME = "home"
    const val MODULE = "module/{moduleId}"
    fun module(id: String) = "module/$id"
}

@Composable
fun PagpaNavHost() {
    val navController = rememberNavController()

    NavHost(navController = navController, startDestination = Routes.LOGIN) {
        composable(Routes.LOGIN) {
            LoginScreen(
                onLoginSuccess = {
                    navController.navigate(Routes.HOME) {
                        popUpTo(Routes.LOGIN) { inclusive = true }
                    }
                }
            )
        }
        composable(Routes.HOME) {
            HomeScreen(
                onModuleClick = { navController.navigate(Routes.module(it.id)) },
                onLogout = {
                    navController.navigate(Routes.LOGIN) {
                        popUpTo(Routes.HOME) { inclusive = true }
                    }
                }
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
