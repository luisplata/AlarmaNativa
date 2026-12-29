package com.bellseboss.alarma.alarm

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import com.bellseboss.alarma.AlarmaApp
import com.bellseboss.alarma.data.TriggerStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Servicio en primer plano efímero del timbre (`mediaPlayback`, `START_NOT_STICKY`). Sólo
 * existe mientras suena una alarma: lo arranca [AlarmReceiver] al dispararse el trigger
 * (exento de las restricciones de inicio en segundo plano por ser una alarma exacta), llama a
 * `startForeground` antes de cualquier audio y se detiene al descartar.
 *
 * Acciones: [ACTION_RING] (empezar a sonar) y [ACTION_DISMISS] (cortar audio, retirar la
 * notificación y completar el disparo: la alarma queda deshabilitada, el temporalizador se
 * elimina).
 */
class RingingService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var store: TriggerStore
    private lateinit var notifications: AlarmNotifications
    private lateinit var ringtonePlayer: RingtonePlayer
    private var ringingTriggerId: String? = null
    private var ringJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        val container = (application as AlarmaApp).container
        store = container.triggerStore
        notifications = container.alarmNotifications
        ringtonePlayer = container.ringtonePlayer
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val triggerId = intent?.getStringExtra(RingingIntents.EXTRA_TRIGGER_ID)
        when (intent?.action) {
            ACTION_RING -> if (triggerId == null) stopSelf() else startRinging(triggerId)
            ACTION_DISMISS -> if (triggerId == null) stopSelf() else dismiss(triggerId)
            else -> stopSelf()
        }
        return Service.START_NOT_STICKY
    }

    private fun startRinging(triggerId: String) {
        if (ringingTriggerId == triggerId) return
        // 1. Primer plano ANTES de cualquier llamada de audio; la etiqueta real llega después.
        ServiceCompat.startForeground(
            this,
            AlarmNotifications.NOTIFICATION_ID,
            notifications.buildRinging(triggerId, label = null),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
        )
        ringingTriggerId = triggerId
        ringJob?.cancel()
        ringJob = scope.launch {
            val trigger = try {
                store.get(triggerId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "No se pudo leer el trigger $triggerId para el timbre.", e)
                null
            }
            if (trigger == null || !trigger.enabled) {
                Log.w(TAG, "Timbre ignorado: el trigger $triggerId no existe o está deshabilitado.")
                stopRinging()
                return@launch
            }
            // 2. Notificación con la etiqueta real (o la genérica de su tipo) y recién ahora el audio.
            notifications.showRinging(triggerId, label = trigger.label, kind = trigger.kind)
            ringtonePlayer.play()
            Log.i(
                TAG,
                "Timbre iniciado para ${trigger.kind} $triggerId (${trigger.label.ifBlank { "sin etiqueta" }}).",
            )
        }
    }

    private fun dismiss(triggerId: String) {
        ringJob?.cancel()
        ringJob = null
        ringingTriggerId = null
        ringtonePlayer.stop()
        notifications.cancel()
        scope.launch {
            try {
                store.completeFire(triggerId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "No se pudo completar el trigger $triggerId al descartar.", e)
            }
            stopForeground(Service.STOP_FOREGROUND_REMOVE)
            stopSelf()
            Log.i(TAG, "Timbre descartado para $triggerId.")
        }
    }

    /** Corta el timbre sin completar el disparo (trigger inexistente o ya deshabilitado). */
    private fun stopRinging() {
        ringingTriggerId = null
        ringtonePlayer.stop()
        notifications.cancel()
        stopForeground(Service.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        ringJob?.cancel()
        ringtonePlayer.stop()
        notifications.cancel()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        /** Acción para empezar a sonar el trigger indicado en [RingingIntents.EXTRA_TRIGGER_ID]. */
        const val ACTION_RING = "com.bellseboss.alarma.action.RING"

        /** Acción para descartar el timbre: silencio, notificación fuera y disparo completado. */
        const val ACTION_DISMISS = "com.bellseboss.alarma.action.DISMISS"

        /** Intent explícito que arranca el timbre de [triggerId] (se usa con `startForegroundService`). */
        fun ringIntent(context: Context, triggerId: String): Intent =
            Intent(context, RingingService::class.java).apply {
                action = ACTION_RING
                data = serviceUri(triggerId, "ring")
                putExtra(RingingIntents.EXTRA_TRIGGER_ID, triggerId)
            }

        /** Intent explícito que descarta el timbre de [triggerId] (notificación o `startService`). */
        fun dismissIntent(context: Context, triggerId: String): Intent =
            Intent(context, RingingService::class.java).apply {
                action = ACTION_DISMISS
                data = serviceUri(triggerId, "dismiss")
                putExtra(RingingIntents.EXTRA_TRIGGER_ID, triggerId)
            }

        /**
         * Le pide al servicio que descarte el timbre de [triggerId] (botón de la pantalla de
         * timbre). Si el servicio ya no está corriendo, arrancarlo ejecuta el descarte y se
         * detiene solo.
         */
        fun requestDismiss(context: Context, triggerId: String) {
            try {
                context.startService(dismissIntent(context, triggerId))
            } catch (e: Exception) {
                Log.w(TAG, "No se pudo pedir el descarte del timbre de $triggerId.", e)
            }
        }

        private fun serviceUri(triggerId: String, action: String): Uri =
            Uri.Builder()
                .scheme("alarmanativa")
                .authority("ringing")
                .appendPath(triggerId)
                .appendPath(action)
                .build()

        private const val TAG = "AlarmaNativa"
    }
}
