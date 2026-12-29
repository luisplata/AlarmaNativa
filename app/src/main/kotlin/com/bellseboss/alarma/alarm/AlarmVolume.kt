package com.bellseboss.alarma.alarm

/**
 * Curva pura del volumen creciente del timbre: empieza al 20 % de la escala del reproductor y
 * sube 10 puntos porcentuales cada 10 s hasta el 100 % a los 80 s, donde queda.
 *
 * Sólo calcula ganancias escalares del reproductor ([android.media.MediaPlayer.setVolume] y
 * [android.media.VolumeShaper]); nunca toca el volumen de las transmisiones del sistema
 * (`setStreamVolume`, `adjustStreamVolume`, `setStreamMute`) ni DND.
 */
object AlarmVolume {
    /** Ganancia inicial: 20 % de la escala del reproductor. */
    const val INITIAL_GAIN = 0.2f

    /** Ganancia máxima: 100 % de la escala del reproductor. */
    const val FINAL_GAIN = 1.0f

    /** Incremento por escalón: 10 puntos porcentuales. */
    const val STEP_GAIN = 0.1f

    /** Cada cuánto sube un escalón: 10 s. */
    const val STEP_INTERVAL_MS = 10_000L

    /** Duración total de la subida: 8 escalones de 10 s = 80 s. */
    const val RAMP_DURATION_MS = 80_000L

    /** 9 puntos de volumen: 0.2, 0.3, ..., 1.0. */
    val CURVE_GAINS: List<Float> = (20..100 step 10).map { it / 100f }

    /** 9 puntos de tiempo normalizados y uniformes: 0/8, 1/8, ..., 8/8. */
    val CURVE_TIMES: List<Float> = (0..8).map { it / 8f }

    /**
     * Ganancia en [elapsedMs] desde el inicio del timbre: [INITIAL_GAIN] en 0, +[STEP_GAIN] por
     * cada [STEP_INTERVAL_MS] completo y [FINAL_GAIN] desde [RAMP_DURATION_MS] en adelante
     * (siempre acotada entre [INITIAL_GAIN] y [FINAL_GAIN]).
     */
    fun gainAt(elapsedMs: Long): Float {
        if (elapsedMs <= 0L) return INITIAL_GAIN
        val maxStep = CURVE_GAINS.size - 1
        val step = (elapsedMs / STEP_INTERVAL_MS).coerceAtMost(maxStep.toLong()).toInt()
        return CURVE_GAINS[step]
    }
}
