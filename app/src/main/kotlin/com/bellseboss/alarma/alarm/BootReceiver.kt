package com.bellseboss.alarma.alarm

import android.app.AlarmManager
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
 * Reconciliación sin UI tras un arranque del sistema o un cambio del permiso de alarmas exactas:
 * re-programa los triggers habilitados con [TriggerCoordinator.reconcile], que aplica la ventana
 * de catch-up ([TriggerCoordinator.CATCH_UP_GRACE_MS]): una alarma o un temporalizador cuyo
 * disparo ocurrió hace a lo sumo ese tiempo se programa para sonar de inmediato (por el camino
 * normal de disparo, nunca arrancando UI ni un servicio desde el arranque); una alarma fuera de
 * la ventana va a su próximo disparo y un temporalizador vencido hace más tiempo se completa.
 * Termina en milisegundos: no arranca ningún servicio, no muestra UI y no queda nada corriendo en
 * segundo plano. Si el permiso de alarmas exactas está revocado, los triggers quedan persistidos
 * y se reintentan en la próxima reconciliación.
 *
 * `exported=false` en el manifiesto: sólo recibe broadcasts del sistema (ambas acciones son
 * protegidas y las envía únicamente el sistema operativo).
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (!isReconciliationAction(action)) return
        val app = context.applicationContext as? AlarmaApp ?: return
        val container = app.container
        if (!shouldReconcileBootAction(action, container.alarmScheduler.canScheduleExact())) return
        // goAsync(): leer DataStore y re-programar es asíncrono; onReceive no puede volver antes.
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val unschedulable = container.triggerCoordinator.reconcile()
                Log.i(
                    TAG,
                    "Reconciliado tras $action: ${unschedulable.size} triggers sin programar.",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "No se pudo reconciliar tras $action.", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private companion object {
        const val TAG = AlarmReceiver.TAG
    }
}

/** `true` si [action] es una de las acciones que atiende [BootReceiver]. */
internal fun isReconciliationAction(action: String?): Boolean =
    action == Intent.ACTION_BOOT_COMPLETED ||
        action == AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED

/**
 * Decide si [action] amerita reconciliar en este momento:
 * - `BOOT_COMPLETED` → siempre: hay que re-programar lo persistido;
 * - `SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED` → sólo si el permiso quedó concedido
 *   ([canScheduleExact]): el sistema avisa cuando lo concede y el usuario puede revocarlo
 *   enseguida, así que se confirma antes de re-programar;
 * - cualquier otra acción → nunca.
 */
internal fun shouldReconcileBootAction(action: String?, canScheduleExact: Boolean): Boolean =
    when (action) {
        Intent.ACTION_BOOT_COMPLETED -> true
        AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED -> canScheduleExact
        else -> false
    }
