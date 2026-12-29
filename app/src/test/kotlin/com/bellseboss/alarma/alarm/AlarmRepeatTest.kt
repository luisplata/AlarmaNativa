package com.bellseboss.alarma.alarm

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class AlarmRepeatTest {

    private val buenosAires = ZoneId.of("America/Argentina/Buenos_Aires")

    @Test
    fun `normalized turns weekdays with all seven days into daily`() {
        assertEquals(AlarmRepeat.Daily, AlarmRepeat.Weekdays(AlarmRepeat.ALL_DAYS).normalized())
        assertEquals(AlarmRepeat.Daily, AlarmRepeat.Weekdays(DayOfWeek.values().toSet()).normalized())
    }

    @Test
    fun `normalized keeps fewer than seven`() {
        val twoDays = AlarmRepeat.Weekdays(setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY))
        val sixDays = AlarmRepeat.Weekdays(AlarmRepeat.ALL_DAYS - DayOfWeek.SUNDAY)

        assertEquals(twoDays, twoDays.normalized())
        assertEquals(sixDays, sixDays.normalized())
    }

    @Test
    fun `normalized leaves other repeats unchanged`() {
        val date = AlarmRepeat.Date(LocalDate.of(2026, 12, 31))
        val everyNDays = AlarmRepeat.EveryNDays(days = 3, anchor = LocalDate.of(2026, 1, 1))

        assertEquals(AlarmRepeat.Daily, AlarmRepeat.Daily.normalized())
        assertEquals(date, date.normalized())
        assertEquals(everyNDays, everyNDays.normalized())
    }

    @Test
    fun `anchor is today when time ahead`() {
        // 10:00 en Buenos Aires; las 11:00 de hoy todavía no llegaron
        val now = Instant.parse("2026-03-10T13:00:00Z")

        val anchor = AlarmRepeat.anchorFor(hour = 11, minute = 0, now = now, zone = buenosAires)

        assertEquals(LocalDate.of(2026, 3, 10), anchor)
    }

    @Test
    fun `anchor is tomorrow when time passed or equals now`() {
        // 10:00 en Buenos Aires; las 09:00 de hoy ya pasaron
        val now = Instant.parse("2026-03-10T13:00:00Z")
        assertEquals(
            LocalDate.of(2026, 3, 11),
            AlarmRepeat.anchorFor(hour = 9, minute = 0, now = now, zone = buenosAires),
        )

        // 11:00:00 exactas: la hora no es estrictamente posterior, así que el ancla es mañana
        val exact = Instant.parse("2026-03-10T14:00:00Z")
        assertEquals(
            LocalDate.of(2026, 3, 11),
            AlarmRepeat.anchorFor(hour = 11, minute = 0, now = exact, zone = buenosAires),
        )
    }
}
