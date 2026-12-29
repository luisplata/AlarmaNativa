package com.bellseboss.alarma.alarm

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Cálculos puros de las ocurrencias de una alarma según su [AlarmRepeat]. No dependen de Android.
 *
 * Cada ocurrencia se arma con la fecha local de [zone] y la hora de pared
 * ([LocalDate.atTime] sobre la zona), igual que [TriggerMath]: en un cambio de horario de verano
 * la ocurrencia conserva la hora local (la brecha salta hacia adelante y la repetición usa la
 * primera ocurrencia, como [java.time.ZonedDateTime]).
 *
 * Precondiciones: [hour] en 0..23 y [minute] en 0..59.
 */
object AlarmRepeatMath {

    /**
     * Próxima ocurrencia de una alarma en [hour]:[minute] (hora local de [zone]) estrictamente
     * posterior a [after], o `null` si no hay ninguna:
     * - [AlarmRepeat.Daily]: [TriggerMath.nextAlarmAt].
     * - [AlarmRepeat.Weekdays]: el día seleccionado más cercano (hoy incluido) cuya ocurrencia sea
     *   posterior a [after]; como mucho recorre 7 días hacia adelante. Sin días elegidos no hay
     *   ocurrencias.
     * - [AlarmRepeat.Date]: su instante si es estrictamente posterior a [after]; si no, `null`.
     * - [AlarmRepeat.EveryNDays]: la menor ocurrencia `anchor + k * days` (k >= 0) estrictamente
     *   posterior a [after]; `null` si `days <= 0`.
     */
    fun nextOccurrence(
        repeat: AlarmRepeat,
        hour: Int,
        minute: Int,
        after: Instant,
        zone: ZoneId,
    ): Instant? = when (repeat) {
        AlarmRepeat.Daily -> TriggerMath.nextAlarmAt(hour = hour, minute = minute, now = after, zone = zone)
        is AlarmRepeat.Weekdays -> nextWeekday(repeat.days, hour, minute, after, zone)
        is AlarmRepeat.Date -> occurrenceAt(repeat.date, hour, minute, zone).takeIf { it.isAfter(after) }
        is AlarmRepeat.EveryNDays -> nextEveryNDays(repeat, hour, minute, after, zone)
    }

    /**
     * Última ocurrencia de una alarma en [hour]:[minute] (hora local de [zone]) que no es
     * posterior a [atOrBefore], o `null` si no hay ninguna:
     * - [AlarmRepeat.Daily]: [TriggerMath.previousAlarmAt].
     * - [AlarmRepeat.Weekdays]: el día seleccionado más cercano (hoy incluido) cuya ocurrencia no
     *   sea posterior a [atOrBefore]; como mucho recorre 7 días hacia atrás. Sin días elegidos no
     *   hay ocurrencias.
     * - [AlarmRepeat.Date]: su instante si no es posterior a [atOrBefore]; si no, `null`.
     * - [AlarmRepeat.EveryNDays]: la mayor ocurrencia `anchor + k * days` (k >= 0) que no sea
     *   posterior a [atOrBefore]; `null` si `days <= 0` o si [atOrBefore] es anterior al ancla.
     */
    fun previousOccurrence(
        repeat: AlarmRepeat,
        hour: Int,
        minute: Int,
        atOrBefore: Instant,
        zone: ZoneId,
    ): Instant? = when (repeat) {
        AlarmRepeat.Daily -> TriggerMath.previousAlarmAt(hour = hour, minute = minute, now = atOrBefore, zone = zone)
        is AlarmRepeat.Weekdays -> previousWeekday(repeat.days, hour, minute, atOrBefore, zone)
        is AlarmRepeat.Date ->
            occurrenceAt(repeat.date, hour, minute, zone).takeIf { !it.isAfter(atOrBefore) }

        is AlarmRepeat.EveryNDays -> previousEveryNDays(repeat, hour, minute, atOrBefore, zone)
    }

    private fun nextWeekday(
        days: Set<DayOfWeek>,
        hour: Int,
        minute: Int,
        after: Instant,
        zone: ZoneId,
    ): Instant? {
        if (days.isEmpty()) return null
        val today = after.atZone(zone).toLocalDate()
        for (offset in 0L..7L) {
            val date = today.plusDays(offset)
            if (date.dayOfWeek !in days) continue
            val occurrence = occurrenceAt(date, hour, minute, zone)
            if (occurrence.isAfter(after)) return occurrence
        }
        return null
    }

    private fun previousWeekday(
        days: Set<DayOfWeek>,
        hour: Int,
        minute: Int,
        atOrBefore: Instant,
        zone: ZoneId,
    ): Instant? {
        if (days.isEmpty()) return null
        val today = atOrBefore.atZone(zone).toLocalDate()
        for (offset in 0L..7L) {
            val date = today.minusDays(offset)
            if (date.dayOfWeek !in days) continue
            val occurrence = occurrenceAt(date, hour, minute, zone)
            if (!occurrence.isAfter(atOrBefore)) return occurrence
        }
        return null
    }

    private fun nextEveryNDays(
        repeat: AlarmRepeat.EveryNDays,
        hour: Int,
        minute: Int,
        after: Instant,
        zone: ZoneId,
    ): Instant? {
        val step = repeat.days.toLong()
        if (step <= 0L) return null
        val elapsedDays = ChronoUnit.DAYS.between(repeat.anchor, after.atZone(zone).toLocalDate())
        var k = Math.floorDiv(elapsedDays, step).coerceAtLeast(0L)
        while (true) {
            val occurrence = occurrenceAt(repeat.anchor.plusDays(k * step), hour, minute, zone)
            if (occurrence.isAfter(after)) return occurrence
            k++
        }
    }

    private fun previousEveryNDays(
        repeat: AlarmRepeat.EveryNDays,
        hour: Int,
        minute: Int,
        atOrBefore: Instant,
        zone: ZoneId,
    ): Instant? {
        val step = repeat.days.toLong()
        if (step <= 0L) return null
        val elapsedDays = ChronoUnit.DAYS.between(repeat.anchor, atOrBefore.atZone(zone).toLocalDate())
        var k = Math.floorDiv(elapsedDays, step)
        while (k >= 0L) {
            val occurrence = occurrenceAt(repeat.anchor.plusDays(k * step), hour, minute, zone)
            if (!occurrence.isAfter(atOrBefore)) return occurrence
            k--
        }
        return null
    }

    private fun occurrenceAt(date: LocalDate, hour: Int, minute: Int, zone: ZoneId): Instant =
        date.atTime(hour, minute).atZone(zone).toInstant()
}
