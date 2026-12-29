package com.bellseboss.alarma.data

import com.bellseboss.alarma.alarm.Trigger
import com.bellseboss.alarma.alarm.TriggerKind
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Serialización pura de la lista de [Trigger] para el store `triggers_v1`.
 *
 * Formato: un registro por línea con los campos
 * `id|kind|enabled|hour|minute|durationSeconds|endsAtEpochMs|urlenc(label)`.
 * Los campos nulos se escriben vacíos; la etiqueta va codificada con
 * [URLEncoder] para que `|` y saltos de línea no rompan el formato.
 * Una cadena vacía representa una lista vacía. Al decodificar se descartan las
 * líneas inválidas sin afectar a las demás.
 */
object TriggerCodec {

    private const val SEPARATOR = "|"
    private const val FIELD_COUNT = 8
    private const val CHARSET = "UTF-8"

    fun encode(triggers: List<Trigger>): String =
        triggers.joinToString(separator = "\n") { encodeRecord(it) }

    fun decode(raw: String): List<Trigger> {
        if (raw.isEmpty()) return emptyList()
        return raw.split("\n").mapNotNull(::decodeRecord)
    }

    private fun encodeRecord(trigger: Trigger): String = listOf(
        trigger.id,
        trigger.kind.name,
        trigger.enabled.toString(),
        trigger.hour?.toString().orEmpty(),
        trigger.minute?.toString().orEmpty(),
        trigger.durationSeconds?.toString().orEmpty(),
        trigger.endsAtEpochMs?.toString().orEmpty(),
        URLEncoder.encode(trigger.label, CHARSET),
    ).joinToString(SEPARATOR)

    private fun decodeRecord(line: String): Trigger? {
        val fields = line.split(SEPARATOR)
        if (fields.size != FIELD_COUNT) return null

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
            TriggerKind.ALARM -> Trigger(
                id = id,
                kind = kind,
                label = label,
                enabled = enabled,
                hour = fields[3].toIntOrNull(),
                minute = fields[4].toIntOrNull(),
            )

            TriggerKind.TIMER -> Trigger(
                id = id,
                kind = kind,
                label = label,
                enabled = enabled,
                durationSeconds = fields[5].toLongOrNull(),
                endsAtEpochMs = fields[6].toLongOrNull(),
            )
        }
        return trigger.takeIf { it.validate() == null }
    }

    private fun String.isBlankOrInt(): Boolean = isEmpty() || toIntOrNull() != null

    private fun String.isBlankOrLong(): Boolean = isEmpty() || toLongOrNull() != null
}
