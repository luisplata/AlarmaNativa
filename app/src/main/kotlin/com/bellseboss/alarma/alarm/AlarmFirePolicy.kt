package com.bellseboss.alarma.alarm

import java.time.Instant
import java.time.ZoneId

/**
 * Política pura de disparo de alarmas: decide cuándo debe sonar una alarma y cómo queda su
 * estado por disparo ([Trigger.snoozedUntilEpochMs] y
 * [Trigger.lastHandledOccurrenceEpochMs]). No depende de Android ni del store: el reloj y la
 * zona se inyectan ([now], [zone]).
 *
 * Sólo aplica a alarmas ([TriggerKind.ALARM]) con hora, minuto y repetición válidos
 * ([Trigger.validateRepeat]); para cualquier otro trigger devuelve `null` y el llamador decide
 * (los temporalizadores no usan esta política).
 */
object AlarmFirePolicy {

    private val HOUR_RANGE = 0..23
    private val MINUTE_RANGE = 0..59

    /**
     * Decisión de disparo: el [trigger] que debe quedar persistido y el instante en que hay que
     * registrarlo en el sistema ([fireAtEpochMs]). Un [fireAtEpochMs] `null` significa que no
     * hay nada que programar: el trigger queda deshabilitado y hay que cancelar su registro.
     */
    data class Plan(val trigger: Trigger, val fireAtEpochMs: Long?)

    /**
     * Marca de última ocurrencia atendida: el mayor entre
     * [Trigger.lastHandledOccurrenceEpochMs] y la última ocurrencia de la alarma
     * ([AlarmRepeatMath.previousOccurrence]) hasta [now]. Si la alarma no tiene ocurrencias
     * previas (por ejemplo [AlarmRepeat.Date] futura), devuelve la marca actual. Considera
     * valores nulos: `null` sólo si no hay marca ni ocurrencia previa.
     */
    fun handledMark(trigger: Trigger, now: Instant, zone: ZoneId): Long? {
        val previous = previousOccurrenceMs(trigger, now, zone)
        val lastHandled = trigger.lastHandledOccurrenceEpochMs
        return when {
            previous == null -> lastHandled
            lastHandled == null -> previous
            else -> maxOf(lastHandled, previous)
        }
    }

    /**
     * Plan para una acción del usuario (guardar, activar, iniciar): programa estrictamente la
     * próxima ocurrencia posterior a [now] ([AlarmRepeatMath.nextOccurrence]), nunca recupera
     * una ocurrencia que acaba de pasar, limpia el posponer ([Trigger.snoozedUntilEpochMs]) y
     * marca la última ocurrencia previa como atendida ([handledMark]).
     *
     * Si no hay próxima ocurrencia ([AlarmRepeat.Date] ya pasada o en el instante exacto), el
     * trigger resultante queda deshabilitado y sin registro ([Plan.fireAtEpochMs] `null`).
     *
     * Devuelve `null` si el trigger no es una alarma o si su hora, minuto o repetición no son
     * válidos.
     */
    fun userPlan(trigger: Trigger, now: Instant, zone: ZoneId): Plan? {
        val fields = validatedFields(trigger) ?: return null
        val next = AlarmRepeatMath.nextOccurrence(
            repeat = trigger.repeat,
            hour = fields.hour,
            minute = fields.minute,
            after = now,
            zone = zone,
        )
        val planned = trigger.copy(
            snoozedUntilEpochMs = null,
            lastHandledOccurrenceEpochMs = handledMark(trigger, now, zone),
            enabled = next != null,
        )
        return Plan(trigger = planned, fireAtEpochMs = next?.toEpochMilli())
    }

    /**
     * Plan para reconciliar una alarma encendida (arranque, permiso de alarmas exactas,
     * reanudación), en este orden:
     * 1. [Trigger.snoozedUntilEpochMs] estrictamente posterior a [now] → se programa en el
     *    posponer (el trigger queda igual, conserva el posponer).
     * 2. posponer en o antes de [now] pero con una antigüedad de `0..graceMs` milisegundos
     *    (extremos inclusive) → se programa en [now] y se conserva el posponer.
     * 3. posponer más viejo que [graceMs] (obsoleto) → se limpia y se sigue con los pasos
     *    siguientes.
     * 4. la última ocurrencia ([AlarmRepeatMath.previousOccurrence]) está dentro de
     *    `0..graceMs` respecto de [now] y es posterior a
     *    [Trigger.lastHandledOccurrenceEpochMs] (si es `null`, cualquier ocurrencia previa
     *    cuenta) → se programa en [now] (catch-up de una ocurrencia sin atender).
     * 5. si no, se programa en la próxima ocurrencia estrictamente posterior a [now]
     *    ([AlarmRepeatMath.nextOccurrence]); si no hay ([AlarmRepeat.Date] sin futuro), el
     *    trigger queda deshabilitado y sin registro.
     *
     * Devuelve `null` si el trigger no es una alarma o si su hora, minuto o repetición no son
     * válidos.
     */
    fun reconcilePlan(trigger: Trigger, now: Instant, zone: ZoneId, graceMs: Long): Plan? {
        val fields = validatedFields(trigger) ?: return null
        val nowMs = now.toEpochMilli()

        val snooze = trigger.snoozedUntilEpochMs
        if (snooze != null) {
            if (snooze > nowMs) return Plan(trigger = trigger, fireAtEpochMs = snooze)
            if (TriggerMath.isWithinCatchUpGrace(snooze, nowMs, graceMs)) {
                return Plan(trigger = trigger, fireAtEpochMs = nowMs)
            }
        }
        val working = if (snooze != null) trigger.copy(snoozedUntilEpochMs = null) else trigger

        val previous = AlarmRepeatMath.previousOccurrence(
            repeat = trigger.repeat,
            hour = fields.hour,
            minute = fields.minute,
            atOrBefore = now,
            zone = zone,
        )?.toEpochMilli()
        val lastHandled = trigger.lastHandledOccurrenceEpochMs
        if (previous != null &&
            TriggerMath.isWithinCatchUpGrace(previous, nowMs, graceMs) &&
            previous > (lastHandled ?: Long.MIN_VALUE)
        ) {
            return Plan(trigger = working, fireAtEpochMs = nowMs)
        }

        val next = AlarmRepeatMath.nextOccurrence(
            repeat = trigger.repeat,
            hour = fields.hour,
            minute = fields.minute,
            after = now,
            zone = zone,
        )
        return if (next != null) {
            Plan(trigger = working, fireAtEpochMs = next.toEpochMilli())
        } else {
            Plan(trigger = working.copy(enabled = false), fireAtEpochMs = null)
        }
    }

    /** Hora y minuto de una alarma con repetición válida, o `null` si no aplica la política. */
    private fun validatedFields(trigger: Trigger): Fields? {
        if (trigger.kind != TriggerKind.ALARM) return null
        val hour = trigger.hour
        val minute = trigger.minute
        if (hour == null || hour !in HOUR_RANGE) return null
        if (minute == null || minute !in MINUTE_RANGE) return null
        if (Trigger.validateRepeat(trigger.repeat) != null) return null
        return Fields(hour = hour, minute = minute)
    }

    private fun previousOccurrenceMs(trigger: Trigger, now: Instant, zone: ZoneId): Long? {
        val fields = validatedFields(trigger) ?: return null
        return AlarmRepeatMath.previousOccurrence(
            repeat = trigger.repeat,
            hour = fields.hour,
            minute = fields.minute,
            atOrBefore = now,
            zone = zone,
        )?.toEpochMilli()
    }

    private data class Fields(val hour: Int, val minute: Int)
}
