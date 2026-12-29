package com.bellseboss.alarma.ui

import com.bellseboss.alarma.alarm.AlarmRepeat
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RepeatSummaryTest {

    private val labels = RepeatSummaryLabels(
        daily = "Todos los días",
        everyNDays = "Cada %1\$d días",
        weekdayShort = listOf("Lun", "Mar", "Mié", "Jue", "Vie", "Sáb", "Dom"),
        snoozedUntil = "Pospuesta hasta %1\$s",
    )
    private val buenosAires = ZoneId.of("America/Argentina/Buenos_Aires")

    @Test
    fun `daily summary`() {
        assertEquals("Todos los días", repeatSummary(AlarmRepeat.Daily, labels))
    }

    @Test
    fun `weekdays in week order`() {
        // Aunque el conjunto no tiene orden, el resumen sigue el orden de la semana (lunes a domingo).
        val fridayFirst = linkedSetOf(DayOfWeek.FRIDAY, DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY)

        assertEquals("Lun, Mié, Vie", repeatSummary(AlarmRepeat.Weekdays(fridayFirst), labels))
    }

    @Test
    fun `all seven weekdays show the daily summary`() {
        assertEquals(
            "Todos los días",
            repeatSummary(AlarmRepeat.Weekdays(AlarmRepeat.ALL_DAYS), labels),
        )
        assertEquals(
            "Todos los días",
            repeatSummary(AlarmRepeat.Weekdays(DayOfWeek.values().toSet()), labels),
        )
    }

    @Test
    fun `single weekday`() {
        assertEquals(
            "Dom",
            repeatSummary(AlarmRepeat.Weekdays(setOf(DayOfWeek.SUNDAY)), labels),
        )
        assertEquals(
            "Jue",
            repeatSummary(AlarmRepeat.Weekdays(setOf(DayOfWeek.THURSDAY)), labels),
        )
    }

    @Test
    fun `every n days summary`() {
        val repeat = AlarmRepeat.EveryNDays(days = 5, anchor = LocalDate.of(2026, 1, 1))

        assertEquals("Cada 5 días", repeatSummary(repeat, labels))
    }

    @Test
    fun `date summary shows the short date`() {
        assertEquals(
            "31/12/2026",
            repeatSummary(AlarmRepeat.Date(LocalDate.of(2026, 12, 31)), labels),
        )
        // Día y mes con dos dígitos, año con cuatro.
        assertEquals("05/03/2026", formatShortDate(LocalDate.of(2026, 3, 5)))
    }

    @Test
    fun `snooze summary shows local 24 hour time`() {
        // 10:41 UTC = 07:41 en Buenos Aires (UTC-3).
        val snoozedUntil = Instant.parse("2026-03-10T10:41:00Z").toEpochMilli()

        assertEquals("Pospuesta hasta 07:41", snoozeSummary(snoozedUntil, buenosAires, labels))
        // La hora es la local de la zona recibida y se muestra en 24 h.
        assertEquals(
            "Pospuesta hasta 23:05",
            snoozeSummary(
                Instant.parse("2026-03-10T23:05:00Z").toEpochMilli(),
                ZoneId.of("UTC"),
                labels,
            ),
        )
    }

    @Test
    fun `null snooze has no summary`() {
        assertNull(snoozeSummary(snoozedUntilEpochMs = null, zone = buenosAires, labels = labels))
    }
}
