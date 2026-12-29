package com.bellseboss.alarma.alarm

import com.bellseboss.alarma.data.TriggerStore
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.first

/**
 * Mantiene consistente el estado persistido ([TriggerStore]) con los disparos registrados en el
 * sistema ([AlarmScheduler]). No corre en segundo plano: sólo se invoca al guardar, activar,
 * desactivar o eliminar un trigger, al apagarse el dispositivo, al cambiar el permiso de
 * alarmas exactas y en cada reanudación de la app (reconciliación con catch-up).
 */
class TriggerCoordinator(
    private val store: TriggerStore,
    private val scheduler: AlarmScheduler,
    private val clock: () -> Instant = { Instant.now() },
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) {

    companion object {
        /**
         * Ventana de catch-up (5 minutos, inclusive): una alarma o temporalizador cuyo disparo
         * ocurrió hace a lo sumo este tiempo se programa para sonar de inmediato al reconciliar,
         * en lugar de pasar al día siguiente o completarse.
         */
        const val CATCH_UP_GRACE_MS = 300_000L
    }

    /**
     * Deja el registro del sistema al día con [trigger]:
     * - deshabilitado → cancela cualquier disparo pendiente, limpia el posponer persistido
     *   ([Trigger.snoozedUntilEpochMs]) y devuelve `true`;
     * - alarma habilitada → delega en [AlarmFirePolicy.userPlan]: programa estrictamente la
     *   próxima ocurrencia posterior a ahora (nunca recupera una ocurrencia que acaba de pasar),
     *   limpia el posponer y marca la última ocurrencia previa como atendida
     *   ([Trigger.lastHandledOccurrenceEpochMs]). El trigger resultante se persiste en el store
     *   antes de programar, aunque el sistema no acepte el registro, para que una
     *   reconciliación posterior no recupere la ocurrencia que acaba de pasar. Si el plan no
     *   tiene instante de disparo ([AlarmRepeat.Date] ya pasada o en el instante exacto), la
     *   alarma queda persistida deshabilitada, se cancela su registro y se devuelve `true` (no
     *   se marca como no programable);
     * - temporalizador → programa en `endsAtEpochMs`; si no tiene un instante futuro (o es
     *   nulo) lo calcula como ahora + `durationSeconds` y lo persiste en el store.
     *
     * Devuelve `false` si no se pudo programar (sin permiso de alarma exacta, error del sistema
     * o datos inválidos). Nunca lanza.
     */
    suspend fun apply(trigger: Trigger): Boolean {
        if (!trigger.enabled) {
            cancelSafely(trigger.id)
            store.update(trigger.id) { it.copy(snoozedUntilEpochMs = null) }
            return true
        }
        val now = clock()
        val fireAt: Long = when (trigger.kind) {
            TriggerKind.ALARM -> {
                val plan = AlarmFirePolicy.userPlan(trigger, now, zone()) ?: return false
                store.update(trigger.id) { plan.trigger }
                val at = plan.fireAtEpochMs
                if (at == null) {
                    cancelSafely(trigger.id)
                    return true
                }
                at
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
     * Reconcilia todo lo persistido con el sistema, sin UI:
     * - trigger deshabilitado → se cancela su registro y no se toca el store;
     * - alarma habilitada → delega en [AlarmFirePolicy.reconcilePlan], en este orden:
     *   1. posponer estrictamente futuro → se programa en el posponer (se conserva);
     *   2. posponer vencido dentro de [CATCH_UP_GRACE_MS] (extremos inclusive) → se programa
     *      para ahora (se conserva el posponer);
     *   3. posponer obsoleto → se limpia y se sigue;
     *   4. última ocurrencia dentro de [CATCH_UP_GRACE_MS] (extremos inclusive) y posterior a
     *      [Trigger.lastHandledOccurrenceEpochMs] → catch-up para ahora;
     *   5. si no, la próxima ocurrencia según [Trigger.repeat]; una alarma [AlarmRepeat.Date]
     *      sin ocurrencia futura se persiste deshabilitada, se cancela su registro y no se marca
     *      como no programable.
     *   El trigger resultante sólo se persiste si cambió (posponer limpiado o deshabilitado).
     *   Si la política devuelve `null` (datos inválidos) el id queda como no programable;
     * - temporalizador habilitado → `endsAtEpochMs` si es futuro; ahora si venció dentro de la
     *   ventana; si no (o sin `endsAtEpochMs`) se elimina del store.
     *
     * Un catch-up que no se puede programar no se mueve al día siguiente ni se completa: el
     * trigger queda como está y su id se devuelve en el conjunto de no programables (sin
     * permiso de alarma exacta o rechazo del sistema), igual que cualquier otro fallo de
     * programación, para reintentar más tarde.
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
                    val plan = AlarmFirePolicy.reconcilePlan(
                        trigger,
                        now,
                        currentZone,
                        CATCH_UP_GRACE_MS,
                    )
                    if (plan == null) {
                        unschedulable += trigger.id
                        continue
                    }
                    if (plan.trigger != trigger) {
                        store.update(trigger.id) { plan.trigger }
                    }
                    val fireAt = plan.fireAtEpochMs
                    if (fireAt == null) {
                        cancelSafely(trigger.id)
                    } else if (!scheduleSafely(trigger.id, fireAt)) {
                        unschedulable += trigger.id
                    }
                }

                TriggerKind.TIMER -> {
                    val endsAt = trigger.endsAtEpochMs
                    val fireAt = when {
                        endsAt == null -> null
                        endsAt > nowMs -> endsAt
                        TriggerMath.isWithinCatchUpGrace(endsAt, nowMs, CATCH_UP_GRACE_MS) -> nowMs
                        else -> null
                    }
                    if (fireAt == null) {
                        store.delete(trigger.id)
                    } else if (!scheduleSafely(trigger.id, fireAt)) {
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
