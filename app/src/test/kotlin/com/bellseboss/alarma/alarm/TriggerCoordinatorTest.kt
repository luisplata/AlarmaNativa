package com.bellseboss.alarma.alarm

import com.bellseboss.alarma.data.TriggerStore
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TriggerCoordinatorTest {

    private val buenosAires = ZoneId.of("America/Argentina/Buenos_Aires")

    /** 10:00 del 2026-03-10 en Buenos Aires (UTC-3). */
    private val now = Instant.parse("2026-03-10T13:00:00Z")

    private fun coordinator(store: TriggerStore, scheduler: AlarmScheduler, at: Instant = now) =
        TriggerCoordinator(store, scheduler, clock = { at }, zone = { buenosAires })

    // ---- apply ----

    @Test
    fun `apply schedules an enabled alarm at its next fire time`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 11, minute = 0)
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()

        assertTrue(coordinator(store, scheduler).apply(alarm))

        assertEquals(mapOf("a1" to Instant.parse("2026-03-10T14:00:00Z").toEpochMilli()), scheduler.scheduled)
        assertEquals(listOf(alarm), store.current())
    }

    @Test
    fun `apply an alarm whose time already passed schedules it for tomorrow`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 9, minute = 0)
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()

        assertTrue(coordinator(store, scheduler).apply(alarm))

        assertEquals(Instant.parse("2026-03-11T12:00:00Z").toEpochMilli(), scheduler.scheduled["a1"])
    }

    @Test
    fun `apply replaces the previous registration of the same trigger`() = runTest {
        val store = InMemoryTriggerStore()
        val scheduler = RecordingScheduler()
        val subject = coordinator(store, scheduler)

        assertTrue(subject.apply(Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 0)))
        assertTrue(subject.apply(Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 12, minute = 0)))

        assertEquals(1, scheduler.scheduled.size)
        assertEquals(Instant.parse("2026-03-10T15:00:00Z").toEpochMilli(), scheduler.scheduled["a1"])
    }

    @Test
    fun `apply cancels a disabled alarm without scheduling it`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 11, minute = 0, enabled = false)
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()

        assertTrue(coordinator(store, scheduler).apply(alarm))

        assertTrue(scheduler.scheduled.isEmpty())
        assertEquals(listOf("a1"), scheduler.cancelled)
        assertEquals(listOf(alarm), store.current())
    }

    @Test
    fun `apply returns false and keeps the trigger when scheduling is not allowed`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 11, minute = 0)
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler(allowed = false)

        assertFalse(coordinator(store, scheduler).apply(alarm))

        assertTrue(scheduler.scheduled.isEmpty())
        assertEquals(listOf(alarm), store.current())
    }

    @Test
    fun `apply returns false when the scheduler throws SecurityException`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 11, minute = 0)
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler(throwingIds = setOf("a1"))

        assertFalse(coordinator(store, scheduler).apply(alarm))

        assertTrue(scheduler.scheduled.isEmpty())
        assertEquals(listOf(alarm), store.current())
    }

    @Test
    fun `apply an alarm with invalid fields fails without scheduling`() = runTest {
        val broken = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 25, minute = 0)
        val store = InMemoryTriggerStore(listOf(broken))
        val scheduler = RecordingScheduler()

        assertFalse(coordinator(store, scheduler).apply(broken))

        assertTrue(scheduler.scheduled.isEmpty())
    }

    @Test
    fun `apply a timer with a future endsAt schedules at that instant`() = runTest {
        val endsAt = Instant.parse("2026-03-10T13:05:00Z").toEpochMilli()
        val timer = Trigger(id = "t1", kind = TriggerKind.TIMER, durationSeconds = 300, endsAtEpochMs = endsAt)
        val store = InMemoryTriggerStore(listOf(timer))
        val scheduler = RecordingScheduler()

        assertTrue(coordinator(store, scheduler).apply(timer))

        assertEquals(endsAt, scheduler.scheduled["t1"])
        assertEquals(endsAt, store.get("t1")?.endsAtEpochMs)
    }

    @Test
    fun `apply a timer without endsAt computes and persists now plus duration`() = runTest {
        val timer = Trigger(id = "t1", kind = TriggerKind.TIMER, durationSeconds = 300)
        val store = InMemoryTriggerStore(listOf(timer))
        val scheduler = RecordingScheduler()
        val expected = Instant.parse("2026-03-10T13:05:00Z").toEpochMilli()

        assertTrue(coordinator(store, scheduler).apply(timer))

        assertEquals(expected, scheduler.scheduled["t1"])
        assertEquals(expected, store.get("t1")?.endsAtEpochMs)
    }

    @Test
    fun `apply a timer with an expired endsAt restarts it from now`() = runTest {
        val expired = Instant.parse("2026-03-10T12:59:00Z").toEpochMilli()
        val timer = Trigger(id = "t1", kind = TriggerKind.TIMER, durationSeconds = 300, endsAtEpochMs = expired)
        val store = InMemoryTriggerStore(listOf(timer))
        val scheduler = RecordingScheduler()
        val expected = Instant.parse("2026-03-10T13:05:00Z").toEpochMilli()

        assertTrue(coordinator(store, scheduler).apply(timer))

        assertEquals(expected, scheduler.scheduled["t1"])
        assertEquals(expected, store.get("t1")?.endsAtEpochMs)
    }

    @Test
    fun `apply a timer without endsAt or duration fails without crashing`() = runTest {
        val timer = Trigger(id = "t1", kind = TriggerKind.TIMER)
        val store = InMemoryTriggerStore(listOf(timer))
        val scheduler = RecordingScheduler()

        assertFalse(coordinator(store, scheduler).apply(timer))

        assertTrue(scheduler.scheduled.isEmpty())
        assertNull(store.get("t1")?.endsAtEpochMs)
    }

    // ---- reconcile ----

    @Test
    fun `reconcile schedules enabled alarms at their next fire`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 11, minute = 0)
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()

        val unschedulable = coordinator(store, scheduler).reconcile()

        assertTrue(unschedulable.isEmpty())
        assertEquals(Instant.parse("2026-03-10T14:00:00Z").toEpochMilli(), scheduler.scheduled["a1"])
    }

    @Test
    fun `reconcile cancels disabled alarms and does not schedule them`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 11, minute = 0, enabled = false)
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()

        val unschedulable = coordinator(store, scheduler).reconcile()

        assertTrue(unschedulable.isEmpty())
        assertTrue(scheduler.scheduled.isEmpty())
        assertEquals(listOf("a1"), scheduler.cancelled)
    }

    @Test
    fun `reconcile reschedules future timers and completes overdue ones`() = runTest {
        val futureEndsAt = Instant.parse("2026-03-10T13:05:00Z").toEpochMilli()
        val future = Trigger(id = "t1", kind = TriggerKind.TIMER, durationSeconds = 300, endsAtEpochMs = futureEndsAt)
        // 10 minutos antes de now: fuera de la ventana de catch-up de 5 minutos → se completa.
        val overdue = Trigger(
            id = "t2",
            kind = TriggerKind.TIMER,
            durationSeconds = 300,
            endsAtEpochMs = Instant.parse("2026-03-10T12:50:00Z").toEpochMilli(),
        )
        val withoutEnds = Trigger(id = "t3", kind = TriggerKind.TIMER, durationSeconds = 300)
        val store = InMemoryTriggerStore(listOf(future, overdue, withoutEnds))
        val scheduler = RecordingScheduler()

        val unschedulable = coordinator(store, scheduler).reconcile()

        assertTrue(unschedulable.isEmpty())
        assertEquals(mapOf("t1" to futureEndsAt), scheduler.scheduled)
        assertEquals(listOf("t2", "t3"), store.completedFires)
        assertEquals(listOf(future), store.current())
    }

    @Test
    fun `reconcile reports triggers that cannot be scheduled and keeps them stored`() = runTest {
        val a1 = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 11, minute = 0)
        val a2 = Trigger(id = "a2", kind = TriggerKind.ALARM, hour = 12, minute = 0)
        val t1 = Trigger(
            id = "t1",
            kind = TriggerKind.TIMER,
            durationSeconds = 300,
            endsAtEpochMs = Instant.parse("2026-03-10T13:05:00Z").toEpochMilli(),
        )
        val store = InMemoryTriggerStore(listOf(a1, a2, t1))
        val scheduler = RecordingScheduler(failingIds = setOf("a1", "t1"))

        val unschedulable = coordinator(store, scheduler).reconcile()

        assertEquals(setOf("a1", "t1"), unschedulable)
        assertEquals(
            mapOf("a2" to Instant.parse("2026-03-10T15:00:00Z").toEpochMilli()),
            scheduler.scheduled,
        )
        assertEquals(listOf(a1, a2, t1), store.current())
    }

    @Test
    fun `reconcile without exact alarm access reports every enabled trigger`() = runTest {
        val a1 = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 11, minute = 0)
        val t1 = Trigger(
            id = "t1",
            kind = TriggerKind.TIMER,
            durationSeconds = 300,
            endsAtEpochMs = Instant.parse("2026-03-10T13:05:00Z").toEpochMilli(),
        )
        val disabled = Trigger(id = "a0", kind = TriggerKind.ALARM, hour = 8, minute = 0, enabled = false)
        val store = InMemoryTriggerStore(listOf(a1, t1, disabled))
        val scheduler = RecordingScheduler(allowed = false)

        val unschedulable = coordinator(store, scheduler).reconcile()

        assertEquals(setOf("a1", "t1"), unschedulable)
        assertTrue(scheduler.scheduled.isEmpty())
    }

    @Test
    fun `reconcile catches SecurityException per trigger and continues with the rest`() = runTest {
        val a1 = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 11, minute = 0)
        val a2 = Trigger(id = "a2", kind = TriggerKind.ALARM, hour = 12, minute = 0)
        val store = InMemoryTriggerStore(listOf(a1, a2))
        val scheduler = RecordingScheduler(throwingIds = setOf("a1"))

        val unschedulable = coordinator(store, scheduler).reconcile()

        assertEquals(setOf("a1"), unschedulable)
        assertEquals(setOf("a2"), scheduler.scheduled.keys)
    }

    // ---- reconcile: catch-up ----

    @Test
    fun `reconcile catches up an alarm at its exact time`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 10, minute = 0)
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()

        val unschedulable = coordinator(store, scheduler, at = now).reconcile()

        assertTrue(unschedulable.isEmpty())
        assertEquals(mapOf("a1" to now.toEpochMilli()), scheduler.scheduled)
    }

    @Test
    fun `reconcile catches up an alarm that passed within the grace window`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 10, minute = 0)
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()
        val twoMinutesLater = now.plusSeconds(120) // 10:02 local

        val unschedulable = coordinator(store, scheduler, at = twoMinutesLater).reconcile()

        assertTrue(unschedulable.isEmpty())
        assertEquals(mapOf("a1" to twoMinutesLater.toEpochMilli()), scheduler.scheduled)
        assertEquals(listOf(alarm), store.current())
    }

    @Test
    fun `reconcile moves an alarm past the grace window to tomorrow`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 10, minute = 0)
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()
        val pastGrace = now.plusSeconds(301) // 10:05:01 local

        val unschedulable = coordinator(store, scheduler, at = pastGrace).reconcile()

        assertTrue(unschedulable.isEmpty())
        assertEquals(
            Instant.parse("2026-03-11T13:00:00Z").toEpochMilli(), // mañana 10:00 local
            scheduler.scheduled["a1"],
        )
    }

    @Test
    fun `reconcile catches up a timer at the exact moment it ends`() = runTest {
        val timer = Trigger(
            id = "t1",
            kind = TriggerKind.TIMER,
            durationSeconds = 300,
            endsAtEpochMs = now.toEpochMilli(),
        )
        val store = InMemoryTriggerStore(listOf(timer))
        val scheduler = RecordingScheduler()

        val unschedulable = coordinator(store, scheduler, at = now).reconcile()

        assertTrue(unschedulable.isEmpty())
        assertEquals(mapOf("t1" to now.toEpochMilli()), scheduler.scheduled)
        assertTrue(store.completedFires.isEmpty())
        assertEquals(listOf(timer), store.current())
    }

    @Test
    fun `reconcile catches up a timer that ended within the grace window`() = runTest {
        val timer = Trigger(
            id = "t1",
            kind = TriggerKind.TIMER,
            durationSeconds = 300,
            endsAtEpochMs = now.toEpochMilli() - 120_000,
        )
        val store = InMemoryTriggerStore(listOf(timer))
        val scheduler = RecordingScheduler()

        val unschedulable = coordinator(store, scheduler, at = now).reconcile()

        assertTrue(unschedulable.isEmpty())
        assertEquals(mapOf("t1" to now.toEpochMilli()), scheduler.scheduled)
        assertTrue(store.completedFires.isEmpty())
        assertEquals(listOf(timer), store.current())
    }

    @Test
    fun `reconcile completes a timer that ended past the grace window`() = runTest {
        val timer = Trigger(
            id = "t1",
            kind = TriggerKind.TIMER,
            durationSeconds = 300,
            endsAtEpochMs = now.toEpochMilli() - 300_001,
        )
        val store = InMemoryTriggerStore(listOf(timer))
        val scheduler = RecordingScheduler()

        val unschedulable = coordinator(store, scheduler, at = now).reconcile()

        assertTrue(unschedulable.isEmpty())
        assertTrue(scheduler.scheduled.isEmpty())
        assertEquals(listOf("t1"), store.completedFires)
        assertTrue(store.current().isEmpty())
    }

    @Test
    fun `reconcile reports a failed alarm catch-up and keeps it enabled`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 10, minute = 0)
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler(allowed = false)
        val twoMinutesLater = now.plusSeconds(120)

        val unschedulable = coordinator(store, scheduler, at = twoMinutesLater).reconcile()

        assertEquals(setOf("a1"), unschedulable)
        assertTrue(scheduler.scheduled.isEmpty())
        // No pasa a mañana ni se deshabilita: queda persistido y habilitado para reintentar.
        assertEquals(listOf(alarm), store.current())
        assertTrue(store.current().single().enabled)
    }

    @Test
    fun `reconcile reports a failed timer catch-up and does not complete it`() = runTest {
        val timer = Trigger(
            id = "t1",
            kind = TriggerKind.TIMER,
            durationSeconds = 300,
            endsAtEpochMs = now.toEpochMilli() - 120_000,
        )
        val store = InMemoryTriggerStore(listOf(timer))
        val scheduler = RecordingScheduler(allowed = false)

        val unschedulable = coordinator(store, scheduler, at = now).reconcile()

        assertEquals(setOf("t1"), unschedulable)
        assertTrue(scheduler.scheduled.isEmpty())
        assertTrue(store.completedFires.isEmpty())
        assertEquals(listOf(timer), store.current())
    }

    @Test
    fun `apply an alarm that just passed within the grace window still schedules tomorrow`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 10, minute = 0)
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()
        val twoMinutesLater = now.plusSeconds(120) // 10:02 local, dentro de la ventana de catch-up

        assertTrue(coordinator(store, scheduler, at = twoMinutesLater).apply(alarm))

        assertEquals(
            Instant.parse("2026-03-11T13:00:00Z").toEpochMilli(), // mañana 10:00 local
            scheduler.scheduled["a1"],
        )
    }
}

private class InMemoryTriggerStore(initial: List<Trigger> = emptyList()) : TriggerStore {

    private val state = MutableStateFlow(initial)
    val completedFires = mutableListOf<String>()

    override val triggers: Flow<List<Trigger>> = state

    fun current(): List<Trigger> = state.value

    override suspend fun upsert(trigger: Trigger) {
        state.update { list ->
            if (list.any { it.id == trigger.id }) {
                list.map { if (it.id == trigger.id) trigger else it }
            } else {
                list + trigger
            }
        }
    }

    override suspend fun delete(id: String) {
        state.update { list -> list.filterNot { it.id == id } }
    }

    override suspend fun setEnabled(id: String, enabled: Boolean) {
        state.update { list -> list.map { if (it.id == id) it.copy(enabled = enabled) else it } }
    }

    override suspend fun get(id: String): Trigger? = state.value.firstOrNull { it.id == id }

    override suspend fun update(id: String, transform: (Trigger) -> Trigger): Trigger? {
        val existing = state.value.firstOrNull { it.id == id } ?: return null
        val transformed = transform(existing)
        if (transformed.id != id || transformed.validate() != null) return null
        state.update { list -> list.map { if (it.id == id) transformed else it } }
        return transformed
    }

    override suspend fun completeFire(id: String) {
        completedFires += id
        state.update { list ->
            val target = list.firstOrNull { it.id == id } ?: return@update list
            when (target.kind) {
                TriggerKind.ALARM -> list.map { if (it.id == id) it.copy(enabled = false) else it }
                TriggerKind.TIMER -> list.filterNot { it.id == id }
            }
        }
    }
}

private class RecordingScheduler(
    private val allowed: Boolean = true,
    private val failingIds: Set<String> = emptySet(),
    private val throwingIds: Set<String> = emptySet(),
) : AlarmScheduler {

    val scheduled = mutableMapOf<String, Long>()
    val cancelled = mutableListOf<String>()

    override fun canScheduleExact(): Boolean = allowed

    override fun schedule(triggerId: String, fireAtEpochMs: Long): Boolean {
        if (triggerId in throwingIds) throw SecurityException("exact alarm access revoked")
        if (!allowed || triggerId in failingIds) return false
        scheduled[triggerId] = fireAtEpochMs
        return true
    }

    override fun cancel(triggerId: String) {
        cancelled += triggerId
        scheduled.remove(triggerId)
    }
}
