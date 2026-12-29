package com.alarmanativa.app.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.alarmanativa.app.AlarmaApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Destino explícito del [android.app.PendingIntent] que programa [AndroidAlarmScheduler]
 * (`exported=false`: sólo el propio sistema puede entregarle el broadcast de la alarma).
 *
 * En esta slice sólo consume el disparo: si el trigger existe y sigue habilitado lo marca como
 * disparado (`completeFire`: la alarma queda deshabilitada, el temporalizador se elimina) y lo
 * registra en logcat con el tag [TAG]. El timbre (servicio en primer plano, notificación y
 * sonido) se agrega en la slice de sonido, que arranca desde acá.
 */
class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != AndroidAlarmScheduler.ACTION_FIRE) return
        val triggerId = intent.getStringExtra(AndroidAlarmScheduler.EXTRA_TRIGGER_ID) ?: return
        val app = context.applicationContext as? AlarmaApp ?: return
        val store = app.container.triggerStore

        // goAsync(): la escritura en DataStore es asíncrona; onReceive no puede volver antes.
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val trigger = store.get(triggerId)
                when {
                    trigger == null ->
                        Log.w(TAG, "Disparo ignorado: el trigger $triggerId ya no existe.")

                    !trigger.enabled ->
                        Log.w(TAG, "Disparo ignorado: el trigger $triggerId está deshabilitado.")

                    else -> {
                        store.completeFire(triggerId)
                        Log.i(
                            TAG,
                            "Trigger ${trigger.kind} $triggerId disparado (${trigger.label.ifBlank { "sin etiqueta" }}).",
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "No se pudo consumir el disparo del trigger $triggerId.", e)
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
