package com.bellseboss.alarma.alarm

import com.bellseboss.alarma.data.TriggerStore
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.first

/**
 * Mantiene consistente el estado persistido ([TriggerStore]) con los disparos registrados en el
 * sistema ([AlarmScheduler]). No corre en segundo plano: sólo se invoca al guardar, activar,
 * desactivar o eliminar un trigger, al apagarse el dispositivo y al cambiar el permiso de
 * alarmas exactas.
 */
class TriggerCoordinator(
    private val store: TriggerStore,
    private val scheduler: AlarmScheduler,
    private val clock: () -> Instant = { Instant.now() },
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) {

    /**
     * Deja el registro del sistema al día con [trigger]:
     * - deshabilitado → cancela cualquier disparo pendiente y devuelve `true`;
     * - alarma → programa el próximo [TriggerMath.nextAlarmAt];
     * - temporalizador → programa en `endsAtEpochMs`; si no tiene un instante futuro (o es
     *   nulo) lo calcula como ahora + `durationSeconds` y lo persiste en el store.
     *
     * Devuelve `false` si no se pudo programar (sin permiso de alarma exacta, error del sistema
     * o datos inválidos). Nunca lanza: el trigger persistido queda como está.
     */
    suspend fun apply(trigger: Trigger): Boolean {
        if (!trigger.enabled) {
            cancelSafely(trigger.id)
            return true
        }
        val now = clock()
        val fireAt: Long = when (trigger.kind) {
            TriggerKind.ALARM -> {
                val hour = trigger.hour
                val minute = trigger.minute
                if (hour == null || minute == null || hour !in 0..23 || minute !in 0..59) return false
                TriggerMath.nextAlarmAt(hour, minute, now, zone()).toEpochMilli()
            }

            TriggerKind.TIMER -> {
                val nowMs = now.toEpochMilli()
                val endsAt = trigger.endsAtEpochMs
                if (endsAt != null && endsAt > nowMs) {
                    endsAt
                } else {
                    val duration = trigger.durationSeconds
                    if (duration == null || duration <= 0) return false
                    val computed = TriggerMath.timerEndsAt(now, duration).toEpochMilli()
                    store.upsert(trigger.copy(endsAtEpochMs = computed))
                    computed
                }
            }
        }
        return scheduleSafely(trigger.id, fireAt)
    }

    /**
     * Reconcilia todo lo persistido con el sistema, sin UI: re-registra las alarmas habilitadas
     * en su próximo disparo, re-programa los temporalizadores futuros y completa (elimina) los
     * temporalizadores vencidos. Los triggers deshabilitados se cancelan.
     *
     * Devuelve los ids que quedaron sin disparo registrado (sin permiso de alarma exacta o
     * rechazo del sistema); esos triggers siguen persistidos para reintentar más tarde.
     */
    suspend fun reconcile(): Set<String> {
        val now = clock()
        val currentZone = zone()
        val nowMs = now.toEpochMilli()
        val unschedulable = mutableSetOf<String>()

        for (trigger in store.triggers.first()) {
            if (!trigger.enabled) {
                cancelSafely(trigger.id)
                continue
            }
            when (trigger.kind) {
                TriggerKind.ALARM -> {
                    val hour = trigger.hour
                    val minute = trigger.minute
                    val fireAt = if (hour != null && minute != null && hour in 0..23 && minute in 0..59) {
                        TriggerMath.nextAlarmAt(hour, minute, now, currentZone).toEpochMilli()
                    } else {
                        null
                    }
                    if (fireAt == null || !scheduleSafely(trigger.id, fireAt)) {
                        unschedulable += trigger.id
                    }
                }

                TriggerKind.TIMER -> {
                    val endsAt = trigger.endsAtEpochMs
                    if (endsAt == null || endsAt <= nowMs) {
                        store.completeFire(trigger.id)
                    } else if (!scheduleSafely(trigger.id, endsAt)) {
                        unschedulable += trigger.id
                    }
                }
            }
        }
        return unschedulable
    }

    private fun scheduleSafely(triggerId: String, fireAtEpochMs: Long): Boolean =
        try {
            scheduler.schedule(triggerId, fireAtEpochMs)
        } catch (e: SecurityException) {
            false
        }

    private fun cancelSafely(triggerId: String) {
        try {
            scheduler.cancel(triggerId)
        } catch (e: SecurityException) {
            // Sin permiso no hay nada registrado que cancelar.
        }
    }
}
