package com.bellseboss.alarma.alarm

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Regla de repetición de una alarma. Los temporalizadores no tienen repetición.
 *
 * Las reglas con estado inválido pueden construirse (por ejemplo [Weekdays] sin días o
 * [EveryNDays] con un intervalo fuera de rango), pero la validación vive en
 * [Trigger.validateRepeat] y en [Trigger.validate].
 */
sealed interface AlarmRepeat {

    /** Todos los días a la hora de la alarma. Es la regla por defecto. */
    data object Daily : AlarmRepeat

    /** Días de la semana elegidos; al menos uno. Todos los siete días equivalen a [Daily]. */
    data class Weekdays(val days: Set<DayOfWeek>) : AlarmRepeat

    /** Una sola ocurrencia en [date] a la hora de la alarma. */
    data class Date(val date: LocalDate) : AlarmRepeat

    /**
     * Cada [days] días (2..365) a partir de [anchor], inclusive [anchor]. El ancla se fija al
     * guardar ([anchorFor]) y se vuelve a fijar en cada guardado.
     */
    data class EveryNDays(val days: Int, val anchor: LocalDate) : AlarmRepeat

    /**
     * Devuelve la versión canónica de esta regla: [Weekdays] con los siete días se convierte en
     * [Daily]; el resto queda igual.
     */
    fun normalized(): AlarmRepeat =
        if (this is Weekdays && days == AlarmRepeat.ALL_DAYS) Daily else this

    companion object {
        /** Los siete días de la semana, de lunes a domingo. */
        val ALL_DAYS: Set<DayOfWeek> = DayOfWeek.values().toSet()

        /**
         * Fecha ancla para [EveryNDays] al guardar una alarma en [hour]:[minute] (hora local de
         * [zone]): la fecha local de la próxima ocurrencia ([TriggerMath.nextAlarmAt]) respecto de
         * [now], es decir, hoy si la hora está estrictamente adelante y mañana si ya pasó o es la
         * hora exacta. En cambios de horario de verano se resuelve con la hora local, igual que
         * [TriggerMath.nextAlarmAt].
         */
        fun anchorFor(hour: Int, minute: Int, now: Instant, zone: ZoneId): LocalDate =
            TriggerMath.nextAlarmAt(hour = hour, minute = minute, now = now, zone = zone)
                .atZone(zone)
                .toLocalDate()
    }
}
