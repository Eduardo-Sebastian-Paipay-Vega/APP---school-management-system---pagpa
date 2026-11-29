package com.pagpa.escolar.ui.screens

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.FamilyRestroom
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.School
import androidx.compose.ui.graphics.vector.ImageVector
import com.pagpa.escolar.data.auth.Feature

/**
 * Módulos de la app móvil. Cada uno se muestra solo si el rol activo tiene [feature] (matriz RBAC §1.3);
 * el servidor vuelve a validar cada llamada.
 */
enum class SchoolModule(val id: String, val title: String, val icon: ImageVector, val feature: Feature) {
    PUERTA("puerta", "Control de puerta", Icons.Outlined.QrCodeScanner, Feature.GATE_SCAN),
    ASISTENCIA("asistencia", "Asistencia", Icons.Outlined.EventAvailable, Feature.ACADEMIC_ATTENDANCE),
    ALUMNOS("alumnos", "Alumnos", Icons.Outlined.Groups, Feature.STUDENT_RECORDS),
    FAMILIA("familia", "Mis estudiantes", Icons.Outlined.FamilyRestroom, Feature.FAMILY_VIEW),
    PRACTICAS("practicas", "Prácticas SSU", Icons.Outlined.School, Feature.INTERNSHIP),
    REPORTES("reportes", "Reportes", Icons.Outlined.Assessment, Feature.EXPORT_REPORTS);

    companion object {
        fun visibleFor(features: Set<Feature>): List<SchoolModule> = entries.filter { it.feature in features }
    }
}
