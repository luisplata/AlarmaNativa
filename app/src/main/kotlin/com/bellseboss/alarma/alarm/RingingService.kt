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
 * `startForeground` antes de cualquier audio y se detiene al detener o posponer.
 *
 * Acciones:
 * - [ACTION_RING]: empezar a sonar;
 * - [ACTION_DISMISS] ("Detener"): corta audio y notificación, y delega en
 *   [TriggerCoordinator.dismiss]: la alarma repetible queda habilitada y reprogramada para su
 *   próxima ocurrencia, la de una fecha sin futuro queda deshabilitada y el temporalizador se
 *   elimina;
 * - [ACTION_SNOOZE] ("Posponer 10 min"): corta audio y notificación, y delega en
 *   [TriggerCoordinator.snooze]: la alarma queda habilitada y programada a los 10 minutos; un
 *   temporalizador no se toca.
 */
class RingingService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var store: TriggerStore
    private lateinit var coordinator: TriggerCoordinator
    private lateinit var notifications: AlarmNotifications
    private lateinit var ringtonePlayer: RingtonePlayer
    private var ringingTriggerId: String? = null
    private var ringJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        val container = (application as AlarmaApp).container
        store = container.triggerStore
        coordinator = container.triggerCoordinator
        notifications = container.alarmNotifications
        ringtonePlayer = container.ringtonePlayer
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val triggerId = intent?.getStringExtra(RingingIntents.EXTRA_TRIGGER_ID)
        when (intent?.action) {
            ACTION_RING -> if (triggerId == null) stopSelf() else startRinging(triggerId)
            ACTION_DISMISS -> if (triggerId == null) stopSelf() else dismiss(triggerId)
            ACTION_SNOOZE -> if (triggerId == null) stopSelf() else snooze(triggerId)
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

    /** "Detener": silencio inmediato y [TriggerCoordinator.dismiss] (reprograma o elimina). */
    private fun dismiss(triggerId: String) {
        silence()
        scope.launch {
            try {
                val outcome = coordinator.dismiss(triggerId)
                Log.i(TAG, "Timbre detenido para $triggerId ($outcome).")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "No se pudo detener el trigger $triggerId.", e)
            }
            stopForeground(Service.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    /** "Posponer 10 min": silencio inmediato y [TriggerCoordinator.snooze] (ahora + 10 min). */
    private fun snooze(triggerId: String) {
        silence()
        scope.launch {
            try {
                val outcome = coordinator.snooze(triggerId)
                Log.i(TAG, "Timbre pospuesto para $triggerId ($outcome).")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "No se pudo posponer el trigger $triggerId.", e)
            }
            stopForeground(Service.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    /** Corta el timbre de inmediato: trabajo pendiente, audio y notificación. */
    private fun silence() {
        ringJob?.cancel()
        ringJob = null
        ringingTriggerId = null
        ringtonePlayer.stop()
        notifications.cancel()
    }

    /** Corta el timbre sin tocar el trigger (trigger inexistente o ya deshabilitado). */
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

        /** Acción para detener el timbre ("Detener"): silencio, notificación fuera y dismiss. */
        const val ACTION_DISMISS = "com.bellseboss.alarma.action.DISMISS"

        /** Acción para posponer el timbre ("Posponer 10 min"): silencio, notificación fuera y snooze. */
        const val ACTION_SNOOZE = "com.bellseboss.alarma.action.SNOOZE"

        /** Intent explícito que arranca el timbre de [triggerId] (se usa con `startForegroundService`). */
        fun ringIntent(context: Context, triggerId: String): Intent =
            Intent(context, RingingService::class.java).apply {
                action = ACTION_RING
                data = serviceUri(triggerId, "ring")
                putExtra(RingingIntents.EXTRA_TRIGGER_ID, triggerId)
            }

        /** Intent explícito que detiene el timbre de [triggerId] (notificación o `startService`). */
        fun dismissIntent(context: Context, triggerId: String): Intent =
            Intent(context, RingingService::class.java).apply {
                action = ACTION_DISMISS
                data = serviceUri(triggerId, "dismiss")
                putExtra(RingingIntents.EXTRA_TRIGGER_ID, triggerId)
            }

        /** Intent explícito que pospone el timbre de [triggerId] (notificación o `startService`). */
        fun snoozeIntent(context: Context, triggerId: String): Intent =
            Intent(context, RingingService::class.java).apply {
                action = ACTION_SNOOZE
                data = serviceUri(triggerId, "snooze")
                putExtra(RingingIntents.EXTRA_TRIGGER_ID, triggerId)
            }

        /**
         * Le pide al servicio que detenga el timbre de [triggerId] (botón "Detener" de la
         * pantalla de timbre o de la notificación). Si el servicio ya no está corriendo,
         * arrancarlo ejecuta el descarte y se detiene solo.
         */
        fun requestDismiss(context: Context, triggerId: String) {
            try {
                context.startService(dismissIntent(context, triggerId))
            } catch (e: Exception) {
                Log.w(TAG, "No se pudo pedir el descarte del timbre de $triggerId.", e)
            }
        }

        /**
         * Le pide al servicio que posponga 10 minutos el timbre de [triggerId] (botón
         * "Posponer 10 min" de la pantalla de timbre o de la notificación). Si el servicio ya
         * no está corriendo, arrancarlo ejecuta el posponer y se detiene solo.
         */
        fun requestSnooze(context: Context, triggerId: String) {
            try {
                context.startService(snoozeIntent(context, triggerId))
            } catch (e: Exception) {
                Log.w(TAG, "No se pudo pedir posponer el timbre de $triggerId.", e)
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
