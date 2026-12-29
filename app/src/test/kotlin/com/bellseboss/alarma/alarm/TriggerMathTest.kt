package com.bellseboss.alarma.alarm

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class TriggerMathTest {

    private val buenosAires = ZoneId.of("America/Argentina/Buenos_Aires")
    private val newYork = ZoneId.of("America/New_York")

    @Test
    fun `alarm later today fires today`() {
        // 10:00 en Buenos Aires (UTC-3)
        val now = Instant.parse("2026-03-10T13:00:00Z")

        val next = TriggerMath.nextAlarmAt(hour = 11, minute = 0, now = now, zone = buenosAires)

        assertEquals(Instant.parse("2026-03-10T14:00:00Z"), next)
    }

    @Test
    fun `alarm earlier today fires tomorrow`() {
        // 10:00 en Buenos Aires
        val now = Instant.parse("2026-03-10T13:00:00Z")

        val next = TriggerMath.nextAlarmAt(hour = 9, minute = 0, now = now, zone = buenosAires)

        assertEquals(Instant.parse("2026-03-11T12:00:00Z"), next)
    }

    @Test
    fun `alarm at the exact current time fires tomorrow`() {
        // 11:00:00 exactas en Buenos Aires
        val now = Instant.parse("2026-03-10T14:00:00Z")

        val next = TriggerMath.nextAlarmAt(hour = 11, minute = 0, now = now, zone = buenosAires)

        assertEquals(Instant.parse("2026-03-11T14:00:00Z"), next)
    }

    @Test
    fun `alarm ignores the seconds and nanos of now`() {
        // 10:59:59.999 en Buenos Aires: las 11:00 de hoy todavía no pasaron
        val now = Instant.parse("2026-03-10T13:59:59.999Z")

        val next = TriggerMath.nextAlarmAt(hour = 11, minute = 0, now = now, zone = buenosAires)

        assertEquals(Instant.parse("2026-03-10T14:00:00Z"), next)
    }

    @Test
    fun `midnight alarm wraps to the next day`() {
        // 23:59:30 del 10 de marzo en Buenos Aires
        val now = Instant.parse("2026-03-11T02:59:30Z")

        val next = TriggerMath.nextAlarmAt(hour = 0, minute = 0, now = now, zone = buenosAires)

        assertEquals(Instant.parse("2026-03-11T03:00:00Z"), next)
    }

    @Test
    fun `alarm in the clock change gap resolves to the next valid local time`() {
        // 2026-03-08 en Nueva York: a las 02:00 el reloj salta a las 03:00, las 02:30 no existen.
        val now = Instant.parse("2026-03-08T05:00:00Z") // 00:00 EST

        val next = TriggerMath.nextAlarmAt(hour = 2, minute = 30, now = now, zone = newYork)

        assertEquals(Instant.parse("2026-03-08T07:30:00Z"), next) // 03:30 EDT
    }

    @Test
    fun `alarm from the day before across the clock change gap fires at the resolved local time`() {
        val now = Instant.parse("2026-03-07T17:00:00Z") // 12:00 EST del 7 de marzo

        val next = TriggerMath.nextAlarmAt(hour = 2, minute = 30, now = now, zone = newYork)

        assertEquals(Instant.parse("2026-03-08T07:30:00Z"), next) // 03:30 EDT del 8
    }

    @Test
    fun `alarm in the clock change overlap uses the earlier occurrence`() {
        // 2026-11-01 en Nueva York: las 01:30 ocurren dos veces (primero EDT, después EST).
        val now = Instant.parse("2026-11-01T04:00:00Z") // 00:00 EDT

        val next = TriggerMath.nextAlarmAt(hour = 1, minute = 30, now = now, zone = newYork)

        assertEquals(Instant.parse("2026-11-01T05:30:00Z"), next) // 01:30 EDT
    }

    @Test
    fun `alarm already passed in the clock change overlap fires the next day`() {
        val now = Instant.parse("2026-11-01T05:45:00Z") // 01:45 EDT

        val next = TriggerMath.nextAlarmAt(hour = 1, minute = 30, now = now, zone = newYork)

        assertEquals(Instant.parse("2026-11-02T06:30:00Z"), next) // 01:30 EST del día siguiente
    }

    @Test
    fun `timer ends at now plus its duration`() {
        val now = Instant.parse("2026-03-10T13:00:00Z")

        assertEquals(Instant.parse("2026-03-10T13:05:00Z"), TriggerMath.timerEndsAt(now, 300))
        assertEquals(now.plusSeconds(86_400), TriggerMath.timerEndsAt(now, 86_400))
        assertEquals(now, TriggerMath.timerEndsAt(now, 0))
    }

    @Test
    fun `remaining time is the difference and is clamped at zero`() {
        assertEquals(5_000L, TriggerMath.remainingMs(endsAtEpochMs = 10_000, nowEpochMs = 5_000))
        assertEquals(0L, TriggerMath.remainingMs(endsAtEpochMs = 5_000, nowEpochMs = 5_000))
        assertEquals(0L, TriggerMath.remainingMs(endsAtEpochMs = 4_999, nowEpochMs = 5_000))
    }

    @Test
    fun `format remaining below one hour uses minutes and seconds`() {
        assertEquals("00:00", TriggerMath.formatRemaining(0))
        assertEquals("00:00", TriggerMath.formatRemaining(-1_500))
        assertEquals("00:59", TriggerMath.formatRemaining(59_999))
        assertEquals("01:00", TriggerMath.formatRemaining(60_000))
        assertEquals("01:01", TriggerMath.formatRemaining(61_000))
        assertEquals("05:00", TriggerMath.formatRemaining(300_000))
        assertEquals("59:59", TriggerMath.formatRemaining(3_599_000))
    }

    @Test
    fun `format remaining from one hour uses hours minutes and seconds`() {
        assertEquals("1:00:00", TriggerMath.formatRemaining(3_600_000))
        assertEquals("1:01:01", TriggerMath.formatRemaining(3_661_000))
        assertEquals("24:00:00", TriggerMath.formatRemaining(86_400_000))
    }
}
