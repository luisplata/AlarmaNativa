package com.bellseboss.alarma.alarm

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AlarmRepeatMathTest {

    private val buenosAires = ZoneId.of("America/Argentina/Buenos_Aires")
    private val berlin = ZoneId.of("Europe/Berlin")
    private val monWedFri = AlarmRepeat.Weekdays(
        setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY),
    )

    // ---- Daily ----

    @Test
    fun `daily next and previous match primitives`() {
        // 10:00 en Buenos Aires
        val now = Instant.parse("2026-03-10T13:00:00Z")

        assertEquals(
            TriggerMath.nextAlarmAt(hour = 11, minute = 0, now = now, zone = buenosAires),
            AlarmRepeatMath.nextOccurrence(
                repeat = AlarmRepeat.Daily,
                hour = 11,
                minute = 0,
                after = now,
                zone = buenosAires,
            ),
        )
        assertEquals(
            TriggerMath.previousAlarmAt(hour = 9, minute = 0, now = now, zone = buenosAires),
            AlarmRepeatMath.previousOccurrence(
                repeat = AlarmRepeat.Daily,
                hour = 9,
                minute = 0,
                atOrBefore = now,
                zone = buenosAires,
            ),
        )
    }

    @Test
    fun `daily next at exact time is tomorrow`() {
        // 11:00:00 exactas en Buenos Aires
        val now = Instant.parse("2026-03-10T14:00:00Z")

        val next = AlarmRepeatMath.nextOccurrence(
            repeat = AlarmRepeat.Daily,
            hour = 11,
            minute = 0,
            after = now,
            zone = buenosAires,
        )

        assertEquals(Instant.parse("2026-03-11T14:00:00Z"), next)
    }

    // ---- Weekdays ----

    @Test
    fun `weekdays next later today`() {
        // Miércoles 08:00 en Buenos Aires; las 09:00 de hoy todavía no llegaron
        val now = Instant.parse("2026-03-11T11:00:00Z")

        val next = AlarmRepeatMath.nextOccurrence(
            repeat = monWedFri,
            hour = 9,
            minute = 0,
            after = now,
            zone = buenosAires,
        )

        assertEquals(Instant.parse("2026-03-11T12:00:00Z"), next)
    }

    @Test
    fun `weekdays next picks next selected day`() {
        // Miércoles 10:00 en Buenos Aires: las 09:00 de hoy ya pasaron, sigue el viernes
        val now = Instant.parse("2026-03-11T13:00:00Z")

        val next = AlarmRepeatMath.nextOccurrence(
            repeat = monWedFri,
            hour = 9,
            minute = 0,
            after = now,
            zone = buenosAires,
        )

        assertEquals(Instant.parse("2026-03-13T12:00:00Z"), next)
    }

    @Test
    fun `weekdays next wraps the week`() {
        // Martes 10:00 en Buenos Aires con solo lunes y martes: vuelve el lunes siguiente
        val now = Instant.parse("2026-03-10T13:00:00Z")

        val next = AlarmRepeatMath.nextOccurrence(
            repeat = AlarmRepeat.Weekdays(setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY)),
            hour = 9,
            minute = 0,
            after = now,
            zone = buenosAires,
        )

        assertEquals(Instant.parse("2026-03-16T12:00:00Z"), next)
    }

    @Test
    fun `weekdays previous latest selected and wraps`() {
        // Martes 10:00 en Buenos Aires: el lunes 09:00 fue la última ocurrencia
        val tuesday = Instant.parse("2026-03-10T13:00:00Z")
        assertEquals(
            Instant.parse("2026-03-09T12:00:00Z"),
            AlarmRepeatMath.previousOccurrence(
                repeat = monWedFri,
                hour = 9,
                minute = 0,
                atOrBefore = tuesday,
                zone = buenosAires,
            ),
        )

        // Miércoles 09:00 exactas: cuenta la ocurrencia de hoy (no es posterior)
        val exactWednesday = Instant.parse("2026-03-11T12:00:00Z")
        assertEquals(
            exactWednesday,
            AlarmRepeatMath.previousOccurrence(
                repeat = monWedFri,
                hour = 9,
                minute = 0,
                atOrBefore = exactWednesday,
                zone = buenosAires,
            ),
        )

        // Lunes 10:00 con solo martes elegido: retrocede hasta el martes de la semana anterior
        val monday = Instant.parse("2026-03-09T13:00:00Z")
        assertEquals(
            Instant.parse("2026-03-03T12:00:00Z"),
            AlarmRepeatMath.previousOccurrence(
                repeat = AlarmRepeat.Weekdays(setOf(DayOfWeek.TUESDAY)),
                hour = 9,
                minute = 0,
                atOrBefore = monday,
                zone = buenosAires,
            ),
        )
    }

    @Test
    fun `empty weekdays has no occurrences`() {
        val empty = AlarmRepeat.Weekdays(emptySet())
        val now = Instant.parse("2026-03-10T13:00:00Z")

        assertNull(
            AlarmRepeatMath.nextOccurrence(
                repeat = empty,
                hour = 9,
                minute = 0,
                after = now,
                zone = buenosAires,
            ),
        )
        assertNull(
            AlarmRepeatMath.previousOccurrence(
                repeat = empty,
                hour = 9,
                minute = 0,
                atOrBefore = now,
                zone = buenosAires,
            ),
        )
    }

    // ---- Date ----

    @Test
    fun `date next future instant`() {
        // 2026-12-30 10:00 en Buenos Aires: la fecha 2026-12-31 07:30 todavía está por llegar
        val now = Instant.parse("2026-12-30T13:00:00Z")

        val next = AlarmRepeatMath.nextOccurrence(
            repeat = AlarmRepeat.Date(LocalDate.of(2026, 12, 31)),
            hour = 7,
            minute = 30,
            after = now,
            zone = buenosAires,
        )

        assertEquals(Instant.parse("2026-12-31T10:30:00Z"), next)
    }

    @Test
    fun `date next null at exact time and after`() {
        val repeat = AlarmRepeat.Date(LocalDate.of(2026, 12, 31))
        val occurrence = Instant.parse("2026-12-31T10:30:00Z")

        assertNull(
            AlarmRepeatMath.nextOccurrence(
                repeat = repeat,
                hour = 7,
                minute = 30,
                after = occurrence,
                zone = buenosAires,
            ),
        )
        assertNull(
            AlarmRepeatMath.nextOccurrence(
                repeat = repeat,
                hour = 7,
                minute = 30,
                after = occurrence.plusMillis(1),
                zone = buenosAires,
            ),
        )
        assertNull(
            AlarmRepeatMath.nextOccurrence(
                repeat = repeat,
                hour = 7,
                minute = 30,
                after = Instant.parse("2027-01-01T00:00:00Z"),
                zone = buenosAires,
            ),
        )
    }

    @Test
    fun `date previous at or after instant and null before`() {
        val repeat = AlarmRepeat.Date(LocalDate.of(2026, 12, 31))
        val occurrence = Instant.parse("2026-12-31T10:30:00Z")

        // En el instante exacto cuenta (no es posterior)
        assertEquals(
            occurrence,
            AlarmRepeatMath.previousOccurrence(
                repeat = repeat,
                hour = 7,
                minute = 30,
                atOrBefore = occurrence,
                zone = buenosAires,
            ),
        )
        // Después del instante devuelve la ocurrencia
        assertEquals(
            occurrence,
            AlarmRepeatMath.previousOccurrence(
                repeat = repeat,
                hour = 7,
                minute = 30,
                atOrBefore = Instant.parse("2027-01-01T00:00:00Z"),
                zone = buenosAires,
            ),
        )
        // Antes del instante no hay ocurrencia
        assertNull(
            AlarmRepeatMath.previousOccurrence(
                repeat = repeat,
                hour = 7,
                minute = 30,
                atOrBefore = occurrence.minusMillis(1),
                zone = buenosAires,
            ),
        )
        assertNull(
            AlarmRepeatMath.previousOccurrence(
                repeat = repeat,
                hour = 7,
                minute = 30,
                atOrBefore = Instant.parse("2026-12-30T13:00:00Z"),
                zone = buenosAires,
            ),
        )
    }

    // ---- EveryNDays ----

    @Test
    fun `every n days next first anchored occurrence strictly after now`() {
        // Ancla 2026-01-01 07:00 cada 3 días: 1, 4, 7, ... En Buenos Aires 2026-01-02 10:00
        val now = Instant.parse("2026-01-02T13:00:00Z")

        val next = AlarmRepeatMath.nextOccurrence(
            repeat = AlarmRepeat.EveryNDays(days = 3, anchor = LocalDate.of(2026, 1, 1)),
            hour = 7,
            minute = 0,
            after = now,
            zone = buenosAires,
        )

        assertEquals(Instant.parse("2026-01-04T10:00:00Z"), next)
    }

    @Test
    fun `every n days next today when anchor and time ahead`() {
        // 2026-01-01 06:00 en Buenos Aires: las 07:00 de hoy (ancla) todavía no llegaron
        val now = Instant.parse("2026-01-01T09:00:00Z")

        val next = AlarmRepeatMath.nextOccurrence(
            repeat = AlarmRepeat.EveryNDays(days = 3, anchor = LocalDate.of(2026, 1, 1)),
            hour = 7,
            minute = 0,
            after = now,
            zone = buenosAires,
        )

        assertEquals(Instant.parse("2026-01-01T10:00:00Z"), next)
    }

    @Test
    fun `every n days advances when time passed`() {
        val everyThreeDays = AlarmRepeat.EveryNDays(days = 3, anchor = LocalDate.of(2026, 1, 1))

        // 2026-01-01 07:30 en Buenos Aires: la ocurrencia de hoy ya pasó
        assertEquals(
            Instant.parse("2026-01-04T10:00:00Z"),
            AlarmRepeatMath.nextOccurrence(
                repeat = everyThreeDays,
                hour = 7,
                minute = 0,
                after = Instant.parse("2026-01-01T10:30:00Z"),
                zone = buenosAires,
            ),
        )
        // 2026-01-01 07:00:00 exactas: no es estrictamente posterior, avanza a la siguiente
        assertEquals(
            Instant.parse("2026-01-04T10:00:00Z"),
            AlarmRepeatMath.nextOccurrence(
                repeat = everyThreeDays,
                hour = 7,
                minute = 0,
                after = Instant.parse("2026-01-01T10:00:00Z"),
                zone = buenosAires,
            ),
        )
    }

    @Test
    fun `every n days previous latest at or before`() {
        val everyThreeDays = AlarmRepeat.EveryNDays(days = 3, anchor = LocalDate.of(2026, 1, 1))

        // 2026-01-04 07:00:00 exactas cuenta (no es posterior)
        assertEquals(
            Instant.parse("2026-01-04T10:00:00Z"),
            AlarmRepeatMath.previousOccurrence(
                repeat = everyThreeDays,
                hour = 7,
                minute = 0,
                atOrBefore = Instant.parse("2026-01-04T10:00:00Z"),
                zone = buenosAires,
            ),
        )
        // 2026-01-05 10:00 en Buenos Aires: la última fue el 2026-01-04 07:00
        assertEquals(
            Instant.parse("2026-01-04T10:00:00Z"),
            AlarmRepeatMath.previousOccurrence(
                repeat = everyThreeDays,
                hour = 7,
                minute = 0,
                atOrBefore = Instant.parse("2026-01-05T13:00:00Z"),
                zone = buenosAires,
            ),
        )
        // 2026-01-03 10:00 en Buenos Aires: la última fue el ancla, 2026-01-01 07:00
        assertEquals(
            Instant.parse("2026-01-01T10:00:00Z"),
            AlarmRepeatMath.previousOccurrence(
                repeat = everyThreeDays,
                hour = 7,
                minute = 0,
                atOrBefore = Instant.parse("2026-01-03T13:00:00Z"),
                zone = buenosAires,
            ),
        )
    }

    @Test
    fun `every n days previous null before anchor`() {
        val everyThreeDays = AlarmRepeat.EveryNDays(days = 3, anchor = LocalDate.of(2026, 1, 1))

        // 2025-12-31 23:00 en Buenos Aires: antes del ancla
        assertNull(
            AlarmRepeatMath.previousOccurrence(
                repeat = everyThreeDays,
                hour = 7,
                minute = 0,
                atOrBefore = Instant.parse("2026-01-01T02:00:00Z"),
                zone = buenosAires,
            ),
        )
        // 2026-01-01 06:00 en Buenos Aires: el día del ancla pero antes de su primera ocurrencia
        assertNull(
            AlarmRepeatMath.previousOccurrence(
                repeat = everyThreeDays,
                hour = 7,
                minute = 0,
                atOrBefore = Instant.parse("2026-01-01T09:00:00Z"),
                zone = buenosAires,
            ),
        )
    }

    // ---- Cambios de horario de verano ----

    @Test
    fun `dst daily next keeps wall clock across spring forward and fall back`() {
        // Berlín, 29 de marzo de 2026: a las 02:00 CET el reloj salta a las 03:00 CEST.
        val springEve = Instant.parse("2026-03-28T11:00:00Z") // 12:00 CET del 28
        assertEquals(
            Instant.parse("2026-03-29T05:30:00Z"), // 07:30 CEST
            AlarmRepeatMath.nextOccurrence(
                repeat = AlarmRepeat.Daily,
                hour = 7,
                minute = 30,
                after = springEve,
                zone = berlin,
            ),
        )
        val afterSpring = Instant.parse("2026-03-29T06:00:00Z") // 08:00 CEST del 29
        assertEquals(
            Instant.parse("2026-03-29T05:30:00Z"),
            AlarmRepeatMath.previousOccurrence(
                repeat = AlarmRepeat.Daily,
                hour = 7,
                minute = 30,
                atOrBefore = afterSpring,
                zone = berlin,
            ),
        )

        // Berlín, 25 de octubre de 2026: a las 03:00 CEST el reloj vuelve a las 02:00 CET.
        val fallEve = Instant.parse("2026-10-24T10:00:00Z") // 12:00 CEST del 24
        assertEquals(
            Instant.parse("2026-10-25T06:30:00Z"), // 07:30 CET
            AlarmRepeatMath.nextOccurrence(
                repeat = AlarmRepeat.Daily,
                hour = 7,
                minute = 30,
                after = fallEve,
                zone = berlin,
            ),
        )
        val afterFall = Instant.parse("2026-10-25T07:00:00Z") // 08:00 CET del 25
        assertEquals(
            Instant.parse("2026-10-25T06:30:00Z"),
            AlarmRepeatMath.previousOccurrence(
                repeat = AlarmRepeat.Daily,
                hour = 7,
                minute = 30,
                atOrBefore = afterFall,
                zone = berlin,
            ),
        )
    }

    @Test
    fun `weekdays next across dst uses local time`() {
        val sundays = AlarmRepeat.Weekdays(setOf(DayOfWeek.SUNDAY))

        // Sábado 28 de marzo 12:00 CET → domingo 29 07:30 CEST (05:30Z), no 07:30 CET (06:30Z)
        val springEve = Instant.parse("2026-03-28T11:00:00Z")
        assertEquals(
            Instant.parse("2026-03-29T05:30:00Z"),
            AlarmRepeatMath.nextOccurrence(
                repeat = sundays,
                hour = 7,
                minute = 30,
                after = springEve,
                zone = berlin,
            ),
        )

        // Sábado 24 de octubre 12:00 CEST → domingo 25 07:30 CET (06:30Z)
        val fallEve = Instant.parse("2026-10-24T10:00:00Z")
        assertEquals(
            Instant.parse("2026-10-25T06:30:00Z"),
            AlarmRepeatMath.nextOccurrence(
                repeat = sundays,
                hour = 7,
                minute = 30,
                after = fallEve,
                zone = berlin,
            ),
        )
    }

    @Test
    fun `every n days across dst uses local time`() {
        // Ancla sábado 28 de marzo 07:30 CET (06:30Z); la siguiente es lunes 30 07:30 CEST (05:30Z)
        val spring = AlarmRepeat.EveryNDays(days = 2, anchor = LocalDate.of(2026, 3, 28))
        assertEquals(
            Instant.parse("2026-03-30T05:30:00Z"),
            AlarmRepeatMath.nextOccurrence(
                repeat = spring,
                hour = 7,
                minute = 30,
                after = Instant.parse("2026-03-28T11:00:00Z"),
                zone = berlin,
            ),
        )
        assertEquals(
            Instant.parse("2026-03-30T05:30:00Z"),
            AlarmRepeatMath.previousOccurrence(
                repeat = spring,
                hour = 7,
                minute = 30,
                atOrBefore = Instant.parse("2026-03-30T06:00:00Z"), // 08:00 CEST
                zone = berlin,
            ),
        )

        // Ancla sábado 24 de octubre 07:30 CEST (05:30Z); la siguiente es lunes 26 07:30 CET (06:30Z)
        val fall = AlarmRepeat.EveryNDays(days = 2, anchor = LocalDate.of(2026, 10, 24))
        assertEquals(
            Instant.parse("2026-10-26T06:30:00Z"),
            AlarmRepeatMath.nextOccurrence(
                repeat = fall,
                hour = 7,
                minute = 30,
                after = Instant.parse("2026-10-24T10:00:00Z"), // 12:00 CEST
                zone = berlin,
            ),
        )
    }
}
