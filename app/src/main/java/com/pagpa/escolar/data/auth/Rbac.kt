package com.pagpa.escolar.data.auth

/**
 * Funciones de la app, una por pantalla o acción sensible. La matriz de abajo es la §1.3 de
 * `CONTRATO_WEB_A_MOVIL.md`; el backend vuelve a comprobar todo (`requireRoles`, `privacy-scope.ts`):
 * esto solo evita mostrar lo que el rol no puede usar.
 */
enum class Feature {
    /** Kiosco de puerta: escaneo QR de INGRESO/SALIDA (`POST /attendance/scan`, `sync-batch`). */
    GATE_SCAN,
    /** Registro de visitantes externos con DNI (`GET /gate/dni-lookup/:dni`). */
    GATE_VISITORS,
    /** Toma y edición de asistencia académica por Nivel/Grado/Sección. */
    ACADEMIC_ATTENDANCE,
    /** Justificar asistencia (`PATCH /attendance/:id/justify`). */
    JUSTIFY_ATTENDANCE,
    /** Padrón de alumnos y expediente (datos y estado). */
    STUDENT_RECORDS,
    /** Cambiar matrícula a RETIRADO/TRASLADADO (`PATCH /academics/enrollments/:id/status`). */
    ENROLLMENT_STATUS,
    /** Leer calificaciones. */
    GRADES_READ,
    /** Ver observaciones del alumno. */
    OBSERVATIONS_READ,
    /** Registrar observaciones (`POST /students/:id/observations`). */
    OBSERVATIONS_WRITE,
    /** Generar y compartir reportes Excel/CSV. */
    EXPORT_REPORTS,
    /** Reporte de logs de auditoría (permiso `audit:read`). */
    AUDIT_REPORT,
    /** Horas SSU del practicante. */
    INTERNSHIP,
    /** Vista familiar: hijos vinculados o matrícula propia, solo lectura. */
    FAMILY_VIEW,
}

object Rbac {
    val INSTITUTIONAL = setOf("SUPERADMIN", "DIRECTIVO", "COORDINADOR_ACADEMICO", "SECRETARIA")
    val TEACHERS = setOf("DOCENTE", "DOCENTE_CONTRATADO", "TUTOR_AULA")

    private val ALL_STAFF_FEATURES = setOf(
        Feature.GATE_SCAN, Feature.GATE_VISITORS, Feature.ACADEMIC_ATTENDANCE, Feature.JUSTIFY_ATTENDANCE,
        Feature.STUDENT_RECORDS, Feature.GRADES_READ, Feature.OBSERVATIONS_READ, Feature.OBSERVATIONS_WRITE,
        Feature.EXPORT_REPORTS,
    )

    /** Roles que el backend acepta en `/attendance/scan` y `/sync-batch`. */
    private val SCAN_ROLES = setOf("SUPERADMIN", "DIRECTIVO", "SECRETARIA", "PORTERIA", "AUXILIAR", "DOCENTE")

    /** Roles de `PATCH /attendance/:id/justify`. */
    private val JUSTIFY_ROLES = setOf("SUPERADMIN", "DIRECTIVO", "AUXILIAR", "TUTOR_AULA", "SECRETARIA")

    /** Roles de `GET /api/v1/gate/dni-lookup/:dni` (§7.3). */
    private val VISITOR_ROLES = setOf("PORTERIA", "AUXILIAR", "SECRETARIA", "DIRECTIVO", "SUPERADMIN")

    /** Roles de `POST /students/:id/observations` (§5.2). */
    private val OBSERVATION_WRITERS = setOf(
        "SUPERADMIN", "DIRECTIVO", "COORDINADOR_ACADEMICO", "AUXILIAR", "DOCENTE", "DOCENTE_CONTRATADO", "TUTOR_AULA",
    )

    /** Roles de `PATCH /academics/enrollments/:id/status`. */
    private val ENROLLMENT_ROLES = setOf("SUPERADMIN", "DIRECTIVO", "SECRETARIA")

    fun featuresFor(role: String): Set<Feature> = buildSet {
        when (role) {
            in INSTITUTIONAL -> {
                addAll(ALL_STAFF_FEATURES)
                // SECRETARIA no registra observaciones (§5.2); el resto sí.
                if (role !in OBSERVATION_WRITERS) remove(Feature.OBSERVATIONS_WRITE)
                if (role == "COORDINADOR_ACADEMICO") {
                    remove(Feature.GATE_SCAN); remove(Feature.GATE_VISITORS); remove(Feature.JUSTIFY_ATTENDANCE)
                }
                add(Feature.AUDIT_REPORT)
            }
            "AUXILIAR" -> addAll(ALL_STAFF_FEATURES)
            "PORTERIA" -> { add(Feature.GATE_SCAN); add(Feature.GATE_VISITORS) }
            in TEACHERS -> {
                add(Feature.ACADEMIC_ATTENDANCE); add(Feature.STUDENT_RECORDS); add(Feature.GRADES_READ)
                add(Feature.OBSERVATIONS_READ); add(Feature.OBSERVATIONS_WRITE); add(Feature.EXPORT_REPORTS)
            }
            "PRACTICANTE" -> add(Feature.INTERNSHIP)
            "APODERADO", "ESTUDIANTE" -> {
                add(Feature.FAMILY_VIEW); add(Feature.GRADES_READ); add(Feature.OBSERVATIONS_READ)
            }
        }
        // Las acciones con endpoint restringido se ajustan a los `requireRoles` reales del backend.
        if (role !in SCAN_ROLES) remove(Feature.GATE_SCAN) else if (role in TEACHERS || role == "DOCENTE") add(Feature.GATE_SCAN)
        if (role !in JUSTIFY_ROLES) remove(Feature.JUSTIFY_ATTENDANCE) else add(Feature.JUSTIFY_ATTENDANCE)
        if (role !in VISITOR_ROLES) remove(Feature.GATE_VISITORS)
        if (role !in OBSERVATION_WRITERS) remove(Feature.OBSERVATIONS_WRITE)
        if (role in ENROLLMENT_ROLES) add(Feature.ENROLLMENT_STATUS)
    }

    /** Funciones del rol activo (o de todos los roles si no hay uno elegido). */
    fun features(roles: Collection<String>, activeRole: String?): Set<Feature> =
        (if (activeRole != null && activeRole in roles) listOf(activeRole) else roles).flatMap(::featuresFor).toSet()

    /** Rol por defecto al iniciar sesión: el de mayor alcance. */
    fun defaultRole(roles: Collection<String>): String? = PRIORITY.firstOrNull { it in roles } ?: roles.firstOrNull()

    /** `true` si el rol solo ve datos de su carga (el servidor filtra por `carga_lectiva`/tutoría). */
    fun isTeacherScope(role: String?) = role in TEACHERS

    /** `true` si la vista es de familia/alumno: notas publicadas y observaciones visibles. */
    fun isFamilyScope(role: String?) = role == "APODERADO" || role == "ESTUDIANTE"

    private val PRIORITY = listOf(
        "SUPERADMIN", "DIRECTIVO", "COORDINADOR_ACADEMICO", "SECRETARIA", "AUXILIAR", "TUTOR_AULA",
        "DOCENTE", "DOCENTE_CONTRATADO", "PORTERIA", "PRACTICANTE", "APODERADO", "ESTUDIANTE",
    )
}
