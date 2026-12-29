package com.bellseboss.alarma.alarm

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.VolumeShaper
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log

/**
 * Reproductor del timbre de alarma. Usa [MediaPlayer] en bucle con atributos de audio de
 * alarma (`USAGE_ALARM`), sin tocar volumen ni foco de audio: el sistema lo trata como sonido
 * de alarma, incluso en segundo plano mientras el servicio del timbre está en primer plano.
 *
 * El volumen crece con [AlarmVolume]: cada timbre empieza al 20 % de la escala del reproductor
 * y sube 10 puntos porcentuales cada 10 s hasta el 100 % a los 80 s. La subida la aplica un
 * [VolumeShaper] con curva STEP sobre la ganancia del propio reproductor (nunca el volumen de
 * las transmisiones del sistema); si el dispositivo no puede crear el shaper se cae a un ticker
 * en el hilo principal que ajusta `setVolume` cada 10 s con [AlarmVolume.gainAt]. Cada [play]
 * crea un reproductor nuevo, así que el posponer reinicia la subida al 20 %.
 *
 * [play] es el punto de extensión para el futuro: hoy reproduce el timbre de alarma
 * predeterminado del sistema (con cadena de respaldo si no se puede preparar); más adelante la
 * configuración podrá pasar otra URI sin cambiar el resto del timbre.
 */
class RingtonePlayer(context: Context) {

    private val appContext: Context = context.applicationContext
    private var player: MediaPlayer? = null
    private var volumeShaper: VolumeShaper? = null
    private val handler = Handler(Looper.getMainLooper())
    private var fallbackTicker: Runnable? = null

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
                applyRamp(created)
                return
            }
        }
        Log.w(TAG, "No se pudo reproducir ningún timbre de alarma.")
    }

    /** Detiene y libera el reproductor: el silencio es inmediato. Es seguro llamarlo dos veces. */
    fun stop() {
        fallbackTicker?.let { handler.removeCallbacks(it) }
        fallbackTicker = null
        val current = player
        player = null
        if (current != null) {
            try {
                if (current.isPlaying) current.stop()
            } catch (e: IllegalStateException) {
                Log.w(TAG, "El timbre ya estaba detenido.", e)
            }
        }
        volumeShaper?.let { shaper ->
            try {
                shaper.close()
            } catch (e: Exception) {
                Log.w(TAG, "No se pudo liberar el VolumeShaper del timbre.", e)
            }
        }
        volumeShaper = null
        if (current != null) {
            try {
                current.release()
            } catch (e: Exception) {
                Log.w(TAG, "No se pudo liberar el reproductor del timbre.", e)
            }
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
            // Arranca en la ganancia inicial (20 %) tanto si luego aplica el shaper como si
            // cae al ticker: nunca hay un primer instante al 100 %.
            mediaPlayer.setVolume(AlarmVolume.INITIAL_GAIN, AlarmVolume.INITIAL_GAIN)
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

    /**
     * Aplica la subida de volumen al reproductor [target]: primero un [VolumeShaper] STEP con
     * la curva de [AlarmVolume] durante 80 s; si no se puede crear o iniciar, un ticker en el
     * hilo principal que ajusta `setVolume` con [AlarmVolume.gainAt] cada 10 s.
     */
    private fun applyRamp(target: MediaPlayer) {
        val startedAtMs = SystemClock.elapsedRealtime()
        val shaper = try {
            val configuration = VolumeShaper.Configuration.Builder()
                .setDuration(AlarmVolume.RAMP_DURATION_MS)
                .setInterpolatorType(VolumeShaper.Configuration.INTERPOLATOR_TYPE_STEP)
                .setCurve(
                    AlarmVolume.CURVE_TIMES.toFloatArray(),
                    AlarmVolume.CURVE_GAINS.toFloatArray(),
                )
                .build()
            val created = target.createVolumeShaper(configuration)
            try {
                created.apply(VolumeShaper.Operation.PLAY)
                created
            } catch (e: Exception) {
                try {
                    created.close()
                } catch (closeError: Exception) {
                    Log.w(TAG, "No se pudo cerrar el VolumeShaper fallido.", closeError)
                }
                throw e
            }
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo crear el VolumeShaper; se usa el ticker de respaldo.", e)
            null
        }
        if (shaper == null) {
            startFallbackTicker(target, startedAtMs)
            return
        }
        volumeShaper = shaper
        // El VolumeShaper escala ADEMÁS del volumen del reproductor: se deja el reproductor a
        // escala completa para que la curva 0.2..1.0 del shaper sea la ganancia efectiva. El
        // primer punto de la curva (0.2) ya está aplicado al crearlo, así que no hay salto.
        try {
            target.setVolume(AlarmVolume.FINAL_GAIN, AlarmVolume.FINAL_GAIN)
        } catch (e: IllegalStateException) {
            Log.w(TAG, "No se pudo ajustar el volumen base del timbre.", e)
        }
    }

    /**
     * Respaldo cuando el [VolumeShaper] no se puede crear: ajusta la ganancia del reproductor
     * cada [AlarmVolume.STEP_INTERVAL_MS] hasta llegar a [AlarmVolume.FINAL_GAIN]. Se detiene
     * al terminar la subida, si el reproductor cambia (otro [play]/[stop]) o si el reproductor
     * deja de aceptar `setVolume`.
     */
    private fun startFallbackTicker(target: MediaPlayer, startedAtMs: Long) {
        val ticker = object : Runnable {
            override fun run() {
                if (player !== target) return
                val gain = AlarmVolume.gainAt(SystemClock.elapsedRealtime() - startedAtMs)
                try {
                    target.setVolume(gain, gain)
                } catch (e: IllegalStateException) {
                    Log.w(TAG, "No se pudo aplicar el volumen del timbre; se detiene el ticker.", e)
                    fallbackTicker = null
                    return
                }
                if (gain < AlarmVolume.FINAL_GAIN) {
                    handler.postDelayed(this, AlarmVolume.STEP_INTERVAL_MS)
                } else {
                    fallbackTicker = null
                }
            }
        }
        fallbackTicker = ticker
        handler.postDelayed(ticker, AlarmVolume.STEP_INTERVAL_MS)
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
