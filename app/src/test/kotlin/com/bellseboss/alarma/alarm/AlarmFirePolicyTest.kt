package com.bellseboss.alarma.alarm

import com.bellseboss.alarma.alarm.AlarmFirePolicy.Plan
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AlarmFirePolicyTest {

    private val buenosAires = ZoneId.of("America/Argentina/Buenos_Aires")
    private val graceMs = 300_000L

    private fun alarm(
        hour: Int = 7,
        minute: Int = 30,
        repeat: AlarmRepeat = AlarmRepeat.Daily,
        snoozedUntilEpochMs: Long? = null,
        lastHandledOccurrenceEpochMs: Long? = null,
        enabled: Boolean = true,
    ): Trigger = Trigger(
        id = "a1",
        kind = TriggerKind.ALARM,
        hour = hour,
        minute = minute,
        repeat = repeat,
        snoozedUntilEpochMs = snoozedUntilEpochMs,
        lastHandledOccurrenceEpochMs = lastHandledOccurrenceEpochMs,
        enabled = enabled,
    )

    /** Instante de una hora local de Buenos Aires (UTC-3 todo el año). */
    private fun local(dateTime: String): Instant =
        LocalDateTime.parse(dateTime).atZone(buenosAires).toInstant()

    private fun localMs(dateTime: String): Long = local(dateTime).toEpochMilli()

    // ---- userPlan ----

    @Test
    fun `user plan schedules strict next and marks previous handled`() {
        val now = local("2026-03-10T10:00")
        val previous = localMs("2026-03-10T07:30")

        assertEquals(
            Plan(
                trigger = alarm().copy(lastHandledOccurrenceEpochMs = previous),
                fireAtEpochMs = localMs("2026-03-11T07:30"),
            ),
            AlarmFirePolicy.userPlan(alarm(), now, buenosAires),
        )

        // Guardar una alarma cuya hora acaba de pasar no hace catch-up: mañana y ocurrencia marcada.
        val justPassed = local("2026-03-10T07:32")
        assertEquals(
            Plan(
                trigger = alarm().copy(lastHandledOccurrenceEpochMs = previous),
                fireAtEpochMs = localMs("2026-03-11T07:30"),
            ),
            AlarmFirePolicy.userPlan(alarm(), justPassed, buenosAires),
        )

        // handledMark = max(marca actual, última ocurrencia), null-aware.
        assertEquals(previous, AlarmFirePolicy.handledMark(alarm(), now, buenosAires))
        assertEquals(
            previous,
            AlarmFirePolicy.handledMark(alarm(lastHandledOccurrenceEpochMs = previous), now, buenosAires),
        )
        val later = localMs("2026-03-10T08:00")
        assertEquals(
            later,
            AlarmFirePolicy.handledMark(alarm(lastHandledOccurrenceEpochMs = later), now, buenosAires),
        )
    }

    @Test
    fun `user plan clears snooze`() {
        val now = local("2026-03-10T10:00")
        val snoozed = alarm(snoozedUntilEpochMs = localMs("2026-03-10T07:41"))

        assertEquals(
            Plan(
                trigger = snoozed.copy(
                    snoozedUntilEpochMs = null,
                    lastHandledOccurrenceEpochMs = localMs("2026-03-10T07:30"),
                    enabled = true,
                ),
                fireAtEpochMs = localMs("2026-03-11T07:30"),
            ),
            AlarmFirePolicy.userPlan(snoozed, now, buenosAires),
        )
    }

    @Test
    fun `user plan disables date without future`() {
        val dateAlarm = alarm(repeat = AlarmRepeat.Date(LocalDate.of(2026, 3, 10)))
        val previous = localMs("2026-03-10T07:30")

        assertEquals(
            Plan(
                trigger = dateAlarm.copy(
                    lastHandledOccurrenceEpochMs = previous,
                    enabled = false,
                ),
                fireAtEpochMs = null,
            ),
            AlarmFirePolicy.userPlan(dateAlarm, local("2026-03-10T07:31"), buenosAires),
        )

        // En el instante exacto tampoco hay próxima ocurrencia (debe ser estrictamente posterior).
        assertEquals(
            Plan(
                trigger = dateAlarm.copy(
                    lastHandledOccurrenceEpochMs = previous,
                    enabled = false,
                ),
                fireAtEpochMs = null,
            ),
            AlarmFirePolicy.userPlan(dateAlarm, local("2026-03-10T07:30"), buenosAires),
        )
    }

    @Test
    fun `user plan keeps future date`() {
        val dateAlarm = alarm(repeat = AlarmRepeat.Date(LocalDate.of(2026, 3, 11)))
        val now = local("2026-03-10T10:00")

        assertEquals(
            Plan(dateAlarm, localMs("2026-03-11T07:30")),
            AlarmFirePolicy.userPlan(dateAlarm, now, buenosAires),
        )

        // Sin ocurrencia previa, handledMark devuelve la marca actual (null o existente).
        assertNull(AlarmFirePolicy.handledMark(dateAlarm, now, buenosAires))
        val handled = dateAlarm.copy(lastHandledOccurrenceEpochMs = localMs("2026-03-09T07:30"))
        assertEquals(
            Plan(handled, localMs("2026-03-11T07:30")),
            AlarmFirePolicy.userPlan(handled, now, buenosAires),
        )
    }

    // ---- reconcilePlan ----

    @Test
    fun `reconcile plan schedules future snooze`() {
        // Aunque la ocurrencia de hoy esté dentro de la ventana, el posponer futuro gana.
        val snoozed = alarm(snoozedUntilEpochMs = localMs("2026-03-10T07:41"))

        assertEquals(
            Plan(snoozed, localMs("2026-03-10T07:41")),
            AlarmFirePolicy.reconcilePlan(
                snoozed,
                local("2026-03-10T07:31"),
                buenosAires,
                graceMs,
            ),
        )
    }

    @Test
    fun `reconcile plan schedules snooze within grace at now`() {
        val snoozed = alarm(snoozedUntilEpochMs = localMs("2026-03-10T07:30"))
        val now = local("2026-03-10T07:32")

        assertEquals(
            Plan(snoozed, now.toEpochMilli()),
            AlarmFirePolicy.reconcilePlan(snoozed, now, buenosAires, graceMs),
        )

        // Posponer en el instante exacto (antigüedad 0): también se programa ahora y se conserva.
        val exact = local("2026-03-10T07:30")
        assertEquals(
            Plan(snoozed, exact.toEpochMilli()),
            AlarmFirePolicy.reconcilePlan(snoozed, exact, buenosAires, graceMs),
        )
    }

    @Test
    fun `snooze boundary inclusive 300000, not 300001`() {
        val snoozeAt = local("2026-03-10T07:30")
        val snoozed = alarm(snoozedUntilEpochMs = snoozeAt.toEpochMilli())

        val inclusiveNow = snoozeAt.plusMillis(300_000)
        assertEquals(
            Plan(snoozed, inclusiveNow.toEpochMilli()),
            AlarmFirePolicy.reconcilePlan(snoozed, inclusiveNow, buenosAires, graceMs),
        )

        // 1 ms más tarde el posponer ya es obsoleto: se limpia y aplica la regla (mañana 07:30).
        val staleNow = snoozeAt.plusMillis(300_001)
        assertEquals(
            Plan(alarm(), localMs("2026-03-11T07:30")),
            AlarmFirePolicy.reconcilePlan(snoozed, staleNow, buenosAires, graceMs),
        )
    }

    @Test
    fun `clears stale snooze then next occurrence`() {
        // Posponer 07:20 con ahora 07:27: el posponer es obsoleto y la próxima ocurrencia es hoy 07:30.
        val snoozed = alarm(snoozedUntilEpochMs = localMs("2026-03-10T07:20"))

        assertEquals(
            Plan(alarm(), localMs("2026-03-10T07:30")),
            AlarmFirePolicy.reconcilePlan(
                snoozed,
                local("2026-03-10T07:27"),
                buenosAires,
                graceMs,
            ),
        )
    }

    @Test
    fun `clears stale snooze and catches up unhandled occurrence within grace`() {
        // Posponer 07:00 (obsoleto a las 07:32); la ocurrencia de las 07:30 sigue sin atender.
        val snoozed = alarm(snoozedUntilEpochMs = localMs("2026-03-10T07:00"))
        val now = local("2026-03-10T07:32")

        assertEquals(
            Plan(alarm(), now.toEpochMilli()),
            AlarmFirePolicy.reconcilePlan(snoozed, now, buenosAires, graceMs),
        )
    }

    @Test
    fun `catches up at exact occurrence time`() {
        val now = local("2026-03-10T07:30")

        assertEquals(
            Plan(alarm(), now.toEpochMilli()),
            AlarmFirePolicy.reconcilePlan(alarm(), now, buenosAires, graceMs),
        )
    }

    @Test
    fun `catches up within grace, not 1 ms past`() {
        val subject = alarm()

        val within = local("2026-03-10T07:32")
        assertEquals(
            Plan(subject, within.toEpochMilli()),
            AlarmFirePolicy.reconcilePlan(subject, within, buenosAires, graceMs),
        )

        // 07:35:00.000 = 300 000 ms después de las 07:30:00.000: inclusive.
        val atBoundary = local("2026-03-10T07:35:00")
        assertEquals(
            Plan(subject, atBoundary.toEpochMilli()),
            AlarmFirePolicy.reconcilePlan(subject, atBoundary, buenosAires, graceMs),
        )

        // 1 ms más tarde queda fuera de la ventana: mañana 07:30.
        val pastBoundary = local("2026-03-10T07:35:00.001")
        assertEquals(
            Plan(subject, localMs("2026-03-11T07:30")),
            AlarmFirePolicy.reconcilePlan(subject, pastBoundary, buenosAires, graceMs),
        )
    }

    @Test
    fun `does not catch up an already handled occurrence`() {
        // Detenida a las 07:31 (ocurrencia de hoy marcada), reconciliación a las 07:34 → mañana.
        val handled = alarm(lastHandledOccurrenceEpochMs = localMs("2026-03-10T07:30"))
        val now = local("2026-03-10T07:34")

        assertEquals(
            Plan(handled, localMs("2026-03-11T07:30")),
            AlarmFirePolicy.reconcilePlan(handled, now, buenosAires, graceMs),
        )
    }

    @Test
    fun `next occurrence beyond grace`() {
        assertEquals(
            Plan(alarm(), localMs("2026-03-11T07:30")),
            AlarmFirePolicy.reconcilePlan(
                alarm(),
                local("2026-03-10T07:36"),
                buenosAires,
                graceMs,
            ),
        )

        // Ocurrencia más tarde hoy (fuera de la ventana): la próxima es hoy mismo.
        val laterToday = alarm(hour = 11, minute = 0)
        assertEquals(
            Plan(laterToday, localMs("2026-03-10T11:00")),
            AlarmFirePolicy.reconcilePlan(
                laterToday,
                local("2026-03-10T10:00"),
                buenosAires,
                graceMs,
            ),
        )
    }

    @Test
    fun `weekdays and every n days`() {
        val monWedFri = AlarmRepeat.Weekdays(
            setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY),
        )
        val weekdays = alarm(repeat = monWedFri)

        // Miércoles 10:00: la ocurrencia de hoy ya pasó fuera de la ventana → viernes 07:30.
        assertEquals(
            Plan(weekdays, localMs("2026-03-13T07:30")),
            AlarmFirePolicy.reconcilePlan(
                weekdays,
                local("2026-03-11T10:00"),
                buenosAires,
                graceMs,
            ),
        )

        // Miércoles 07:32: catch-up de la ocurrencia de hoy (07:30).
        val wednesdayWithinGrace = local("2026-03-11T07:32")
        assertEquals(
            Plan(weekdays, wednesdayWithinGrace.toEpochMilli()),
            AlarmFirePolicy.reconcilePlan(
                weekdays,
                wednesdayWithinGrace,
                buenosAires,
                graceMs,
            ),
        )

        // Cada 3 días desde 2026-01-01 07:00: el 2026-01-02 10:00 la próxima es el 2026-01-04 07:00.
        val everyThreeDays = alarm(
            hour = 7,
            minute = 0,
            repeat = AlarmRepeat.EveryNDays(days = 3, anchor = LocalDate.of(2026, 1, 1)),
        )
        assertEquals(
            Plan(everyThreeDays, localMs("2026-01-04T07:00")),
            AlarmFirePolicy.reconcilePlan(
                everyThreeDays,
                local("2026-01-02T10:00"),
                buenosAires,
                graceMs,
            ),
        )

        // Catch-up de la ocurrencia de hoy (2026-01-04 07:00) a las 07:02.
        val everyNWithinGrace = local("2026-01-04T07:02")
        assertEquals(
            Plan(everyThreeDays, everyNWithinGrace.toEpochMilli()),
            AlarmFirePolicy.reconcilePlan(
                everyThreeDays,
                everyNWithinGrace,
                buenosAires,
                graceMs,
            ),
        )

        // Ancla hoy con la hora todavía por delante: la próxima es hoy mismo.
        val anchoredToday = alarm(
            hour = 7,
            minute = 0,
            repeat = AlarmRepeat.EveryNDays(days = 3, anchor = LocalDate.of(2026, 3, 10)),
        )
        assertEquals(
            Plan(anchoredToday, localMs("2026-03-10T07:00")),
            AlarmFirePolicy.reconcilePlan(
                anchoredToday,
                local("2026-03-10T06:00"),
                buenosAires,
                graceMs,
            ),
        )
    }

    @Test
    fun `date catch-up within grace and disables beyond`() {
        val dated = alarm(repeat = AlarmRepeat.Date(LocalDate.of(2026, 3, 10)))

        val withinGrace = local("2026-03-10T07:31")
        assertEquals(
            Plan(dated, withinGrace.toEpochMilli()),
            AlarmFirePolicy.reconcilePlan(dated, withinGrace, buenosAires, graceMs),
        )

        val beyondGrace = local("2026-03-10T07:36")
        assertEquals(
            Plan(dated.copy(enabled = false), null),
            AlarmFirePolicy.reconcilePlan(dated, beyondGrace, buenosAires, graceMs),
        )
    }

    @Test
    fun `disables date already handled`() {
        val handled = alarm(
            repeat = AlarmRepeat.Date(LocalDate.of(2026, 3, 10)),
            lastHandledOccurrenceEpochMs = localMs("2026-03-10T07:30"),
        )

        assertEquals(
            Plan(handled.copy(enabled = false), null),
            AlarmFirePolicy.reconcilePlan(
                handled,
                local("2026-03-10T07:31"),
                buenosAires,
                graceMs,
            ),
        )
    }

    @Test
    fun `null for non alarm or invalid fields`() {
        val now = local("2026-03-10T10:00")
        val anchor = LocalDate.of(2026, 3, 10)
        val invalid = listOf(
            Trigger(id = "t1", kind = TriggerKind.TIMER, durationSeconds = 300),
            Trigger(id = "a1", kind = TriggerKind.ALARM),
            Trigger(id = "a2", kind = TriggerKind.ALARM, hour = 7),
            Trigger(id = "a3", kind = TriggerKind.ALARM, hour = -1, minute = 30),
            Trigger(id = "a4", kind = TriggerKind.ALARM, hour = 24, minute = 30),
            Trigger(id = "a5", kind = TriggerKind.ALARM, hour = 7, minute = 60),
            Trigger(
                id = "a6",
                kind = TriggerKind.ALARM,
                hour = 7,
                minute = 30,
                repeat = AlarmRepeat.Weekdays(emptySet()),
            ),
            Trigger(
                id = "a7",
                kind = TriggerKind.ALARM,
                hour = 7,
                minute = 30,
                repeat = AlarmRepeat.EveryNDays(days = 1, anchor = anchor),
            ),
            Trigger(
                id = "a8",
                kind = TriggerKind.ALARM,
                hour = 7,
                minute = 30,
                repeat = AlarmRepeat.EveryNDays(days = 366, anchor = anchor),
            ),
        )

        for (trigger in invalid) {
            assertNull("userPlan $trigger", AlarmFirePolicy.userPlan(trigger, now, buenosAires))
            assertNull(
                "reconcilePlan $trigger",
                AlarmFirePolicy.reconcilePlan(trigger, now, buenosAires, graceMs),
            )
        }
    }
}
