package com.bellseboss.alarma.alarm

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TriggerTest {

    @Test
    fun `newAlarm builds an enabled alarm with trimmed label and no timer fields`() {
        val trigger = Trigger.newAlarm(hour = 7, minute = 30, label = "  Despertar  ")

        assertEquals(TriggerKind.ALARM, trigger.kind)
        assertEquals("Despertar", trigger.label)
        assertTrue(trigger.enabled)
        assertEquals(7, trigger.hour)
        assertEquals(30, trigger.minute)
        assertNull(trigger.durationSeconds)
        assertNull(trigger.endsAtEpochMs)
        assertTrue(trigger.id.isNotBlank())
        assertNull(trigger.validate())
    }

    @Test
    fun `newAlarm generates unique ids`() {
        val first = Trigger.newAlarm(hour = 7, minute = 30)
        val second = Trigger.newAlarm(hour = 7, minute = 30)

        assertNotEquals(first.id, second.id)
    }

    @Test
    fun `newAlarm defaults to daily repeat and null per-fire state`() {
        val trigger = Trigger.newAlarm(hour = 7, minute = 30)

        assertEquals(AlarmRepeat.Daily, trigger.repeat)
        assertNull(trigger.snoozedUntilEpochMs)
        assertNull(trigger.lastHandledOccurrenceEpochMs)
    }

    @Test
    fun `newAlarm keeps requested repeat and normalizes seven weekdays`() {
        val weekdays = AlarmRepeat.Weekdays(
            setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY),
        )
        val date = AlarmRepeat.Date(LocalDate.of(2026, 12, 31))
        val everyNDays = AlarmRepeat.EveryNDays(days = 3, anchor = LocalDate.of(2026, 1, 1))

        assertEquals(weekdays, Trigger.newAlarm(hour = 7, minute = 30, repeat = weekdays).repeat)
        assertEquals(date, Trigger.newAlarm(hour = 7, minute = 30, repeat = date).repeat)
        assertEquals(everyNDays, Trigger.newAlarm(hour = 7, minute = 30, repeat = everyNDays).repeat)
        assertEquals(
            AlarmRepeat.Daily,
            Trigger.newAlarm(hour = 7, minute = 30, repeat = AlarmRepeat.Weekdays(AlarmRepeat.ALL_DAYS)).repeat,
        )
    }

    @Test
    fun `newTimer builds an enabled timer with trimmed label and no alarm fields`() {
        val trigger = Trigger.newTimer(durationSeconds = 300, label = "  Té  ")

        assertEquals(TriggerKind.TIMER, trigger.kind)
        assertEquals("Té", trigger.label)
        assertTrue(trigger.enabled)
        assertNull(trigger.hour)
        assertNull(trigger.minute)
        assertEquals(300L, trigger.durationSeconds)
        assertNull(trigger.endsAtEpochMs)
        assertTrue(trigger.id.isNotBlank())
        assertNull(trigger.validate())
    }

    @Test
    fun `alarm accepts boundary hours and minutes`() {
        assertNull(Trigger.newAlarm(hour = 0, minute = 0).validate())
        assertNull(Trigger.newAlarm(hour = 23, minute = 59).validate())
    }

    @Test
    fun `alarm rejects out of range hour`() {
        assertEquals(TriggerError.INVALID_HOUR, Trigger.newAlarm(hour = -1, minute = 0).validate())
        assertEquals(TriggerError.INVALID_HOUR, Trigger.newAlarm(hour = 24, minute = 0).validate())
    }

    @Test
    fun `alarm rejects out of range minute`() {
        assertEquals(TriggerError.INVALID_MINUTE, Trigger.newAlarm(hour = 7, minute = -1).validate())
        assertEquals(TriggerError.INVALID_MINUTE, Trigger.newAlarm(hour = 7, minute = 60).validate())
        assertEquals(TriggerError.INVALID_MINUTE, Trigger.newAlarm(hour = 7, minute = 75).validate())
    }

    @Test
    fun `alarm without hour or minute is invalid`() {
        assertEquals(
            TriggerError.INVALID_HOUR,
            Trigger(id = "a1", kind = TriggerKind.ALARM, minute = 30).validate(),
        )
        assertEquals(
            TriggerError.INVALID_MINUTE,
            Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7).validate(),
        )
    }

    @Test
    fun `timer requires a duration between 1 and 86400 seconds`() {
        assertNull(Trigger.newTimer(durationSeconds = 1).validate())
        assertNull(Trigger.newTimer(durationSeconds = 86_400).validate())
        assertEquals(TriggerError.INVALID_DURATION, Trigger.newTimer(durationSeconds = 0).validate())
        assertEquals(TriggerError.INVALID_DURATION, Trigger.newTimer(durationSeconds = -5).validate())
        assertEquals(TriggerError.INVALID_DURATION, Trigger.newTimer(durationSeconds = 86_401).validate())
        assertEquals(
            TriggerError.INVALID_DURATION,
            Trigger(id = "t1", kind = TriggerKind.TIMER).validate(),
        )
    }

    @Test
    fun `label accepts up to 60 characters after trimming`() {
        val exact = "a".repeat(60)

        assertNull(Trigger.newAlarm(hour = 7, minute = 0, label = exact).validate())
        assertNull(Trigger.newAlarm(hour = 7, minute = 0, label = "  $exact  ").validate())
        assertEquals(TriggerError.LABEL_TOO_LONG, Trigger.newAlarm(hour = 7, minute = 0, label = "a".repeat(61)).validate())
        assertEquals(TriggerError.LABEL_TOO_LONG, Trigger.newTimer(durationSeconds = 60, label = "a".repeat(61)).validate())
    }

    @Test
    fun `empty label is valid`() {
        assertNull(Trigger.newAlarm(hour = 7, minute = 0).validate())
        assertNull(Trigger.newTimer(durationSeconds = 60).validate())
    }

    @Test
    fun `alarm rejects empty weekdays`() {
        val trigger = Trigger.newAlarm(hour = 7, minute = 30, repeat = AlarmRepeat.Weekdays(emptySet()))

        assertEquals(TriggerError.NO_REPEAT_DAYS, trigger.validate())
        assertEquals(TriggerError.NO_REPEAT_DAYS, Trigger.validateRepeat(AlarmRepeat.Weekdays(emptySet())))
    }

    @Test
    fun `alarm rejects interval below 2 and above 365`() {
        val anchor = LocalDate.of(2026, 1, 1)
        fun alarmEvery(days: Int) = Trigger.newAlarm(
            hour = 7,
            minute = 30,
            repeat = AlarmRepeat.EveryNDays(days = days, anchor = anchor),
        )

        assertEquals(TriggerError.INVALID_INTERVAL_DAYS, alarmEvery(0).validate())
        assertEquals(TriggerError.INVALID_INTERVAL_DAYS, alarmEvery(1).validate())
        assertEquals(TriggerError.INVALID_INTERVAL_DAYS, alarmEvery(366).validate())
        assertNull(alarmEvery(2).validate())
        assertNull(alarmEvery(365).validate())
    }

    @Test
    fun `validateAlarm rejects date at or before now`() {
        val zone = ZoneId.of("America/Argentina/Buenos_Aires")
        // 2026-12-29 10:00 en Buenos Aires
        val now = Instant.parse("2026-12-29T13:00:00Z")

        // La fecha de hoy a la hora exacta de now no es estrictamente posterior
        assertEquals(
            TriggerError.DATE_IN_PAST,
            Trigger.validateAlarm(
                repeat = AlarmRepeat.Date(LocalDate.of(2026, 12, 29)),
                hour = 10,
                minute = 0,
                now = now,
                zone = zone,
            ),
        )
        // La fecha de hoy a una hora anterior a now
        assertEquals(
            TriggerError.DATE_IN_PAST,
            Trigger.validateAlarm(
                repeat = AlarmRepeat.Date(LocalDate.of(2026, 12, 29)),
                hour = 9,
                minute = 59,
                now = now,
                zone = zone,
            ),
        )
        // Una fecha ya pasada
        assertEquals(
            TriggerError.DATE_IN_PAST,
            Trigger.validateAlarm(
                repeat = AlarmRepeat.Date(LocalDate.of(2026, 12, 28)),
                hour = 23,
                minute = 59,
                now = now,
                zone = zone,
            ),
        )
    }

    @Test
    fun `validateAlarm accepts future date`() {
        val zone = ZoneId.of("America/Argentina/Buenos_Aires")
        // 2026-12-29 10:00 en Buenos Aires
        val now = Instant.parse("2026-12-29T13:00:00Z")

        assertNull(
            Trigger.validateAlarm(
                repeat = AlarmRepeat.Date(LocalDate.of(2026, 12, 29)),
                hour = 10,
                minute = 1,
                now = now,
                zone = zone,
            ),
        )
        assertNull(
            Trigger.validateAlarm(
                repeat = AlarmRepeat.Date(LocalDate.of(2026, 12, 30)),
                hour = 0,
                minute = 0,
                now = now,
                zone = zone,
            ),
        )
    }

    @Test
    fun `validateAlarm rejects invalid hour or minute first`() {
        val zone = ZoneId.of("America/Argentina/Buenos_Aires")
        val now = Instant.parse("2026-12-29T13:00:00Z")
        val pastDate = AlarmRepeat.Date(LocalDate.of(2020, 1, 1))

        // Una fecha pasada no tapa un error de hora o de minutos
        assertEquals(
            TriggerError.INVALID_HOUR,
            Trigger.validateAlarm(repeat = pastDate, hour = 24, minute = 0, now = now, zone = zone),
        )
        assertEquals(
            TriggerError.INVALID_HOUR,
            Trigger.validateAlarm(repeat = pastDate, hour = null, minute = 0, now = now, zone = zone),
        )
        assertEquals(
            TriggerError.INVALID_MINUTE,
            Trigger.validateAlarm(repeat = pastDate, hour = 7, minute = 60, now = now, zone = zone),
        )
        assertEquals(
            TriggerError.INVALID_MINUTE,
            Trigger.validateAlarm(repeat = pastDate, hour = 7, minute = null, now = now, zone = zone),
        )
    }

    @Test
    fun `every validation error carries a message for the UI`() {
        TriggerError.entries.forEach { error ->
            assertTrue(error.message.isNotBlank())
        }
    }
}
