package com.pagpa.escolar.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Construction
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.pagpa.escolar.ui.components.PagpaEmptyState
import com.pagpa.escolar.ui.components.PagpaTopBar

/** Pantalla genérica de un módulo; cada módulo tendrá su propia implementación más adelante. */
@Composable
fun ModuleScreen(moduleId: String, onBack: () -> Unit) {
    val module = SchoolModule.fromId(moduleId)

    Scaffold(
        topBar = { PagpaTopBar(title = module?.title ?: "Módulo", onBack = onBack) },
    ) { padding ->
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            PagpaEmptyState(
                icon = Icons.Outlined.Construction,
                title = "Módulo en construcción",
                message = "Pronto podrás usar esta sección.",
            )
        }
    }
}
