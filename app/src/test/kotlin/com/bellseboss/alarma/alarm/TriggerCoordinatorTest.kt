package com.bellseboss.alarma.alarm

import com.bellseboss.alarma.data.TriggerCodec
import com.bellseboss.alarma.data.TriggerStore
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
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
        // La ocurrencia previa (ayer 11:00 local = 14:00 UTC) queda marcada como atendida.
        assertEquals(listOf(alarm.copy(lastHandledOccurrenceEpochMs = Instant.parse("2026-03-09T14:00:00Z").toEpochMilli())), store.current())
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
        // La marca de ocurrencia atendida igual queda persistida: una reconciliación posterior
        // no recupera la ocurrencia que acaba de pasar.
        assertEquals(
            listOf(alarm.copy(lastHandledOccurrenceEpochMs = Instant.parse("2026-03-09T14:00:00Z").toEpochMilli())),
            store.current(),
        )
    }

    @Test
    fun `apply returns false when the scheduler throws SecurityException`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 11, minute = 0)
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler(throwingIds = setOf("a1"))

        assertFalse(coordinator(store, scheduler).apply(alarm))

        assertTrue(scheduler.scheduled.isEmpty())
        assertEquals(
            listOf(alarm.copy(lastHandledOccurrenceEpochMs = Instant.parse("2026-03-09T14:00:00Z").toEpochMilli())),
            store.current(),
        )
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
    fun `apply rejects invalid hour, minute or repeat fields`() = runTest {
        val invalid = listOf(
            Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 25, minute = 0),
            Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 60),
            Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 30, repeat = AlarmRepeat.Weekdays(emptySet())),
            Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 30, repeat = AlarmRepeat.EveryNDays(1, LocalDate.of(2026, 3, 10))),
            Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 30, repeat = AlarmRepeat.EveryNDays(366, LocalDate.of(2026, 3, 10))),
        )
        for (broken in invalid) {
            val store = InMemoryTriggerStore(listOf(broken))
            val scheduler = RecordingScheduler()

            assertFalse(coordinator(store, scheduler).apply(broken))

            assertTrue(scheduler.scheduled.isEmpty())
            assertEquals(listOf(broken), store.current())
        }
    }

    @Test
    fun `apply an alarm that just passed schedules tomorrow and marks the occurrence handled`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 30)
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()

        assertTrue(coordinator(store, scheduler).apply(alarm))

        // 07:30 local ya pasó (son las 10:00): mañana 07:30 en Buenos Aires = 10:30 UTC.
        assertEquals(
            mapOf("a1" to Instant.parse("2026-03-11T10:30:00Z").toEpochMilli()),
            scheduler.scheduled,
        )
        val stored = store.current().single()
        assertEquals(Instant.parse("2026-03-10T10:30:00Z").toEpochMilli(), stored.lastHandledOccurrenceEpochMs)
        assertTrue(stored.enabled)
        assertNull(stored.snoozedUntilEpochMs)
    }

    @Test
    fun `apply clears an existing snooze`() = runTest {
        val snoozedUntil = Instant.parse("2026-03-10T13:10:00Z").toEpochMilli()
        val alarm = Trigger(
            id = "a1",
            kind = TriggerKind.ALARM,
            hour = 7,
            minute = 30,
            snoozedUntilEpochMs = snoozedUntil,
        )
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()

        assertTrue(coordinator(store, scheduler).apply(alarm))

        assertEquals(
            mapOf("a1" to Instant.parse("2026-03-11T10:30:00Z").toEpochMilli()),
            scheduler.scheduled,
        )
        val stored = store.current().single()
        assertNull(stored.snoozedUntilEpochMs)
        assertEquals(Instant.parse("2026-03-10T10:30:00Z").toEpochMilli(), stored.lastHandledOccurrenceEpochMs)
    }

    @Test
    fun `apply a weekday alarm schedules the next selected weekday`() = runTest {
        // Martes 10:00 local: con Lun/Mié/Vie a las 09:00 la próxima es el miércoles 09:00.
        val alarm = Trigger(
            id = "a1",
            kind = TriggerKind.ALARM,
            hour = 9,
            minute = 0,
            repeat = AlarmRepeat.Weekdays(setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY)),
        )
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()

        assertTrue(coordinator(store, scheduler).apply(alarm))

        assertEquals(
            mapOf("a1" to Instant.parse("2026-03-11T12:00:00Z").toEpochMilli()),
            scheduler.scheduled,
        )
        val stored = store.current().single()
        // La última ocurrencia previa fue el lunes 09:00 local = 12:00 UTC.
        assertEquals(Instant.parse("2026-03-09T12:00:00Z").toEpochMilli(), stored.lastHandledOccurrenceEpochMs)
    }

    @Test
    fun `apply a future date alarm schedules its instant`() = runTest {
        val alarm = Trigger(
            id = "a1",
            kind = TriggerKind.ALARM,
            hour = 7,
            minute = 30,
            repeat = AlarmRepeat.Date(LocalDate.of(2026, 3, 15)),
        )
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()

        assertTrue(coordinator(store, scheduler).apply(alarm))

        assertEquals(
            mapOf("a1" to Instant.parse("2026-03-15T10:30:00Z").toEpochMilli()),
            scheduler.scheduled,
        )
        val stored = store.current().single()
        assertTrue(stored.enabled)
        // Una fecha futura no tiene ocurrencia previa: la marca sigue nula.
        assertNull(stored.lastHandledOccurrenceEpochMs)
    }

    @Test
    fun `apply an expired date alarm disables it and returns true`() = runTest {
        val alarm = Trigger(
            id = "a1",
            kind = TriggerKind.ALARM,
            hour = 7,
            minute = 30,
            repeat = AlarmRepeat.Date(LocalDate.of(2026, 3, 9)),
        )
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()

        assertTrue(coordinator(store, scheduler).apply(alarm))

        assertTrue(scheduler.scheduled.isEmpty())
        assertEquals(listOf("a1"), scheduler.cancelled)
        val stored = store.current().single()
        assertFalse(stored.enabled)
        assertEquals(Instant.parse("2026-03-09T10:30:00Z").toEpochMilli(), stored.lastHandledOccurrenceEpochMs)
    }

    @Test
    fun `apply an every n days alarm schedules the anchored occurrence`() = runTest {
        // Ancla 2026-01-01 + 3k días: la última fue el 2026-03-08 07:00 y la próxima es el 2026-03-11 07:00.
        val alarm = Trigger(
            id = "a1",
            kind = TriggerKind.ALARM,
            hour = 7,
            minute = 0,
            repeat = AlarmRepeat.EveryNDays(3, LocalDate.of(2026, 1, 1)),
        )
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()

        assertTrue(coordinator(store, scheduler).apply(alarm))

        assertEquals(
            mapOf("a1" to Instant.parse("2026-03-11T10:00:00Z").toEpochMilli()),
            scheduler.scheduled,
        )
        assertEquals(
            Instant.parse("2026-03-08T10:00:00Z").toEpochMilli(),
            store.current().single().lastHandledOccurrenceEpochMs,
        )
    }

    @Test
    fun `apply a disabled alarm cancels and clears its snooze`() = runTest {
        val alarm = Trigger(
            id = "a1",
            kind = TriggerKind.ALARM,
            hour = 7,
            minute = 30,
            enabled = false,
            snoozedUntilEpochMs = Instant.parse("2026-03-10T13:10:00Z").toEpochMilli(),
        )
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()

        assertTrue(coordinator(store, scheduler).apply(alarm))

        assertTrue(scheduler.scheduled.isEmpty())
        assertEquals(listOf("a1"), scheduler.cancelled)
        assertNull(store.current().single().snoozedUntilEpochMs)
        assertFalse(store.current().single().enabled)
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
        // Reconciliar no marca la ocurrencia previa como atendida: sólo aplica la política.
        assertEquals(listOf(alarm), store.current())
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
        assertEquals(listOf("t2", "t3"), store.deleted)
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
        assertEquals(listOf("t1"), store.deleted)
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
        assertEquals(
            Instant.parse("2026-03-10T13:00:00Z").toEpochMilli(),
            store.current().single().lastHandledOccurrenceEpochMs,
        )
    }

    // ---- reconcile: ventana de gracia, repetición y estado por disparo ----

    @Test
    fun `reconcile catches up an alarm at the grace boundary inclusive`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 10, minute = 0)
        val exactlyAtBoundary = now.plusMillis(300_000) // 10:05:00.000 local
        val storeAtBoundary = InMemoryTriggerStore(listOf(alarm))
        val schedulerAtBoundary = RecordingScheduler()

        val unschedulableAtBoundary = coordinator(storeAtBoundary, schedulerAtBoundary, at = exactlyAtBoundary).reconcile()

        assertTrue(unschedulableAtBoundary.isEmpty())
        assertEquals(mapOf("a1" to exactlyAtBoundary.toEpochMilli()), schedulerAtBoundary.scheduled)
        assertEquals(listOf(alarm), storeAtBoundary.current())

        val oneMsLater = now.plusMillis(300_001) // 10:05:00.001 local
        val storeLater = InMemoryTriggerStore(listOf(alarm))
        val schedulerLater = RecordingScheduler()

        val unschedulableLater = coordinator(storeLater, schedulerLater, at = oneMsLater).reconcile()

        assertTrue(unschedulableLater.isEmpty())
        assertEquals(
            mapOf("a1" to Instant.parse("2026-03-11T13:00:00Z").toEpochMilli()), // mañana 10:00 local
            schedulerLater.scheduled,
        )
        assertEquals(listOf(alarm), storeLater.current())
    }

    @Test
    fun `reconcile catches up a weekday alarm and else schedules the next selected day`() = runTest {
        // Martes 10:00 local: una alarma de Martes/Jueves a las 09:58 pasó hace 2 minutos → ahora.
        val todayAlarm = Trigger(
            id = "a1",
            kind = TriggerKind.ALARM,
            hour = 9,
            minute = 58,
            repeat = AlarmRepeat.Weekdays(setOf(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY)),
        )
        val store = InMemoryTriggerStore(listOf(todayAlarm))
        val scheduler = RecordingScheduler()

        val unschedulable = coordinator(store, scheduler, at = now).reconcile()

        assertTrue(unschedulable.isEmpty())
        assertEquals(mapOf("a1" to now.toEpochMilli()), scheduler.scheduled)
        assertEquals(listOf(todayAlarm), store.current())

        // Lunes/Miércoles/Viernes a las 09:00, martes 10:00: fuera de gracia → miércoles 09:00.
        val nextDayAlarm = Trigger(
            id = "a2",
            kind = TriggerKind.ALARM,
            hour = 9,
            minute = 0,
            repeat = AlarmRepeat.Weekdays(setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY)),
        )
        val nextStore = InMemoryTriggerStore(listOf(nextDayAlarm))
        val nextScheduler = RecordingScheduler()

        val nextUnschedulable = coordinator(nextStore, nextScheduler, at = now).reconcile()

        assertTrue(nextUnschedulable.isEmpty())
        assertEquals(
            mapOf("a2" to Instant.parse("2026-03-11T12:00:00Z").toEpochMilli()),
            nextScheduler.scheduled,
        )
    }

    @Test
    fun `reconcile catches up an every n days alarm`() = runTest {
        // Ancla 2026-01-01 + 3k días: la ocurrencia 2026-03-08 07:00 pasó hace 2 minutos.
        val alarm = Trigger(
            id = "a1",
            kind = TriggerKind.ALARM,
            hour = 7,
            minute = 0,
            repeat = AlarmRepeat.EveryNDays(3, LocalDate.of(2026, 1, 1)),
        )
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()
        val atOccurrence = Instant.parse("2026-03-08T10:02:00Z") // 07:02 local

        val unschedulable = coordinator(store, scheduler, at = atOccurrence).reconcile()

        assertTrue(unschedulable.isEmpty())
        assertEquals(mapOf("a1" to atOccurrence.toEpochMilli()), scheduler.scheduled)
        assertEquals(listOf(alarm), store.current())
    }

    @Test
    fun `reconcile catches up a date alarm within grace and disables it beyond`() = runTest {
        // Fecha de hoy a las 09:58, ahora 10:00 → catch-up para ahora.
        val caughtUp = Trigger(
            id = "a1",
            kind = TriggerKind.ALARM,
            hour = 9,
            minute = 58,
            repeat = AlarmRepeat.Date(LocalDate.of(2026, 3, 10)),
        )
        val store = InMemoryTriggerStore(listOf(caughtUp))
        val scheduler = RecordingScheduler()

        val unschedulable = coordinator(store, scheduler, at = now).reconcile()

        assertTrue(unschedulable.isEmpty())
        assertEquals(mapOf("a1" to now.toEpochMilli()), scheduler.scheduled)
        assertEquals(listOf(caughtUp), store.current())

        // Fecha de hoy a las 09:54, ahora 10:00 → 6 minutos, fuera de gracia → deshabilitada.
        val expired = Trigger(
            id = "a2",
            kind = TriggerKind.ALARM,
            hour = 9,
            minute = 54,
            repeat = AlarmRepeat.Date(LocalDate.of(2026, 3, 10)),
        )
        val expiredStore = InMemoryTriggerStore(listOf(expired))
        val expiredScheduler = RecordingScheduler()

        val expiredUnschedulable = coordinator(expiredStore, expiredScheduler, at = now).reconcile()

        assertTrue(expiredUnschedulable.isEmpty())
        assertTrue(expiredScheduler.scheduled.isEmpty())
        assertEquals(listOf("a2"), expiredScheduler.cancelled)
        assertEquals(listOf(expired.copy(enabled = false)), expiredStore.current())
    }

    @Test
    fun `reconcile disables a passed date alarm`() = runTest {
        val alarm = Trigger(
            id = "a1",
            kind = TriggerKind.ALARM,
            hour = 7,
            minute = 30,
            repeat = AlarmRepeat.Date(LocalDate.of(2026, 3, 9)),
        )
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()

        val unschedulable = coordinator(store, scheduler, at = now).reconcile()

        assertTrue(unschedulable.isEmpty())
        assertTrue(scheduler.scheduled.isEmpty())
        assertEquals(listOf("a1"), scheduler.cancelled)
        assertEquals(listOf(alarm.copy(enabled = false)), store.current())
    }

    @Test
    fun `reconcile does not catch up an occurrence that was already handled`() = runTest {
        // Detenida a las 07:31 (ocurrencia 07:30 marcada), reconciliada a las 07:34 → mañana.
        val stoppedAt = Trigger(
            id = "a1",
            kind = TriggerKind.ALARM,
            hour = 7,
            minute = 30,
            lastHandledOccurrenceEpochMs = Instant.parse("2026-03-10T10:30:00Z").toEpochMilli(),
        )
        val store = InMemoryTriggerStore(listOf(stoppedAt))
        val scheduler = RecordingScheduler()
        val at = Instant.parse("2026-03-10T10:34:00Z") // 07:34 local

        val unschedulable = coordinator(store, scheduler, at = at).reconcile()

        assertTrue(unschedulable.isEmpty())
        assertEquals(
            mapOf("a1" to Instant.parse("2026-03-11T10:30:00Z").toEpochMilli()), // mañana 07:30 local
            scheduler.scheduled,
        )
        assertEquals(listOf(stoppedAt), store.current())
    }

    @Test
    fun `reconcile schedules an alarm at a future snooze`() = runTest {
        val snoozedUntil = Instant.parse("2026-03-10T10:41:00Z").toEpochMilli() // 07:41 local
        val alarm = Trigger(
            id = "a1",
            kind = TriggerKind.ALARM,
            hour = 7,
            minute = 30,
            snoozedUntilEpochMs = snoozedUntil,
        )
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()
        val at = Instant.parse("2026-03-10T10:33:00Z") // 07:33 local

        val unschedulable = coordinator(store, scheduler, at = at).reconcile()

        assertTrue(unschedulable.isEmpty())
        assertEquals(mapOf("a1" to snoozedUntil), scheduler.scheduled)
        assertEquals(listOf(alarm), store.current())
        assertEquals(snoozedUntil, store.current().single().snoozedUntilEpochMs)
    }

    @Test
    fun `reconcile schedules an alarm at now when its snooze is within grace`() = runTest {
        val snoozedUntil = Instant.parse("2026-03-10T10:30:00Z").toEpochMilli() // 07:30 local
        val alarm = Trigger(
            id = "a1",
            kind = TriggerKind.ALARM,
            hour = 7,
            minute = 30,
            snoozedUntilEpochMs = snoozedUntil,
        )
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()
        val at = Instant.parse("2026-03-10T10:32:00Z") // 07:32 local, 2 minutos después

        val unschedulable = coordinator(store, scheduler, at = at).reconcile()

        assertTrue(unschedulable.isEmpty())
        assertEquals(mapOf("a1" to at.toEpochMilli()), scheduler.scheduled)
        // El posponer se conserva: sólo se limpia cuando es obsoleto.
        assertEquals(listOf(alarm), store.current())
    }

    @Test
    fun `reconcile snooze grace boundary is inclusive`() = runTest {
        val snoozedUntil = Instant.parse("2026-03-10T10:30:00Z").toEpochMilli() // 07:30 local
        val alarm = Trigger(
            id = "a1",
            kind = TriggerKind.ALARM,
            hour = 7,
            minute = 30,
            snoozedUntilEpochMs = snoozedUntil,
        )

        val exactlyAtBoundary = Instant.parse("2026-03-10T10:35:00.000Z")
        val storeAtBoundary = InMemoryTriggerStore(listOf(alarm))
        val schedulerAtBoundary = RecordingScheduler()

        val unschedulableAtBoundary = coordinator(storeAtBoundary, schedulerAtBoundary, at = exactlyAtBoundary).reconcile()

        assertTrue(unschedulableAtBoundary.isEmpty())
        assertEquals(mapOf("a1" to exactlyAtBoundary.toEpochMilli()), schedulerAtBoundary.scheduled)
        assertEquals(listOf(alarm), storeAtBoundary.current())

        val oneMsLater = Instant.parse("2026-03-10T10:35:00.001Z")
        val storeLater = InMemoryTriggerStore(listOf(alarm))
        val schedulerLater = RecordingScheduler()

        val unschedulableLater = coordinator(storeLater, schedulerLater, at = oneMsLater).reconcile()

        assertTrue(unschedulableLater.isEmpty())
        // Posponer obsoleto → se limpia; la ocurrencia 07:30 ya está fuera de gracia → mañana 07:30.
        assertEquals(
            mapOf("a1" to Instant.parse("2026-03-11T10:30:00Z").toEpochMilli()),
            schedulerLater.scheduled,
        )
        val storedLater = storeLater.current().single()
        assertNull(storedLater.snoozedUntilEpochMs)
        assertTrue(storedLater.enabled)
    }

    @Test
    fun `reconcile clears a stale snooze and then applies the rule`() = runTest {
        // Pospuesta a las 07:41 con la ocurrencia 07:30 ya atendida; arranque a las 07:50.
        val alarm = Trigger(
            id = "a1",
            kind = TriggerKind.ALARM,
            hour = 7,
            minute = 30,
            snoozedUntilEpochMs = Instant.parse("2026-03-10T10:41:00Z").toEpochMilli(),
            lastHandledOccurrenceEpochMs = Instant.parse("2026-03-10T10:30:00Z").toEpochMilli(),
        )
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()
        val at = Instant.parse("2026-03-10T10:50:00Z") // 07:50 local

        val unschedulable = coordinator(store, scheduler, at = at).reconcile()

        assertTrue(unschedulable.isEmpty())
        assertEquals(
            mapOf("a1" to Instant.parse("2026-03-11T10:30:00Z").toEpochMilli()),
            scheduler.scheduled,
        )
        val stored = store.current().single()
        assertNull(stored.snoozedUntilEpochMs)
        assertEquals(Instant.parse("2026-03-10T10:30:00Z").toEpochMilli(), stored.lastHandledOccurrenceEpochMs)
        assertTrue(stored.enabled)
    }

    @Test
    fun `reconcile clears a stale snooze and then catches up an unhandled occurrence within grace`() = runTest {
        // Alarma 07:00 con posponer obsoleto de las 06:50; a las 07:02 la ocurrencia 07:00 está en gracia.
        val alarm = Trigger(
            id = "a1",
            kind = TriggerKind.ALARM,
            hour = 7,
            minute = 0,
            snoozedUntilEpochMs = Instant.parse("2026-03-10T09:50:00Z").toEpochMilli(),
        )
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()
        val at = Instant.parse("2026-03-10T10:02:00Z") // 07:02 local

        val unschedulable = coordinator(store, scheduler, at = at).reconcile()

        assertTrue(unschedulable.isEmpty())
        assertEquals(mapOf("a1" to at.toEpochMilli()), scheduler.scheduled)
        val stored = store.current().single()
        assertNull(stored.snoozedUntilEpochMs)
        assertNull(stored.lastHandledOccurrenceEpochMs)
    }

    @Test
    fun `reconcile reports a failed snooze scheduling and keeps the snooze`() = runTest {
        val snoozedUntil = Instant.parse("2026-03-10T10:41:00Z").toEpochMilli() // 07:41 local
        val alarm = Trigger(
            id = "a1",
            kind = TriggerKind.ALARM,
            hour = 7,
            minute = 30,
            snoozedUntilEpochMs = snoozedUntil,
        )
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler(allowed = false)
        val at = Instant.parse("2026-03-10T10:33:00Z") // 07:33 local

        val unschedulable = coordinator(store, scheduler, at = at).reconcile()

        assertEquals(setOf("a1"), unschedulable)
        assertTrue(scheduler.scheduled.isEmpty())
        val stored = store.current().single()
        assertEquals(snoozedUntil, stored.snoozedUntilEpochMs)
        assertTrue(stored.enabled)
    }

    @Test
    fun `reconcile reports an alarm with invalid fields as unschedulable`() = runTest {
        val broken = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 25, minute = 0)
        val store = InMemoryTriggerStore(listOf(broken))
        val scheduler = RecordingScheduler()

        val unschedulable = coordinator(store, scheduler, at = now).reconcile()

        assertEquals(setOf("a1"), unschedulable)
        assertTrue(scheduler.scheduled.isEmpty())
        assertEquals(listOf(broken), store.current())
    }

    // ---- snooze ----

    @Test
    fun `snooze schedules now plus 10 min and keeps the alarm enabled`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 30)
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()
        val at = Instant.parse("2026-03-10T10:31:00Z") // 07:31 local
        val snoozedUntil = Instant.parse("2026-03-10T10:41:00Z").toEpochMilli() // 07:41 local

        assertEquals(SnoozeOutcome.SNOOZED, coordinator(store, scheduler, at = at).snooze("a1"))

        assertEquals(mapOf("a1" to snoozedUntil), scheduler.scheduled)
        val stored = store.current().single()
        assertEquals(snoozedUntil, stored.snoozedUntilEpochMs)
        assertTrue(stored.enabled)
    }

    @Test
    fun `snooze marks the occurrence handled`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 30)
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()
        val at = Instant.parse("2026-03-10T10:31:00Z") // 07:31 local

        assertEquals(SnoozeOutcome.SNOOZED, coordinator(store, scheduler, at = at).snooze("a1"))

        assertEquals(
            Instant.parse("2026-03-10T10:30:00Z").toEpochMilli(), // ocurrencia 07:30 local
            store.current().single().lastHandledOccurrenceEpochMs,
        )
    }

    @Test
    fun `snooze overwrites the previous snooze from the new tap time`() = runTest {
        val previousSnooze = Instant.parse("2026-03-10T10:41:00Z").toEpochMilli() // 07:41 local
        val alarm = Trigger(
            id = "a1",
            kind = TriggerKind.ALARM,
            hour = 7,
            minute = 30,
            snoozedUntilEpochMs = previousSnooze,
            lastHandledOccurrenceEpochMs = Instant.parse("2026-03-10T10:30:00Z").toEpochMilli(),
        )
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()
        val at = Instant.parse("2026-03-10T10:41:30Z") // 07:41:30 local
        val expected = Instant.parse("2026-03-10T10:51:30Z").toEpochMilli() // 07:51:30 local

        assertEquals(SnoozeOutcome.SNOOZED, coordinator(store, scheduler, at = at).snooze("a1"))

        assertEquals(mapOf("a1" to expected), scheduler.scheduled)
        val stored = store.current().single()
        assertEquals(expected, stored.snoozedUntilEpochMs)
        assertEquals(
            Instant.parse("2026-03-10T10:30:00Z").toEpochMilli(),
            stored.lastHandledOccurrenceEpochMs,
        )
    }

    @Test
    fun `snooze works on a date alarm`() = runTest {
        val alarm = Trigger(
            id = "a1",
            kind = TriggerKind.ALARM,
            hour = 7,
            minute = 30,
            repeat = AlarmRepeat.Date(LocalDate.of(2026, 3, 10)),
        )
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()
        val at = Instant.parse("2026-03-10T10:31:00Z") // 07:31 local
        val expected = Instant.parse("2026-03-10T10:41:00Z").toEpochMilli() // 07:41 local

        assertEquals(SnoozeOutcome.SNOOZED, coordinator(store, scheduler, at = at).snooze("a1"))

        assertEquals(mapOf("a1" to expected), scheduler.scheduled)
        val stored = store.current().single()
        assertEquals(expected, stored.snoozedUntilEpochMs)
        assertEquals(
            Instant.parse("2026-03-10T10:30:00Z").toEpochMilli(),
            stored.lastHandledOccurrenceEpochMs,
        )
        assertTrue(stored.enabled)
    }

    @Test
    fun `snooze is not applicable to a timer, a missing trigger or a disabled alarm`() = runTest {
        val timer = Trigger(
            id = "t1",
            kind = TriggerKind.TIMER,
            durationSeconds = 300,
            endsAtEpochMs = Instant.parse("2026-03-10T13:05:00Z").toEpochMilli(),
        )
        val disabled = Trigger(id = "a2", kind = TriggerKind.ALARM, hour = 7, minute = 30, enabled = false)
        val store = InMemoryTriggerStore(listOf(timer, disabled))
        val scheduler = RecordingScheduler()
        val subject = coordinator(store, scheduler, at = Instant.parse("2026-03-10T10:31:00Z"))

        assertEquals(SnoozeOutcome.NOT_APPLICABLE, subject.snooze("t1"))
        assertEquals(SnoozeOutcome.NOT_APPLICABLE, subject.snooze("missing"))
        assertEquals(SnoozeOutcome.NOT_APPLICABLE, subject.snooze("a2"))

        assertTrue(scheduler.scheduled.isEmpty())
        assertEquals(listOf(timer, disabled), store.current())
    }

    @Test
    fun `snooze persists across a new coordinator instance`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 30)
        val store = InMemoryTriggerStore(listOf(alarm))
        val at = Instant.parse("2026-03-10T10:31:00Z") // 07:31 local
        val snoozedUntil = Instant.parse("2026-03-10T10:41:00Z").toEpochMilli() // 07:41 local

        assertEquals(SnoozeOutcome.SNOOZED, coordinator(store, RecordingScheduler(), at = at).snooze("a1"))

        // Un coordinador nuevo (p. ej. tras reiniciar el proceso) reconcilia con el posponer guardado.
        val freshScheduler = RecordingScheduler()
        val unschedulable = coordinator(store, freshScheduler, at = Instant.parse("2026-03-10T10:33:00Z")).reconcile()

        assertTrue(unschedulable.isEmpty())
        assertEquals(mapOf("a1" to snoozedUntil), freshScheduler.scheduled)
    }

    @Test
    fun `snooze reports a failure on a scheduling error and keeps the snooze`() = runTest {
        val at = Instant.parse("2026-03-10T10:31:00Z") // 07:31 local
        val snoozedUntil = Instant.parse("2026-03-10T10:41:00Z").toEpochMilli() // 07:41 local
        val handled = Instant.parse("2026-03-10T10:30:00Z").toEpochMilli()
        val schedulers = listOf(
            RecordingScheduler(allowed = false),
            RecordingScheduler(throwingIds = setOf("a1")),
        )

        for (scheduler in schedulers) {
            val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 30)
            val store = InMemoryTriggerStore(listOf(alarm))

            assertEquals(SnoozeOutcome.FAILED, coordinator(store, scheduler, at = at).snooze("a1"))

            assertTrue(scheduler.scheduled.isEmpty())
            val stored = store.current().single()
            assertEquals(snoozedUntil, stored.snoozedUntilEpochMs)
            assertEquals(handled, stored.lastHandledOccurrenceEpochMs)
            assertTrue(stored.enabled)
        }
    }

    // ---- dismiss ----

    @Test
    fun `dismiss a daily alarm clears its snooze, stays enabled and schedules tomorrow`() = runTest {
        val alarm = Trigger(
            id = "a1",
            kind = TriggerKind.ALARM,
            hour = 7,
            minute = 30,
            snoozedUntilEpochMs = Instant.parse("2026-03-10T10:41:00Z").toEpochMilli(),
            lastHandledOccurrenceEpochMs = Instant.parse("2026-03-10T10:30:00Z").toEpochMilli(),
        )
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()
        val at = Instant.parse("2026-03-10T10:31:00Z") // 07:31 local

        assertEquals(DismissOutcome.REARMED, coordinator(store, scheduler, at = at).dismiss("a1"))

        assertEquals(
            mapOf("a1" to Instant.parse("2026-03-11T10:30:00Z").toEpochMilli()), // mañana 07:30 local
            scheduler.scheduled,
        )
        val stored = store.current().single()
        assertTrue(stored.enabled)
        assertNull(stored.snoozedUntilEpochMs)
        assertEquals(
            Instant.parse("2026-03-10T10:30:00Z").toEpochMilli(),
            stored.lastHandledOccurrenceEpochMs,
        )
    }

    @Test
    fun `dismiss a weekday alarm schedules the next selected day`() = runTest {
        // Martes 10:00 local: Lun/Mié/Vie 09:00 → la última fue el lunes y la próxima es el miércoles.
        val alarm = Trigger(
            id = "a1",
            kind = TriggerKind.ALARM,
            hour = 9,
            minute = 0,
            repeat = AlarmRepeat.Weekdays(setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY)),
        )
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()

        assertEquals(DismissOutcome.REARMED, coordinator(store, scheduler, at = now).dismiss("a1"))

        assertEquals(
            mapOf("a1" to Instant.parse("2026-03-11T12:00:00Z").toEpochMilli()), // miércoles 09:00 local
            scheduler.scheduled,
        )
        val stored = store.current().single()
        assertTrue(stored.enabled)
        assertEquals(
            Instant.parse("2026-03-09T12:00:00Z").toEpochMilli(), // lunes 09:00 local
            stored.lastHandledOccurrenceEpochMs,
        )
    }

    @Test
    fun `dismiss an every n days alarm schedules the next anchored occurrence`() = runTest {
        // Ancla 2026-01-01 + 3k días: la última fue el 2026-03-08 07:00 y la próxima es el 2026-03-11 07:00.
        val alarm = Trigger(
            id = "a1",
            kind = TriggerKind.ALARM,
            hour = 7,
            minute = 0,
            repeat = AlarmRepeat.EveryNDays(3, LocalDate.of(2026, 1, 1)),
        )
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()

        assertEquals(DismissOutcome.REARMED, coordinator(store, scheduler, at = now).dismiss("a1"))

        assertEquals(
            mapOf("a1" to Instant.parse("2026-03-11T10:00:00Z").toEpochMilli()),
            scheduler.scheduled,
        )
        assertEquals(
            Instant.parse("2026-03-08T10:00:00Z").toEpochMilli(),
            store.current().single().lastHandledOccurrenceEpochMs,
        )
    }

    @Test
    fun `dismiss a date alarm disables it`() = runTest {
        val alarm = Trigger(
            id = "a1",
            kind = TriggerKind.ALARM,
            hour = 7,
            minute = 30,
            repeat = AlarmRepeat.Date(LocalDate.of(2026, 3, 10)),
        )
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()
        val at = Instant.parse("2026-03-10T10:31:00Z") // 07:31 local

        assertEquals(DismissOutcome.DISABLED, coordinator(store, scheduler, at = at).dismiss("a1"))

        assertTrue(scheduler.scheduled.isEmpty())
        assertEquals(listOf("a1"), scheduler.cancelled)
        val stored = store.current().single()
        assertFalse(stored.enabled)
        assertNull(stored.snoozedUntilEpochMs)
        assertEquals(
            Instant.parse("2026-03-10T10:30:00Z").toEpochMilli(),
            stored.lastHandledOccurrenceEpochMs,
        )
    }

    @Test
    fun `dismiss a timer deletes it and cancels its registration`() = runTest {
        val timer = Trigger(
            id = "t1",
            kind = TriggerKind.TIMER,
            durationSeconds = 300,
            endsAtEpochMs = Instant.parse("2026-03-10T13:05:00Z").toEpochMilli(),
        )
        val store = InMemoryTriggerStore(listOf(timer))
        val scheduler = RecordingScheduler()

        assertEquals(DismissOutcome.TIMER_DELETED, coordinator(store, scheduler, at = now).dismiss("t1"))

        assertEquals(listOf("t1"), store.deleted)
        assertTrue(store.current().isEmpty())
        assertEquals(listOf("t1"), scheduler.cancelled)
    }

    @Test
    fun `dismiss marks the occurrence handled so a reconcile within grace does not ring`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 30)
        val store = InMemoryTriggerStore(listOf(alarm))

        assertEquals(
            DismissOutcome.REARMED,
            coordinator(store, RecordingScheduler(), at = Instant.parse("2026-03-10T10:31:00Z")).dismiss("a1"),
        )

        // Reconciliación a las 07:34, dentro de la ventana de gracia de la ocurrencia 07:30 detenida.
        val schedulerAfter = RecordingScheduler()
        val unschedulable = coordinator(store, schedulerAfter, at = Instant.parse("2026-03-10T10:34:00Z")).reconcile()

        assertTrue(unschedulable.isEmpty())
        assertEquals(
            mapOf("a1" to Instant.parse("2026-03-11T10:30:00Z").toEpochMilli()), // mañana 07:30 local, no ahora
            schedulerAfter.scheduled,
        )
    }

    @Test
    fun `dismiss is idempotent when invoked twice for the same ring`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 30)
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()
        val at = Instant.parse("2026-03-10T10:31:00Z") // 07:31 local
        val subject = coordinator(store, scheduler, at = at)
        val tomorrow = Instant.parse("2026-03-11T10:30:00Z").toEpochMilli()

        assertEquals(DismissOutcome.REARMED, subject.dismiss("a1"))
        assertEquals(DismissOutcome.REARMED, subject.dismiss("a1"))

        assertEquals(mapOf("a1" to tomorrow), scheduler.scheduled)
        val stored = store.current().single()
        assertTrue(stored.enabled)
        assertNull(stored.snoozedUntilEpochMs)
        assertEquals(
            Instant.parse("2026-03-10T10:30:00Z").toEpochMilli(),
            stored.lastHandledOccurrenceEpochMs,
        )
    }

    @Test
    fun `dismiss reports a failed re-arm and keeps the alarm enabled`() = runTest {
        val at = Instant.parse("2026-03-10T10:31:00Z") // 07:31 local
        val handled = Instant.parse("2026-03-10T10:30:00Z").toEpochMilli()
        val schedulers = listOf(
            RecordingScheduler(allowed = false),
            RecordingScheduler(throwingIds = setOf("a1")),
        )

        for (scheduler in schedulers) {
            val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 30)
            val store = InMemoryTriggerStore(listOf(alarm))

            assertEquals(DismissOutcome.REARM_FAILED, coordinator(store, scheduler, at = at).dismiss("a1"))

            assertTrue(scheduler.scheduled.isEmpty())
            val stored = store.current().single()
            assertTrue(stored.enabled)
            assertNull(stored.snoozedUntilEpochMs)
            assertEquals(handled, stored.lastHandledOccurrenceEpochMs)
        }
    }

    @Test
    fun `dismiss is nothing for a missing or disabled alarm and a date already dismissed`() = runTest {
        val disabled = Trigger(id = "a2", kind = TriggerKind.ALARM, hour = 7, minute = 30, enabled = false)
        val date = Trigger(
            id = "a3",
            kind = TriggerKind.ALARM,
            hour = 7,
            minute = 30,
            repeat = AlarmRepeat.Date(LocalDate.of(2026, 3, 10)),
        )
        val store = InMemoryTriggerStore(listOf(disabled, date))
        val scheduler = RecordingScheduler()
        val subject = coordinator(store, scheduler, at = Instant.parse("2026-03-10T10:31:00Z")) // 07:31 local

        assertEquals(DismissOutcome.NOTHING, subject.dismiss("missing"))
        assertEquals(DismissOutcome.NOTHING, subject.dismiss("a2"))
        assertEquals(DismissOutcome.DISABLED, subject.dismiss("a3"))
        assertEquals(DismissOutcome.NOTHING, subject.dismiss("a3"))

        assertTrue(scheduler.scheduled.isEmpty())
        assertEquals(listOf("a3"), scheduler.cancelled)
        assertEquals(
            listOf(
                disabled,
                date.copy(
                    enabled = false,
                    lastHandledOccurrenceEpochMs = Instant.parse("2026-03-10T10:30:00Z").toEpochMilli(),
                ),
            ),
            store.current(),
        )
    }

    @Test
    fun `dismiss a snoozed daily alarm re-arms the next daily occurrence`() = runTest {
        val alarm = Trigger(
            id = "a1",
            kind = TriggerKind.ALARM,
            hour = 7,
            minute = 30,
            snoozedUntilEpochMs = Instant.parse("2026-03-10T10:41:00Z").toEpochMilli(),
            lastHandledOccurrenceEpochMs = Instant.parse("2026-03-10T10:30:00Z").toEpochMilli(),
        )
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()
        val at = Instant.parse("2026-03-10T10:41:00Z") // 07:41 local, sonando el posponer

        assertEquals(DismissOutcome.REARMED, coordinator(store, scheduler, at = at).dismiss("a1"))

        assertEquals(
            mapOf("a1" to Instant.parse("2026-03-11T10:30:00Z").toEpochMilli()), // mañana 07:30 local
            scheduler.scheduled,
        )
        val stored = store.current().single()
        assertTrue(stored.enabled)
        assertNull(stored.snoozedUntilEpochMs)
        assertEquals(
            Instant.parse("2026-03-10T10:30:00Z").toEpochMilli(),
            stored.lastHandledOccurrenceEpochMs,
        )
    }

    @Test
    fun `dismiss a date alarm after its snooze ring disables it`() = runTest {
        val alarm = Trigger(
            id = "a1",
            kind = TriggerKind.ALARM,
            hour = 7,
            minute = 30,
            repeat = AlarmRepeat.Date(LocalDate.of(2026, 3, 10)),
            snoozedUntilEpochMs = Instant.parse("2026-03-10T10:41:00Z").toEpochMilli(),
            lastHandledOccurrenceEpochMs = Instant.parse("2026-03-10T10:30:00Z").toEpochMilli(),
        )
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()
        val at = Instant.parse("2026-03-10T10:41:00Z") // 07:41 local

        assertEquals(DismissOutcome.DISABLED, coordinator(store, scheduler, at = at).dismiss("a1"))

        assertTrue(scheduler.scheduled.isEmpty())
        assertEquals(listOf("a1"), scheduler.cancelled)
        val stored = store.current().single()
        assertFalse(stored.enabled)
        assertNull(stored.snoozedUntilEpochMs)
        assertEquals(
            Instant.parse("2026-03-10T10:30:00Z").toEpochMilli(),
            stored.lastHandledOccurrenceEpochMs,
        )
    }

    @Test
    fun `legacy eight field alarm decoded as daily is dismissed at 07 31 for tomorrow`() = runTest {
        val legacy = TriggerCodec.decode("a1|ALARM|true|7|30|||Despertar").single()
        assertEquals(AlarmRepeat.Daily, legacy.repeat)
        val store = InMemoryTriggerStore(listOf(legacy))
        val scheduler = RecordingScheduler()
        val at = Instant.parse("2026-03-10T10:31:00Z") // 07:31 local

        assertEquals(DismissOutcome.REARMED, coordinator(store, scheduler, at = at).dismiss("a1"))

        assertEquals(
            mapOf("a1" to Instant.parse("2026-03-11T10:30:00Z").toEpochMilli()), // mañana 07:30 local, no ahora
            scheduler.scheduled,
        )
        val stored = store.current().single()
        assertTrue(stored.enabled)
        assertEquals(
            Instant.parse("2026-03-10T10:30:00Z").toEpochMilli(),
            stored.lastHandledOccurrenceEpochMs,
        )
    }
}

private class InMemoryTriggerStore(initial: List<Trigger> = emptyList()) : TriggerStore {

    private val state = MutableStateFlow(initial)
    val completedFires = mutableListOf<String>()
    val deleted = mutableListOf<String>()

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
        deleted += id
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
