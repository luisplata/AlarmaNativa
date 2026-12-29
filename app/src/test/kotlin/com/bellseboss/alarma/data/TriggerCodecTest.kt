package com.bellseboss.alarma.data

import com.bellseboss.alarma.alarm.Trigger
import com.bellseboss.alarma.alarm.TriggerKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TriggerCodecTest {

    private val alarm = Trigger(
        id = "a1",
        kind = TriggerKind.ALARM,
        label = "Despertar",
        enabled = true,
        hour = 7,
        minute = 30,
    )

    private val timer = Trigger(
        id = "t1",
        kind = TriggerKind.TIMER,
        label = "Té",
        enabled = true,
        durationSeconds = 300,
        endsAtEpochMs = 1_800_000_000_000,
    )

    @Test
    fun `empty list encodes to empty string and decodes back to an empty list`() {
        assertEquals("", TriggerCodec.encode(emptyList()))
        assertTrue(TriggerCodec.decode("").isEmpty())
    }

    @Test
    fun `alarm record uses the documented field order`() {
        assertEquals("a1|ALARM|true|7|30|||Despertar", TriggerCodec.encode(listOf(alarm)))
    }

    @Test
    fun `timer record uses the documented field order`() {
        assertEquals("t1|TIMER|true|||300|1800000000000|T%C3%A9", TriggerCodec.encode(listOf(timer)))
    }

    @Test
    fun `round trips alarms and timers`() {
        val triggers = listOf(
            alarm,
            timer,
            alarm.copy(id = "a2", enabled = false, label = ""),
            timer.copy(id = "t2", endsAtEpochMs = null),
        )

        assertEquals(triggers, TriggerCodec.decode(TriggerCodec.encode(triggers)))
    }

    @Test
    fun `round trips special characters in labels`() {
        val labels = listOf(
            "Despertar | mañana\npronto",
            "100% & = ?",
            "  espacios  ",
            "Emoji ⏰ y ñandú",
        )
        val triggers = labels.mapIndexed { index, label -> alarm.copy(id = "a$index", label = label) }

        assertEquals(triggers, TriggerCodec.decode(TriggerCodec.encode(triggers)))
    }

    @Test
    fun `disabled alarm and timer without endsAt round trip`() {
        val triggers = listOf(alarm.copy(enabled = false), timer.copy(endsAtEpochMs = null))

        assertEquals(triggers, TriggerCodec.decode(TriggerCodec.encode(triggers)))
    }

    @Test
    fun `invalid lines are dropped while valid ones survive`() {
        val valid = TriggerCodec.encode(listOf(alarm))
        val raw = listOf(
            "basura",
            "|ALARM|true|7|30|||sin id",
            "x1|ALARM|true|24|30|||hora inválida",
            "x2|ALARM|true|7|75|||minuto inválido",
            "x3|ALARM|maybe|7|30|||enabled inválido",
            "x4|CRON|true|7|30|||kind inválido",
            "x5|ALARM|true|7|||etiqueta",
            "x6|ALARM|true|7|30|||a|b",
            "x7|TIMER|true|||0||duración cero",
            "x8|TIMER|true|||86401||duración excesiva",
            "x9|ALARM|true|7|30|||${"a".repeat(61)}",
            "x10|ALARM|true|abc|30|||hora no numérica",
            "x11|TIMER|true|||300|pronto|endsAt no numérico",
            "x12|ALARM|true|7|30|||%ZZ",
            valid,
        ).joinToString("\n")

        assertEquals(listOf(alarm), TriggerCodec.decode(raw))
    }

    @Test
    fun `alarm ignores timer fields and timer ignores alarm fields on decode`() {
        assertEquals(listOf(alarm), TriggerCodec.decode("a1|ALARM|true|7|30|999|12345|Despertar"))
        assertEquals(
            listOf(timer),
            TriggerCodec.decode("t1|TIMER|true|7|30|300|1800000000000|T%C3%A9"),
        )
    }

    @Test
    fun `decode ignores a trailing newline`() {
        val raw = TriggerCodec.encode(listOf(alarm, timer)) + "\n"

        assertEquals(listOf(alarm, timer), TriggerCodec.decode(raw))
    }
}
