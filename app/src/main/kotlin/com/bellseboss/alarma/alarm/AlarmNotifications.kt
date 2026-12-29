package com.bellseboss.alarma.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import com.bellseboss.alarma.R

/**
 * Canal y notificación del timbre. El canal es de importancia alta pero silencioso: el sonido
 * lo pone [RingtonePlayer] con `USAGE_ALARM`, no la notificación. La notificación es continua,
 * de categoría alarma, con acción "Detener" y, sólo para alarmas ([TriggerKind.ALARM]),
 * "Posponer 10 min"; si el sistema lo permite, también pantalla completa (sin ese permiso el
 * sistema la degrada a aviso emergente, heads-up).
 */
class AlarmNotifications(context: Context) {

    private val appContext: Context = context.applicationContext
    private val notificationManager: NotificationManager =
        appContext.getSystemService(NotificationManager::class.java)

    init {
        createChannel()
    }

    /**
     * `true` si el sistema dejará mostrar la notificación a pantalla completa sobre el
     * bloqueo. Hasta API 33 no hace falta permiso especial; en API 34+ lo controla el usuario.
     */
    fun canUseFullScreenIntent(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
            notificationManager.canUseFullScreenIntent()

    /**
     * Construye la notificación del timbre para [triggerId]. [label] `null` (o en blanco) usa
     * la etiqueta genérica según [kind] ("Alarma" o "Temporalizador"): se usa mientras se carga
     * el trigger y en el respaldo sin servicio.
     */
    fun buildRinging(triggerId: String, label: String?, kind: TriggerKind? = null): Notification {
        val openIntent = RingingIntents.openRingingPendingIntent(appContext, triggerId)
        val dismissIntent = RingingIntents.dismissPendingIntent(appContext, triggerId)
        val title = label?.takeIf { it.isNotBlank() }
            ?: appContext.getString(
                if (kind == TriggerKind.TIMER) {
                    R.string.timer_default_label
                } else {
                    R.string.alarms_default_label
                },
            )
        val builder = NotificationCompat.Builder(appContext, CHANNEL_RINGING)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle(title)
            .setContentText(appContext.getString(R.string.ringing_notification_text))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openIntent)
            .addAction(0, appContext.getString(R.string.ringing_dismiss), dismissIntent)
        if (kind == TriggerKind.ALARM) {
            val snoozeIntent = RingingIntents.snoozePendingIntent(appContext, triggerId)
            builder.addAction(0, appContext.getString(R.string.ringing_snooze), snoozeIntent)
        }
        if (canUseFullScreenIntent()) {
            builder.setFullScreenIntent(openIntent, true)
        }
        return builder.build()
    }

    /** Publica (o actualiza) la notificación del timbre para [triggerId]. */
    fun showRinging(triggerId: String, label: String?, kind: TriggerKind? = null) {
        notificationManager.notify(NOTIFICATION_ID, buildRinging(triggerId, label, kind))
    }

    /** Retira la notificación del timbre. */
    fun cancel() {
        notificationManager.cancel(NOTIFICATION_ID)
    }

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_RINGING,
            appContext.getString(R.string.ringing_channel_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = appContext.getString(R.string.ringing_channel_description)
            // El sonido lo maneja RingtonePlayer (USAGE_ALARM); el canal no alerta por su cuenta.
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        notificationManager.createNotificationChannel(channel)
    }

    companion object {
        /** Id del canal de notificación del timbre. */
        const val CHANNEL_RINGING = "ringing"

        /** Id fijo de la notificación del timbre (servicio en primer plano y respaldo). */
        const val NOTIFICATION_ID = 1001
    }
}
