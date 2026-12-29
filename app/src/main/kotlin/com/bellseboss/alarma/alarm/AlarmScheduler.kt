package com.bellseboss.alarma.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.bellseboss.alarma.MainActivity

/** Registro de disparos exactos ante el sistema. Una sola operación programada por trigger. */
interface AlarmScheduler {
    /** `true` si la app tiene permitido programar alarmas exactas en este dispositivo. */
    fun canScheduleExact(): Boolean

    /**
     * Programa (o reemplaza) el disparo de [triggerId] para [fireAtEpochMs].
     * Devuelve `false` si no hay permiso de alarma exacta o el sistema rechaza el registro;
     * nunca lanza excepciones.
     */
    fun schedule(triggerId: String, fireAtEpochMs: Long): Boolean

    /** Cancela el disparo pendiente de [triggerId], si existe. */
    fun cancel(triggerId: String)
}

/**
 * [AlarmScheduler] sobre [AlarmManager.setAlarmClock]: disparo exacto, no diferido por Doze y
 * visible como la próxima alarma del sistema. Cada trigger usa un [PendingIntent] explícito e
 * inmutable identificado por una URI `data` propia, así editar reemplaza el registro y cancelar
 * apunta exactamente al mismo.
 */
class AndroidAlarmScheduler(context: Context) : AlarmScheduler {

    private val appContext: Context = context.applicationContext
    private val alarmManager: AlarmManager = appContext.getSystemService(AlarmManager::class.java)

    override fun canScheduleExact(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()

    override fun schedule(triggerId: String, fireAtEpochMs: Long): Boolean {
        if (!canScheduleExact()) return false
        return try {
            val showIntent = PendingIntent.getActivity(
                appContext,
                REQUEST_SHOW,
                buildShowIntent(),
                PENDING_INTENT_FLAGS,
            )
            val operation = PendingIntent.getBroadcast(
                appContext,
                REQUEST_FIRE,
                buildFireIntent(triggerId),
                PENDING_INTENT_FLAGS,
            )
            alarmManager.setAlarmClock(
                AlarmManager.AlarmClockInfo(fireAtEpochMs, showIntent),
                operation,
            )
            true
        } catch (e: SecurityException) {
            false
        }
    }

    override fun cancel(triggerId: String) {
        val operation = PendingIntent.getBroadcast(
            appContext,
            REQUEST_FIRE,
            buildFireIntent(triggerId),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return
        alarmManager.cancel(operation)
        operation.cancel()
    }

    private fun buildFireIntent(triggerId: String): Intent =
        Intent(appContext, AlarmReceiver::class.java).apply {
            action = ACTION_FIRE
            data = triggerUri(triggerId, "fire")
            putExtra(EXTRA_TRIGGER_ID, triggerId)
        }

    private fun buildShowIntent(): Intent =
        Intent(appContext, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = Uri.Builder()
                .scheme(URI_SCHEME)
                .authority(URI_AUTHORITY)
                .appendPath("show")
                .build()
        }

    private fun triggerUri(triggerId: String, action: String): Uri =
        Uri.Builder()
            .scheme(URI_SCHEME)
            .authority(URI_AUTHORITY)
            .appendPath("trigger")
            .appendPath(triggerId)
            .appendPath(action)
            .build()

    companion object {
        /** Acción del broadcast que se entrega a [AlarmReceiver] al dispararse un trigger. */
        const val ACTION_FIRE = "com.bellseboss.alarma.action.FIRE"
        /** Extra con el id del trigger que se disparó. */
        const val EXTRA_TRIGGER_ID = "com.bellseboss.alarma.extra.TRIGGER_ID"

        private const val URI_SCHEME = "alarmanativa"
        private const val URI_AUTHORITY = "alarm"
        private const val REQUEST_FIRE = 1
        private const val REQUEST_SHOW = 2
        private val PENDING_INTENT_FLAGS =
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    }
}
