package com.bellseboss.alarma.alarm

import java.util.UUID

enum class TriggerKind { ALARM, TIMER }

/** Errores de validación de un [Trigger]. El mensaje se muestra tal cual en la UI. */
enum class TriggerError(val message: String) {
    INVALID_HOUR("La hora debe estar entre 0 y 23."),
    INVALID_MINUTE("Los minutos deben estar entre 0 y 59."),
    INVALID_DURATION("La duración debe estar entre 1 segundo y 24 horas."),
    LABEL_TOO_LONG("La etiqueta no puede superar los 60 caracteres."),
}

/**
 * Alarma o temporalizador persistido. Es una alarma si [kind] es [TriggerKind.ALARM]
 * (usa [hour] y [minute]) o un temporalizador si es [TriggerKind.TIMER] (usa
 * [durationSeconds] y [endsAtEpochMs], el instante en que debe sonar).
 */
data class Trigger(
    val id: String,
    val kind: TriggerKind,
    val label: String = "",
    val enabled: Boolean = true,
    val hour: Int? = null,
    val minute: Int? = null,
    val durationSeconds: Long? = null,
    val endsAtEpochMs: Long? = null,
) {
    /** Devuelve el primer error de validación, o `null` si el trigger es válido. */
    fun validate(): TriggerError? = when (kind) {
        TriggerKind.ALARM -> when {
            hour == null || hour !in HOUR_RANGE -> TriggerError.INVALID_HOUR
            minute == null || minute !in MINUTE_RANGE -> TriggerError.INVALID_MINUTE
            label.trim().length > MAX_LABEL_LENGTH -> TriggerError.LABEL_TOO_LONG
            else -> null
        }

        TriggerKind.TIMER -> when {
            durationSeconds == null || durationSeconds !in DURATION_RANGE -> TriggerError.INVALID_DURATION
            label.trim().length > MAX_LABEL_LENGTH -> TriggerError.LABEL_TOO_LONG
            else -> null
        }
    }

    companion object {
        const val MAX_LABEL_LENGTH = 60
        const val MAX_DURATION_SECONDS = 86_400L
        private val HOUR_RANGE = 0..23
        private val MINUTE_RANGE = 0..59
        private val DURATION_RANGE = 1L..MAX_DURATION_SECONDS

        /** Crea una alarma habilitada; la etiqueta se guarda recortada. */
        fun newAlarm(hour: Int, minute: Int, label: String = ""): Trigger = Trigger(
            id = UUID.randomUUID().toString(),
            kind = TriggerKind.ALARM,
            label = label.trim(),
            hour = hour,
            minute = minute,
        )

        /** Crea un temporalizador habilitado; la etiqueta se guarda recortada. */
        fun newTimer(durationSeconds: Long, label: String = ""): Trigger = Trigger(
            id = UUID.randomUUID().toString(),
            kind = TriggerKind.TIMER,
            label = label.trim(),
            durationSeconds = durationSeconds,
        )
    }
}
