package com.pagpa.escolar.data.attendance

import android.content.Context
import android.util.AtomicFile
import com.pagpa.escolar.data.security.SecureStore
import java.io.File

/** Archivo `pending_attendance_sync` en el almacenamiento privado de la app, cifrado con [SecureStore]. */
class EncryptedFileQueueStorage(context: Context, private val secure: SecureStore) : QueueStorage {

    private val file = AtomicFile(File(context.noBackupFilesDir, FILE_NAME))

    override fun read(): String? = runCatching {
        if (!file.baseFile.exists()) null else secure.decrypt(file.readFully().toString(Charsets.UTF_8))
    }.getOrNull()

    override fun write(value: String?) {
        if (value == null) {
            file.delete()
            return
        }
        val out = file.startWrite()
        try {
            out.write(secure.encrypt(value).toByteArray(Charsets.UTF_8))
            file.finishWrite(out) // reemplazo atómico: nunca queda un archivo a medio escribir
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }

    private companion object {
        const val FILE_NAME = "pending_attendance_sync.enc"
    }
}
