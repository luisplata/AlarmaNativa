package com.alarmanativa.app.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Destino explícito del [PendingIntent] que programa [AndroidAlarmScheduler].
 *
 * El registro en el manifiesto y el consumo del disparo (`completeFire` y, más adelante, el
 * arranque del servicio de timbre) se agregan en la slice de UI/sonido.
 */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // TODO(slice 2b/3): consumir el disparo y arrancar el timbre.
    }
}
