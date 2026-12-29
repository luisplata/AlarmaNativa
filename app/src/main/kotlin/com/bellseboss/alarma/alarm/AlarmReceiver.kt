package com.bellseboss.alarma.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.bellseboss.alarma.AlarmaApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Destino explícito del [android.app.PendingIntent] que programa [AndroidAlarmScheduler]
 * (`exported=false`: sólo el propio sistema puede entregarle el broadcast de la alarma).
 *
 * Al dispararse un trigger arranca [RingingService] en primer plano (permitido desde una alarma
 * exacta): el servicio muestra la notificación de pantalla completa, reproduce el timbre y
 * completa el disparo recién al descartar. Si el sistema rechaza el arranque del servicio se
 * degrada publicando la notificación directamente, sin crashear.
 */
class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != AndroidAlarmScheduler.ACTION_FIRE) return
        val triggerId = intent.getStringExtra(AndroidAlarmScheduler.EXTRA_TRIGGER_ID) ?: return
        val app = context.applicationContext as? AlarmaApp ?: return
        Log.i(TAG, "Trigger $triggerId disparado; arranco el timbre.")
        try {
            context.startForegroundService(RingingService.ringIntent(context, triggerId))
        } catch (e: Exception) {
            Log.e(TAG, "No se pudo iniciar RingingService; publico la notificación directamente.", e)
            postFallbackNotification(app, triggerId)
        }
    }

    /**
     * Respaldo cuando no se pudo arrancar el servicio: verifica que el trigger siga activo y
     * publica la notificación del timbre (con la misma acción "Descartar") sin audio.
     */
    private fun postFallbackNotification(app: AlarmaApp, triggerId: String) {
        // goAsync(): leer el trigger en DataStore es asíncrono; onReceive no puede volver antes.
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val trigger = app.container.triggerStore.get(triggerId)
                when {
                    trigger == null -> Log.w(
                        TAG,
                        "Notificación de respaldo omitida: el trigger $triggerId ya no existe.",
                    )

                    !trigger.enabled -> Log.w(
                        TAG,
                        "Notificación de respaldo omitida: el trigger $triggerId está deshabilitado.",
                    )

                    else -> app.container.alarmNotifications.showRinging(
                        triggerId,
                        trigger.label,
                        trigger.kind,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "No se pudo publicar la notificación de respaldo para $triggerId.", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        /** Tag de logcat para seguir disparos, arranque del timbre y descarte. */
        const val TAG = "AlarmaNativa"
    }
}
