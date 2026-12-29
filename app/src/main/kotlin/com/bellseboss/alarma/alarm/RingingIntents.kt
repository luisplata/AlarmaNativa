package com.bellseboss.alarma.alarm

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.bellseboss.alarma.MainActivity

/**
 * Intents y [PendingIntent] que conectan el timbre con la UI: abren [MainActivity] en la
 * pantalla de timbre (`alarmanativa://ringing/{id}`), detienen desde la notificación
 * ([RingingService] `ACTION_DISMISS`) y, para alarmas, posponen 10 minutos
 * ([RingingService] `ACTION_SNOOZE`).
 *
 * Cada PendingIntent es inmutable y lleva una URI `data` propia por trigger y acción, así el
 * timbre de un trigger nunca pisa el intent de otro.
 */
object RingingIntents {

    /** Acción del intent que le pide a [MainActivity] mostrar la pantalla de timbre. */
    const val ACTION_RINGING = "com.bellseboss.alarma.action.RINGING"

    /** Extra con el id del trigger que está sonando. */
    const val EXTRA_TRIGGER_ID = "com.bellseboss.alarma.extra.TRIGGER_ID"

    /** Intent que abre (o reutiliza, `singleTop`) [MainActivity] mostrando el timbre de [triggerId]. */
    fun ringingActivityIntent(context: Context, triggerId: String): Intent =
        Intent(context, MainActivity::class.java).apply {
            action = ACTION_RINGING
            data = ringingUri(triggerId)
            putExtra(EXTRA_TRIGGER_ID, triggerId)
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }

    /** Id del trigger si [intent] es un intent de timbre; `null` para cualquier otro intent. */
    fun ringingTriggerIdOf(intent: Intent?): String? {
        if (intent == null || intent.action != ACTION_RINGING) return null
        return intent.getStringExtra(EXTRA_TRIGGER_ID)
            ?: intent.data
                ?.takeIf { it.scheme == URI_SCHEME && it.authority == URI_RINGING }
                ?.lastPathSegment
    }

    /** PendingIntent del contenido y de la pantalla completa de la notificación del timbre. */
    fun openRingingPendingIntent(context: Context, triggerId: String): PendingIntent =
        PendingIntent.getActivity(
            context,
            REQUEST_OPEN_RINGING,
            ringingActivityIntent(context, triggerId),
            PENDING_INTENT_FLAGS,
        )

    /** PendingIntent de la acción "Detener" de la notificación: se entrega a [RingingService]. */
    fun dismissPendingIntent(context: Context, triggerId: String): PendingIntent =
        PendingIntent.getService(
            context,
            REQUEST_DISMISS,
            RingingService.dismissIntent(context, triggerId),
            PENDING_INTENT_FLAGS,
        )

    /** PendingIntent de la acción "Posponer 10 min" de la notificación: se entrega a [RingingService]. */
    fun snoozePendingIntent(context: Context, triggerId: String): PendingIntent =
        PendingIntent.getService(
            context,
            REQUEST_SNOOZE,
            RingingService.snoozeIntent(context, triggerId),
            PENDING_INTENT_FLAGS,
        )

    private fun ringingUri(triggerId: String): Uri =
        Uri.Builder()
            .scheme(URI_SCHEME)
            .authority(URI_RINGING)
            .appendPath(triggerId)
            .build()

    private const val URI_SCHEME = "alarmanativa"
    private const val URI_RINGING = "ringing"
    private const val REQUEST_OPEN_RINGING = 10
    private const val REQUEST_DISMISS = 11
    private const val REQUEST_SNOOZE = 12
    private val PENDING_INTENT_FLAGS =
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
}
