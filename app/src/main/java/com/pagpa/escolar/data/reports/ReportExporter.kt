package com.pagpa.escolar.data.reports

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File

/**
 * "Guardar en dispositivo" y "Compartir" (§6.2). Guardar: carpeta Descargas/PAGPA (MediaStore en Android 10+;
 * carpeta de la app en 8–9, que no requiere permiso de almacenamiento). Compartir: Share Sheet nativo con
 * `FileProvider` (el archivo nunca se expone con una ruta `file://`).
 */
class ReportExporter(private val context: Context) {

    /** Carpeta privada donde se generan (caché, no se respalda). */
    val workDir: File get() = File(context.cacheDir, "reports")

    /** Copia el reporte a Descargas. Devuelve la ruta legible para mostrar al usuario. */
    fun saveToDevice(report: GeneratedReport): Result<String> = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, report.filename)
                put(MediaStore.Downloads.MIME_TYPE, report.mimeType.substringBefore(';'))
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$FOLDER")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("No se pudo crear el archivo.")
            try {
                resolver.openOutputStream(uri)?.use { out -> report.file.inputStream().use { it.copyTo(out) } } ?: error("Sin acceso.")
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
            "Descargas/$FOLDER/${report.filename}"
        } else {
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), FOLDER).apply { mkdirs() }
            val target = File(dir, report.filename)
            report.file.copyTo(target, overwrite = true)
            target.absolutePath
        }
    }

    /** Intent del Share Sheet nativo con título institucional. */
    fun shareIntent(report: GeneratedReport): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.reports", report.file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = report.mimeType.substringBefore(';')
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, report.shareTitle)
            putExtra(Intent.EXTRA_TITLE, report.shareTitle)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, DIALOG_TITLE)
    }

    companion object {
        const val FOLDER = "PAGPA"
        const val DIALOG_TITLE = "Compartir reporte institucional"
    }
}
