package com.pagpa.escolar.ui.screens

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.Grade
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.ui.graphics.vector.ImageVector

/** Módulos principales del sistema de gestión escolar. */
enum class SchoolModule(val id: String, val title: String, val icon: ImageVector) {
    ALUMNOS("alumnos", "Alumnos", Icons.Outlined.Groups),
    ASISTENCIA("asistencia", "Asistencia", Icons.Outlined.EventAvailable),
    NOTAS("notas", "Notas", Icons.Outlined.Grade),
    HORARIOS("horarios", "Horarios", Icons.Outlined.CalendarMonth),
    COMUNICADOS("comunicados", "Comunicados", Icons.Outlined.Campaign),
    PAGOS("pagos", "Pagos", Icons.Outlined.Payments);

    companion object {
        fun fromId(id: String): SchoolModule? = entries.firstOrNull { it.id == id }
    }
}
