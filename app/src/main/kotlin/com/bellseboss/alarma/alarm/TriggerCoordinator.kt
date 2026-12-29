package com.bellseboss.alarma.alarm

import com.bellseboss.alarma.data.TriggerStore
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.first

/** Resultado de [TriggerCoordinator.snooze]. */
enum class SnoozeOutcome {
    /** El posponer quedó persistido y programado para `ahora + 10 min`. */
    SNOOZED,

    /** El trigger no existe, está deshabilitado o no es una alarma: no se tocó nada. */
    NOT_APPLICABLE,

    /** El posponer quedó persistido, pero el sistema no aceptó el registro (se reintenta al reconciliar). */
    FAILED,
}

/** Resultado de [TriggerCoordinator.dismiss]. */
enum class DismissOutcome {
    /** Alarma con próxima ocurrencia: quedó habilitada y programada para esa ocurrencia. */
    REARMED,

    /** Alarma con próxima ocurrencia: quedó habilitada, pero el sistema no aceptó el registro ("no sonará"). */
    REARM_FAILED,

    /** Alarma sin ocurrencia futura (p. ej. [AlarmRepeat.Date] ya pasada): quedó deshabilitada y cancelada. */
    DISABLED,

    /** Temporalizador: se eliminó del store y se canceló su registro. */
    TIMER_DELETED,

    /** El trigger no existe, está deshabilitado o no había nada que hacer. */
    NOTHING,
}

/**
 * Mantiene consistente el estado persistido ([TriggerStore]) con los disparos registrados en el
 * sistema ([AlarmScheduler]). No corre en segundo plano: sólo se invoca al guardar, activar,
 * desactivar o eliminar un trigger, al apagarse el dispositivo, al cambiar el permiso de
 * alarmas exactas, en cada reanudación de la app (reconciliación con catch-up) y al posponer o
 * detener un timbre ([snooze], [dismiss]).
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

        /** Duración fija del posponer: 10 minutos desde el toque (absoluto, sobrescribe al anterior). */
        const val SNOOZE_MS = 600_000L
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

    /**
     * Posponer una alarma 10 minutos ([SNOOZE_MS]) desde [clock]: sólo aplica a alarmas
     * habilitadas ([TriggerKind.ALARM]); un temporalizador, un trigger inexistente o una alarma
     * deshabilitada no se tocan y devuelven [SnoozeOutcome.NOT_APPLICABLE].
     *
     * Dentro de [TriggerStore.update] deja la alarma habilitada y persiste
     * `snoozedUntilEpochMs = ahora + SNOOZE_MS` (sobrescribe cualquier posponer anterior, nunca
     * es aditivo) y `lastHandledOccurrenceEpochMs = max(actual, última ocurrencia ≤ ahora)`
     * ([AlarmFirePolicy.handledMark]). Luego programa el disparo en ese instante:
     * - programado → [SnoozeOutcome.SNOOZED];
     * - rechazado por el sistema (sin permiso de alarma exacta o [SecurityException]) →
     *   [SnoozeOutcome.FAILED] y el posponer queda persistido para que la reconciliación lo
     *   reintente.
     *
     * Es idempotente en el sentido de que repetir la llamada no acumula tiempo ni duplica
     * ocurrencias: cada llamada sobrescribe el posponer con el nuevo `ahora + 10 min` (la
     * invocación doble pantalla + servicio sólo desplaza el instante por la latencia del
     * servicio). No tiene límite de usos.
     */
    suspend fun snooze(id: String): SnoozeOutcome {
        val now = clock()
        val currentZone = zone()
        val snoozeUntil = now.toEpochMilli() + SNOOZE_MS
        var applicable = false
        val updated = store.update(id) { trigger ->
            if (trigger.kind != TriggerKind.ALARM || !trigger.enabled) {
                trigger
            } else {
                applicable = true
                trigger.copy(
                    snoozedUntilEpochMs = snoozeUntil,
                    lastHandledOccurrenceEpochMs = AlarmFirePolicy.handledMark(trigger, now, currentZone),
                )
            }
        }
        if (!applicable || updated == null) return SnoozeOutcome.NOT_APPLICABLE
        return if (scheduleSafely(id, snoozeUntil)) SnoozeOutcome.SNOOZED else SnoozeOutcome.FAILED
    }

    /**
     * Detener el timbre de un trigger:
     * - temporalizador (exista o no habilitado) → se elimina del store, se cancela su registro
     *   y devuelve [DismissOutcome.TIMER_DELETED] (inexistente → [DismissOutcome.NOTHING]);
     * - alarma habilitada → dentro de [TriggerStore.update] se limpia el posponer, se marca la
     *   última ocurrencia ≤ ahora como atendida ([AlarmFirePolicy.handledMark]) y se aplica la
     *   regla con [AlarmFirePolicy.userPlan] (estrictamente la próxima ocurrencia posterior a
     *   ahora; nunca recupera la ocurrencia recién detenida):
     *   - sin ocurrencia futura (p. ej. [AlarmRepeat.Date] ya pasada) → queda deshabilitada, se
     *     cancela su registro y devuelve [DismissOutcome.DISABLED];
     *   - con ocurrencia futura → queda habilitada y se programa: [DismissOutcome.REARMED] o,
     *     si el sistema rechaza el registro, [DismissOutcome.REARM_FAILED] (conserva el estado
     *     habilitado para marcar "no sonará" y reintentar al reconciliar);
     * - alarma inexistente, deshabilitada o con datos inválidos → [DismissOutcome.NOTHING].
     *
     * Es idempotente: repetir [dismiss] sobre la misma alarma recalcula la misma próxima
     * ocurrencia y la misma marca (el posponer ya está limpio), vuelve a programar el mismo
     * instante y devuelve [DismissOutcome.REARMED]; una alarma ya deshabilitada o eliminada
     * devuelve [DismissOutcome.NOTHING] sin efectos.
     */
    suspend fun dismiss(id: String): DismissOutcome {
        val now = clock()
        val currentZone = zone()
        val existing = store.get(id) ?: return DismissOutcome.NOTHING
        if (existing.kind == TriggerKind.TIMER) {
            store.delete(id)
            cancelSafely(id)
            return DismissOutcome.TIMER_DELETED
        }

        var plan: AlarmFirePolicy.Plan? = null
        val updated = store.update(id) { trigger ->
            if (trigger.kind != TriggerKind.ALARM || !trigger.enabled) {
                trigger
            } else {
                val userPlan = AlarmFirePolicy.userPlan(trigger, now, currentZone)
                if (userPlan == null) {
                    trigger
                } else {
                    plan = userPlan
                    userPlan.trigger
                }
            }
        }
        val applied = plan ?: return DismissOutcome.NOTHING
        if (updated == null) return DismissOutcome.NOTHING
        val fireAt = applied.fireAtEpochMs
        if (fireAt == null) {
            cancelSafely(id)
            return DismissOutcome.DISABLED
        }
        return if (scheduleSafely(id, fireAt)) DismissOutcome.REARMED else DismissOutcome.REARM_FAILED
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
