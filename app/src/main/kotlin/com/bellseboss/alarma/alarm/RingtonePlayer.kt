package com.bellseboss.alarma.alarm

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.provider.Settings
import android.util.Log

/**
 * Reproductor del timbre de alarma. Usa [MediaPlayer] en bucle con atributos de audio de
 * alarma (`USAGE_ALARM`), sin tocar volumen ni foco de audio: el sistema lo trata como sonido
 * de alarma, incluso en segundo plano mientras el servicio del timbre está en primer plano.
 *
 * [play] es el punto de extensión para el futuro: hoy reproduce el timbre de alarma
 * predeterminado del sistema (con cadena de respaldo si no se puede preparar); más adelante la
 * configuración podrá pasar otra URI sin cambiar el resto del timbre.
 */
class RingtonePlayer(context: Context) {

    private val appContext: Context = context.applicationContext
    private var player: MediaPlayer? = null

    /**
     * Arranca (o reinicia) el timbre en bucle con [uri]. Si esa URI falla al prepararse prueba
     * la cadena de respaldo alarma → notificación → tono de llamada; si ninguna se puede
     * reproducir lo registra y sigue sin sonido (la pantalla del timbre igual se muestra).
     */
    fun play(uri: Uri? = Settings.System.DEFAULT_ALARM_ALERT_URI) {
        stop()
        for (candidate in candidateUris(uri)) {
            val created = tryPlay(candidate)
            if (created != null) {
                player = created
                return
            }
        }
        Log.w(TAG, "No se pudo reproducir ningún timbre de alarma.")
    }

    /** Detiene y libera el reproductor: el silencio es inmediato. Es seguro llamarlo dos veces. */
    fun stop() {
        val current = player ?: return
        player = null
        try {
            if (current.isPlaying) current.stop()
        } catch (e: IllegalStateException) {
            Log.w(TAG, "El timbre ya estaba detenido.", e)
        }
        try {
            current.release()
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo liberar el reproductor del timbre.", e)
        }
    }

    private fun tryPlay(uri: Uri): MediaPlayer? {
        val mediaPlayer = MediaPlayer()
        return try {
            mediaPlayer.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            mediaPlayer.setDataSource(appContext, uri)
            mediaPlayer.isLooping = true
            mediaPlayer.prepare()
            mediaPlayer.start()
            mediaPlayer
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo preparar el timbre $uri; se prueba el siguiente.", e)
            try {
                mediaPlayer.release()
            } catch (releaseError: Exception) {
                Log.w(TAG, "No se pudo liberar el reproductor fallido.", releaseError)
            }
            null
        }
    }

    private fun candidateUris(preferred: Uri?): List<Uri> = listOfNotNull(
        preferred,
        Settings.System.DEFAULT_ALARM_ALERT_URI,
        Settings.System.DEFAULT_NOTIFICATION_URI,
        Settings.System.DEFAULT_RINGTONE_URI,
    ).distinct()

    private companion object {
        const val TAG = "AlarmaNativa"
    }
}
