package com.bellseboss.alarma.data

import com.bellseboss.alarma.alarm.AlarmRepeat
import com.bellseboss.alarma.alarm.Trigger
import com.bellseboss.alarma.alarm.TriggerKind
import java.net.URLDecoder
import java.net.URLEncoder
import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * Serialización pura de la lista de [Trigger] para el store `triggers_v2`.
 *
 * Formato v2: un registro por línea con 11 campos
 * `id|kind|enabled|hour|minute|durationSeconds|endsAtEpochMs|urlenc(label)|repeat|snoozedUntilEpochMs|lastHandledOccurrenceEpochMs`.
 * Los campos nulos se escriben vacíos y la etiqueta va codificada con [URLEncoder] para que `|`
 * y saltos de línea no rompan el formato.
 *
 * El campo `repeat` es un token sin `|` ni saltos de línea:
 * - `DAILY`
 * - `WEEKDAYS:<mask>` con el bit `1 shl (DayOfWeek.value - 1)` por día (lunes = bit 0; 1..127;
 *   127 equivale a diaria)
 * - `DATE:<epochDay>`
 * - `EVERY_N:<n>:<anchorEpochDay>` con `n` entre 2 y 365
 *
 * Las alarmas codifican su repetición y su estado por disparo; los temporalizadores codifican
 * siempre `DAILY` con los dos campos por disparo vacíos y los ignoran al decodificar.
 *
 * Al decodificar también se aceptan líneas legacy de 8 campos (sin repetición ni estado por
 * disparo): las alarmas quedan como [AlarmRepeat.Daily] con ambos campos en `null` y los
 * temporalizadores quedan igual. Una cadena vacía representa una lista vacía. Se descartan las
 * líneas inválidas sin afectar a las demás. La validación es estructural (sin reloj): una alarma
 * con [AlarmRepeat.Date] pasada se decodifica y la reconciliación se encarga de deshabilitarla.
 */
object TriggerCodec {

    private const val SEPARATOR = "|"
    private const val LEGACY_FIELD_COUNT = 8
    private const val FIELD_COUNT = 11
    private const val CHARSET = "UTF-8"

    private const val TOKEN_DAILY = "DAILY"
    private const val TOKEN_WEEKDAYS = "WEEKDAYS"
    private const val TOKEN_DATE = "DATE"
    private const val TOKEN_EVERY_N = "EVERY_N"
    private const val WEEKDAYS_FULL_MASK = 127
    private val WEEKDAYS_MASK_RANGE = 1..WEEKDAYS_FULL_MASK
    private val INTERVAL_RANGE = 2..365

    fun encode(triggers: List<Trigger>): String =
        triggers.joinToString(separator = "\n") { encodeRecord(it) }

    fun decode(raw: String): List<Trigger> {
        if (raw.isEmpty()) return emptyList()
        return raw.split("\n").mapNotNull(::decodeRecord)
    }

    private fun encodeRecord(trigger: Trigger): String {
        val isAlarm = trigger.kind == TriggerKind.ALARM
        return listOf(
            trigger.id,
            trigger.kind.name,
            trigger.enabled.toString(),
            trigger.hour?.toString().orEmpty(),
            trigger.minute?.toString().orEmpty(),
            trigger.durationSeconds?.toString().orEmpty(),
            trigger.endsAtEpochMs?.toString().orEmpty(),
            URLEncoder.encode(trigger.label, CHARSET),
            if (isAlarm) encodeRepeat(trigger.repeat) else TOKEN_DAILY,
            if (isAlarm) trigger.snoozedUntilEpochMs?.toString().orEmpty() else "",
            if (isAlarm) trigger.lastHandledOccurrenceEpochMs?.toString().orEmpty() else "",
        ).joinToString(SEPARATOR)
    }

    private fun encodeRepeat(repeat: AlarmRepeat): String = when (val normalized = repeat.normalized()) {
        AlarmRepeat.Daily -> TOKEN_DAILY
        is AlarmRepeat.Weekdays -> {
            val mask = normalized.days.fold(0) { acc, day -> acc or (1 shl (day.value - 1)) }
            "$TOKEN_WEEKDAYS:$mask"
        }

        is AlarmRepeat.Date -> "$TOKEN_DATE:${normalized.date.toEpochDay()}"
        is AlarmRepeat.EveryNDays ->
            "$TOKEN_EVERY_N:${normalized.days}:${normalized.anchor.toEpochDay()}"
    }

    private fun decodeRecord(line: String): Trigger? {
        val fields = line.split(SEPARATOR)
        val legacy = fields.size == LEGACY_FIELD_COUNT
        if (!legacy && fields.size != FIELD_COUNT) return null

        val id = fields[0]
        if (id.isBlank()) return null

        val kind = when (fields[1]) {
            TriggerKind.ALARM.name -> TriggerKind.ALARM
            TriggerKind.TIMER.name -> TriggerKind.TIMER
            else -> return null
        }

        val enabled = fields[2].toBooleanStrictOrNull() ?: return null

        // Cada campo numérico es opcional: vacío equivale a null, pero un valor no
        // numérico invalida la línea completa.
        if (!fields[3].isBlankOrInt()) return null
        if (!fields[4].isBlankOrInt()) return null
        if (!fields[5].isBlankOrLong()) return null
        if (!fields[6].isBlankOrLong()) return null

        val label = try {
            URLDecoder.decode(fields[7], CHARSET)
        } catch (e: IllegalArgumentException) {
            return null
        }

        val trigger = when (kind) {
            TriggerKind.ALARM -> {
                val repeat = if (legacy) {
                    AlarmRepeat.Daily
                } else {
                    decodeRepeat(fields[8]) ?: return null
                }
                // En una línea legacy no hay campos 9/10: se decodifican como null.
                val snoozedRaw = if (legacy) "" else fields[9]
                val handledRaw = if (legacy) "" else fields[10]
                if (!snoozedRaw.isBlankOrLong()) return null
                if (!handledRaw.isBlankOrLong()) return null
                Trigger(
                    id = id,
                    kind = kind,
                    label = label,
                    enabled = enabled,
                    hour = fields[3].toIntOrNull(),
                    minute = fields[4].toIntOrNull(),
                    repeat = repeat,
                    snoozedUntilEpochMs = snoozedRaw.toLongOrNull(),
                    lastHandledOccurrenceEpochMs = handledRaw.toLongOrNull(),
                )
            }

            TriggerKind.TIMER -> Trigger(
                id = id,
                kind = kind,
                label = label,
                enabled = enabled,
                durationSeconds = fields[5].toLongOrNull(),
                endsAtEpochMs = fields[6].toLongOrNull(),
            )
        }
        return trigger.copy(repeat = trigger.repeat.normalized()).takeIf { it.validate() == null }
    }

    private fun decodeRepeat(token: String): AlarmRepeat? {
        val parts = token.split(":")
        return when (parts.first()) {
            TOKEN_DAILY -> if (parts.size == 1) AlarmRepeat.Daily else null
            TOKEN_WEEKDAYS -> {
                if (parts.size != 2) return null
                val mask = parts[1].toIntOrNull() ?: return null
                if (mask !in WEEKDAYS_MASK_RANGE) return null
                val days = DayOfWeek.values()
                    .filter { day -> mask and (1 shl (day.value - 1)) != 0 }
                    .toSet()
                AlarmRepeat.Weekdays(days).normalized()
            }

            TOKEN_DATE -> {
                if (parts.size != 2) return null
                val epochDay = parts[1].toLongOrNull() ?: return null
                AlarmRepeat.Date(epochDay.toLocalDateOrNull() ?: return null)
            }

            TOKEN_EVERY_N -> {
                if (parts.size != 3) return null
                val days = parts[1].toIntOrNull() ?: return null
                if (days !in INTERVAL_RANGE) return null
                val anchorEpochDay = parts[2].toLongOrNull() ?: return null
                AlarmRepeat.EveryNDays(days, anchorEpochDay.toLocalDateOrNull() ?: return null)
            }

            else -> null
        }
    }

    private fun Long.toLocalDateOrNull(): LocalDate? = try {
        LocalDate.ofEpochDay(this)
    } catch (e: DateTimeException) {
        null
    }

    private fun String.isBlankOrInt(): Boolean = isEmpty() || toIntOrNull() != null

    private fun String.isBlankOrLong(): Boolean = isEmpty() || toLongOrNull() != null
}
