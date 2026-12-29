package com.bellseboss.alarma.alarm

import java.time.Instant
import java.time.ZoneId
import java.util.UUID

enum class TriggerKind { ALARM, TIMER }

/** Errores de validación de un [Trigger]. El mensaje se muestra tal cual en la UI. */
enum class TriggerError(val message: String) {
    INVALID_HOUR("La hora debe estar entre 0 y 23."),
    INVALID_MINUTE("Los minutos deben estar entre 0 y 59."),
    INVALID_DURATION("La duración debe estar entre 1 segundo y 24 horas."),
    NO_REPEAT_DAYS("Elegí al menos un día de la semana."),
    INVALID_INTERVAL_DAYS("El intervalo debe estar entre 2 y 365 días."),
    DATE_IN_PAST("La fecha y la hora deben ser posteriores a ahora."),
    LABEL_TOO_LONG("La etiqueta no puede superar los 60 caracteres."),
}

/**
 * Alarma o temporalizador persistido. Es una alarma si [kind] es [TriggerKind.ALARM]
 * (usa [hour] y [minute]) o un temporalizador si es [TriggerKind.TIMER] (usa
 * [durationSeconds] y [endsAtEpochMs], el instante en que debe sonar).
 *
 * Las alarmas además tienen una regla de repetición [repeat] y estado por disparo
 * ([snoozedUntilEpochMs] y [lastHandledOccurrenceEpochMs], inicialmente `null`); los
 * temporalizadores ignoran esos campos.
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
    val repeat: AlarmRepeat = AlarmRepeat.Daily,
    val snoozedUntilEpochMs: Long? = null,
    val lastHandledOccurrenceEpochMs: Long? = null,
) {
    /** Devuelve el primer error de validación, o `null` si el trigger es válido. */
    fun validate(): TriggerError? = when (kind) {
        TriggerKind.ALARM -> when {
            hour == null || hour !in HOUR_RANGE -> TriggerError.INVALID_HOUR
            minute == null || minute !in MINUTE_RANGE -> TriggerError.INVALID_MINUTE
            label.trim().length > MAX_LABEL_LENGTH -> TriggerError.LABEL_TOO_LONG
            else -> validateRepeat(repeat)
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
        private val INTERVAL_RANGE = 2..365

        /**
         * Valida las reglas de repetición que no dependen del reloj: [AlarmRepeat.Weekdays]
         * exige al menos un día ([TriggerError.NO_REPEAT_DAYS]) y [AlarmRepeat.EveryNDays] un
         * intervalo entre 2 y 365 días ([TriggerError.INVALID_INTERVAL_DAYS]).
         */
        fun validateRepeat(repeat: AlarmRepeat): TriggerError? = when (repeat) {
            AlarmRepeat.Daily -> null
            is AlarmRepeat.Weekdays ->
                if (repeat.days.isEmpty()) TriggerError.NO_REPEAT_DAYS else null

            is AlarmRepeat.Date -> null
            is AlarmRepeat.EveryNDays ->
                if (repeat.days !in INTERVAL_RANGE) TriggerError.INVALID_INTERVAL_DAYS else null
        }

        /**
         * Valida una alarma con las reglas que dependen del reloj (hora local de [zone]):
         * primero [hour] y [minute], luego [validateRepeat] y, para [AlarmRepeat.Date], que la
         * fecha a [hour]:[minute] sea estrictamente posterior a [now]
         * ([TriggerError.DATE_IN_PAST]). No valida la etiqueta: de eso se encarga
         * [Trigger.validate].
         */
        fun validateAlarm(
            repeat: AlarmRepeat,
            hour: Int?,
            minute: Int?,
            now: Instant,
            zone: ZoneId,
        ): TriggerError? {
            if (hour == null || hour !in HOUR_RANGE) return TriggerError.INVALID_HOUR
            if (minute == null || minute !in MINUTE_RANGE) return TriggerError.INVALID_MINUTE
            validateRepeat(repeat)?.let { return it }
            if (repeat is AlarmRepeat.Date) {
                val occurrence = repeat.date.atTime(hour, minute).atZone(zone).toInstant()
                if (!occurrence.isAfter(now)) return TriggerError.DATE_IN_PAST
            }
            return null
        }

        /**
         * Crea una alarma habilitada; la etiqueta se guarda recortada y la repetición se
         * normaliza ([AlarmRepeat.normalized]): siete días de la semana quedan como
         * [AlarmRepeat.Daily].
         */
        fun newAlarm(
            hour: Int,
            minute: Int,
            label: String = "",
            repeat: AlarmRepeat = AlarmRepeat.Daily,
        ): Trigger = Trigger(
            id = UUID.randomUUID().toString(),
            kind = TriggerKind.ALARM,
            label = label.trim(),
            hour = hour,
            minute = minute,
            repeat = repeat.normalized(),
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
