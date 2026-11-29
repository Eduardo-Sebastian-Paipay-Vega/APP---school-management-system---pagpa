package com.pagpa.escolar.data.attendance

/** Estados de `asistencias_alumnos.estado` (D1). */
object EstadoAsistencia {
    const val PRESENTE = "PRESENTE"
    const val TARDANZA_JUSTIFICADA = "TARDANZA_JUSTIFICADA"
    const val TARDANZA_INJUSTIFICADA = "TARDANZA_INJUSTIFICADA"
    const val FALTA_JUSTIFICADA = "FALTA_JUSTIFICADA"
    const val FALTA_INJUSTIFICADA = "FALTA_INJUSTIFICADA"

    val TODOS = listOf(PRESENTE, TARDANZA_INJUSTIFICADA, TARDANZA_JUSTIFICADA, FALTA_INJUSTIFICADA, FALTA_JUSTIFICADA)
    val JUSTIFICADOS = setOf(TARDANZA_JUSTIFICADA, FALTA_JUSTIFICADA)

    fun etiqueta(estado: String) = when (estado) {
        PRESENTE -> "Presente"
        TARDANZA_INJUSTIFICADA -> "Tardanza"
        TARDANZA_JUSTIFICADA -> "Tardanza justificada"
        FALTA_INJUSTIFICADA -> "Falta"
        FALTA_JUSTIFICADA -> "Falta justificada"
        else -> estado
    }
}

/** `asistencias_alumnos.origen` (D1). */
object OrigenAsistencia {
    const val KIOSCO_PORTERIA = "KIOSCO_PORTERIA"
    const val AULA_DOCENTE = "AULA_DOCENTE"
    const val REGULARIZACION_MANUAL = "REGULARIZACION_MANUAL"
}

/** `[PROPUESTO]` §2.3 — estado del alumno vinculado a la asistencia. */
object EstadoAlumno {
    const val ACTIVO = "activo"
    const val TARDANZA_REITERADA = "tardanza_reiterada"
    const val FALTA_INJUSTIFICADA = "falta_injustificada"
    const val JUSTIFICADO = "justificado"
    const val TRASLADADO = "trasladado"
    const val SUSPENDIDO = "suspendido"

    val TODOS = listOf(ACTIVO, TARDANZA_REITERADA, FALTA_INJUSTIFICADA, JUSTIFICADO, TRASLADADO, SUSPENDIDO)

    fun etiqueta(estado: String) = when (estado) {
        ACTIVO -> "Activo"
        TARDANZA_REITERADA -> "Tardanza reiterada"
        FALTA_INJUSTIFICADA -> "Falta injustificada"
        JUSTIFICADO -> "Justificado"
        TRASLADADO -> "Trasladado / retirado"
        SUSPENDIDO -> "Suspendido"
        else -> estado
    }
}

/** Un día de asistencia, lo mínimo que necesitan las reglas. */
data class DiaAsistencia(val fecha: String, val estado: String, val justificada: Boolean)

/**
 * Regla de transición de `estado_asistencia` (contrato §2.3), determinista y sin efectos:
 *  1. `matriculas.estado` TRASLADADO o RETIRADO → `trasladado` (la asistencia no lo cambia).
 *  2. `suspendido` es manual (expediente): la asistencia no lo levanta.
 *  3. Falta injustificada en el día de referencia → `falta_injustificada`.
 *  4. ≥ [TARDANZAS_REITERADAS] tardanzas injustificadas en el mes → `tardanza_reiterada` (alineado con risk-dropout).
 *  5. El día de referencia quedó justificado → `justificado`.
 *  6. En otro caso → `activo`.
 */
object StudentStatusRules {
    const val TARDANZAS_REITERADAS = 3

    fun compute(
        estadoMatricula: String,
        estadoActual: String,
        /** Registros del mes de [fechaReferencia] (cualquier orden). */
        delMes: List<DiaAsistencia>,
        fechaReferencia: String,
    ): String {
        if (estadoMatricula == "TRASLADADO" || estadoMatricula == "RETIRADO") return EstadoAlumno.TRASLADADO
        if (estadoActual == EstadoAlumno.SUSPENDIDO) return EstadoAlumno.SUSPENDIDO
        val mes = fechaReferencia.take(7)
        val registros = delMes.filter { it.fecha.startsWith(mes) && it.fecha <= fechaReferencia }
        val hoy = registros.firstOrNull { it.fecha == fechaReferencia }
        val tardanzas = registros.count { it.estado == EstadoAsistencia.TARDANZA_INJUSTIFICADA && !it.justificada }
        return when {
            hoy?.estado == EstadoAsistencia.FALTA_INJUSTIFICADA && !hoy.justificada -> EstadoAlumno.FALTA_INJUSTIFICADA
            tardanzas >= TARDANZAS_REITERADAS -> EstadoAlumno.TARDANZA_REITERADA
            hoy != null && (hoy.justificada || hoy.estado in EstadoAsistencia.JUSTIFICADOS) -> EstadoAlumno.JUSTIFICADO
            else -> EstadoAlumno.ACTIVO
        }
    }
}

/** Fotografía de un registro de asistencia para resolver conflictos. */
data class AttendanceSnapshot(
    val estado: String,
    val origen: String,
    val justificada: Boolean,
    val horaRegistro: String?,
    /** ISO-8601 de la última modificación (servidor) o de la captura (local). */
    val updatedAt: String?,
)

sealed interface ConflictDecision {
    /** El dato local es válido: se envía / se conserva. */
    data object KeepLocal : ConflictDecision
    /** Gana la nube. [conflict] = true marca la cola como `conflict` con [reason]. */
    data class TakeServer(val conflict: Boolean, val reason: String? = null) : ConflictDecision
}

/**
 * Resolución determinista de conflictos de `asistencias_alumnos` (§3.4). El evento físico en `flujo_puerta`
 * nunca se toca: solo se decide qué estado académico prevalece.
 */
object AttendanceConflictResolver {
    const val REASON_SERVER_OVERRIDE = "SERVER_JUSTIFIED_OR_MANUAL_OVERRIDE"

    fun resolve(local: AttendanceSnapshot, localCapturedAt: String, server: AttendanceSnapshot): ConflictDecision {
        // Regla 1: una justificación o regularización manual en la nube posterior a la captura gana siempre.
        val serverManual = server.justificada || server.origen == OrigenAsistencia.REGULARIZACION_MANUAL
        if (serverManual && (server.updatedAt == null || server.updatedAt > localCapturedAt)) {
            return ConflictDecision.TakeServer(conflict = true, reason = REASON_SERVER_OVERRIDE)
        }
        // Una regularización local (auxiliar) sobre un registro automático del servidor: se envía.
        if (local.justificada || local.origen == OrigenAsistencia.REGULARIZACION_MANUAL) return ConflictDecision.KeepLocal
        // Regla 2: ambos automáticos. En portería vale el primer ingreso válido del día.
        if (local.origen == OrigenAsistencia.KIOSCO_PORTERIA && server.origen == OrigenAsistencia.KIOSCO_PORTERIA) {
            val l = local.horaRegistro
            val s = server.horaRegistro
            return if (s != null && (l == null || s <= l)) ConflictDecision.TakeServer(conflict = false) else ConflictDecision.KeepLocal
        }
        // Si no, la escritura más reciente.
        val serverAt = server.updatedAt
        return if (serverAt != null && serverAt > localCapturedAt) ConflictDecision.TakeServer(conflict = false) else ConflictDecision.KeepLocal
    }
}
