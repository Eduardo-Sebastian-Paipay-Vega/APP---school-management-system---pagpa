package com.pagpa.escolar.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * Base local Local-First (`pagpa_local.db`, almacenamiento privado, excluida de copias de seguridad).
 * Versión 1: esquema inicial del contrato. Cada cambio de esquema exige una `Migration` (nunca
 * `fallbackToDestructiveMigration`: borraría capturas pendientes).
 */
@Database(
    entities = [
        CachedSection::class, CachedStudent::class, CachedCredential::class, CachedGrade::class,
        FlujoPuerta::class, VisitanteExterno::class, AsistenciaAlumno::class, ObservacionEstudiante::class,
        LocalAuditLog::class, SyncQueueItem::class, SyncMeta::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class PagpaDatabase : RoomDatabase() {
    abstract fun catalog(): CatalogDao
    abstract fun grades(): GradesDao
    abstract fun gate(): GateDao
    abstract fun attendance(): AttendanceDao
    abstract fun observations(): ObservationDao
    abstract fun audit(): AuditDao
    abstract fun queue(): SyncQueueDao
    abstract fun meta(): MetaDao

    companion object {
        const val NAME = "pagpa_local.db"

        fun build(context: Context): PagpaDatabase =
            Room.databaseBuilder(context.applicationContext, PagpaDatabase::class.java, NAME)
                // WAL: lecturas de la UI sin bloquear las escrituras del escáner.
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .build()
    }
}
