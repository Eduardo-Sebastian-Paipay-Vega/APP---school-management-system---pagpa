package com.pagpa.escolar.data.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.pagpa.escolar.PagpaApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/** Estado de la red observable por la UI (indicador "Sin conexión"). */
class ConnectivityObserver(context: Context) {
    private val manager = context.getSystemService(ConnectivityManager::class.java)

    private val _online = MutableStateFlow(isOnlineNow())
    val online: StateFlow<Boolean> = _online.asStateFlow()

    private val listeners = mutableListOf<() -> Unit>()

    init {
        val request = NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()
        runCatching {
            manager?.registerNetworkCallback(request, object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    _online.value = true
                    synchronized(listeners) { listeners.toList() }.forEach { it() }
                }

                override fun onLost(network: Network) {
                    _online.value = isOnlineNow()
                }
            })
        }
    }

    /** Se llama cada vez que vuelve la conexión. */
    fun onReconnect(listener: () -> Unit) = synchronized(listeners) { listeners += listener }

    private fun isOnlineNow(): Boolean {
        val caps = manager?.getNetworkCapabilities(manager.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
}

/**
 * Cuándo sincronizar: al volver la red, al abrir sesión, después de cada captura (con una breve espera para
 * agrupar lecturas del escáner) y, en segundo plano, con WorkManager.
 */
class SyncCoordinator(
    private val engine: SyncEngine,
    private val scope: CoroutineScope,
    private val scheduleBackground: () -> Unit,
) {
    private var pending: Job? = null

    /** Tras una captura: espera [DEBOUNCE_MS] y envía. Si no hay red, WorkManager lo hará cuando vuelva. */
    fun captured() {
        scheduleBackground()
        pending?.cancel()
        pending = scope.launch {
            delay(DEBOUNCE_MS)
            engine.syncNow(pull = false)
        }
    }

    fun syncNow(pull: Boolean = true) {
        scope.launch { engine.syncNow(pull) }
    }

    private companion object {
        const val DEBOUNCE_MS = 2_500L
    }
}

/** Envío en segundo plano cuando hay red, aunque la app esté cerrada. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as PagpaApplication).container
        if (container.session.state.value !is com.pagpa.escolar.data.auth.SessionState.SignedIn) {
            // Proceso nuevo: se restaura la sesión con la cookie guardada (sin PIN no hay modo offline).
            container.authRepository.restoreSession(allowOffline = false)
        }
        return when (container.syncEngine.syncNow(pull = false)) {
            SyncReport.Offline -> Result.retry()
            SyncReport.NeedsLogin, SyncReport.NotSignedIn -> Result.success()
            is SyncReport.Done -> Result.success()
        }
    }

    companion object {
        private const val ONE_SHOT = "pagpa-sync"
        private const val PERIODIC = "pagpa-sync-periodic"

        private val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun schedule(context: Context) {
            val request = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(ONE_SHOT, ExistingWorkPolicy.KEEP, request)
        }

        /** Red de seguridad: cada hora, por si una captura quedó sin programar. */
        fun schedulePeriodic(context: Context) {
            val request = PeriodicWorkRequestBuilder<SyncWorker>(1, TimeUnit.HOURS).setConstraints(constraints).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
