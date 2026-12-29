package com.bellseboss.alarma.ui

import com.bellseboss.alarma.alarm.AlarmRepeat
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Formato de fecha corta del resumen: `dd/MM/yyyy` (por ejemplo `31/12/2026`). */
private val SHORT_DATE_FORMAT: DateTimeFormatter =
    DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ROOT)

/** Formato de hora del posponer: `HH:mm` en 24 h (por ejemplo `07:41`). */
private val SNOOZE_TIME_FORMAT: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

/**
 * Textos que necesitan [repeatSummary] y [snoozeSummary] para armar el resumen de una alarma en la
 * lista. La UI los toma de `strings.xml` para respetar el idioma; las funciones son puras y
 * reciben estas etiquetas para poder probarse sin Android.
 *
 * [weekdayShort] tiene siete etiquetas en orden de [DayOfWeek] (lunes a domingo), de modo que
 * `weekdayShort[day.value - 1]` es la etiqueta de [day]. [everyNDays] y [snoozedUntil] son
 * plantillas de formato con un marcador posicional (`%1$d` y `%1$s` respectivamente).
 */
data class RepeatSummaryLabels(
    val daily: String,
    val everyNDays: String,
    val weekdayShort: List<String>,
    val snoozedUntil: String,
)

/**
 * Resumen breve de la regla de repetición [repeat] para la fila de la lista de alarmas:
 * - [AlarmRepeat.Daily]: [RepeatSummaryLabels.daily] ("Todos los días").
 * - [AlarmRepeat.Weekdays]: los días elegidos en orden de la semana separados por coma
 *   ("Lun, Mié, Vie"); los siete días equivalen a [AlarmRepeat.Daily].
 * - [AlarmRepeat.EveryNDays]: [RepeatSummaryLabels.everyNDays] con la cantidad de días
 *   ("Cada 5 días").
 * - [AlarmRepeat.Date]: la fecha en formato `dd/MM/yyyy` ("31/12/2026").
 */
fun repeatSummary(repeat: AlarmRepeat, labels: RepeatSummaryLabels): String =
    when (val rule = repeat.normalized()) {
        AlarmRepeat.Daily -> labels.daily
        is AlarmRepeat.Weekdays -> rule.days
            .sortedBy { it.value }
            .joinToString(", ") { day -> labels.weekdayShort[day.value - 1] }

        is AlarmRepeat.EveryNDays -> String.format(Locale.ROOT, labels.everyNDays, rule.days)
        is AlarmRepeat.Date -> formatShortDate(rule.date)
    }

/**
 * Texto de posponer para la fila de la lista: `null` si la alarma no está pospuesta
 * ([snoozedUntilEpochMs] nulo); si no, [RepeatSummaryLabels.snoozedUntil] con la hora local de
 * [zone] en 24 h ("Pospuesta hasta 07:41").
 */
fun snoozeSummary(
    snoozedUntilEpochMs: Long?,
    zone: ZoneId,
    labels: RepeatSummaryLabels,
): String? {
    if (snoozedUntilEpochMs == null) return null
    val time = Instant.ofEpochMilli(snoozedUntilEpochMs)
        .atZone(zone)
        .toLocalTime()
        .format(SNOOZE_TIME_FORMAT)
    return String.format(Locale.ROOT, labels.snoozedUntil, time)
}

/** Formatea una fecha como `dd/MM/yyyy` (por ejemplo `31/12/2026`), independiente del idioma. */
fun formatShortDate(date: LocalDate): String = date.format(SHORT_DATE_FORMAT)
