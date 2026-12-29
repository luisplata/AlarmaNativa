package com.bellseboss.alarma.alarm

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
    fun `every validation error carries a message for the UI`() {
        TriggerError.entries.forEach { error ->
            assertTrue(error.message.isNotBlank())
        }
    }
}
