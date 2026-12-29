package com.bellseboss.alarma.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.bellseboss.alarma.alarm.AlarmRepeat
import com.bellseboss.alarma.alarm.Trigger
import com.bellseboss.alarma.alarm.TriggerKind
import java.io.File
import java.time.DayOfWeek
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Pruebas de [DataStoreTriggerStore] sobre un DataStore Preferences real (archivo temporal):
 * lectura v2 con caída a v1, migración atómica en la primera escritura y operaciones de escritura
 * ([DataStoreTriggerStore.update], [DataStoreTriggerStore.setEnabled], etc.).
 */
class DataStoreTriggerStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val keyV2 = stringPreferencesKey(DataStoreTriggerStore.KEY_TRIGGERS_V2)
    private val keyV1 = stringPreferencesKey(DataStoreTriggerStore.KEY_TRIGGERS_V1)

    private lateinit var scope: CoroutineScope
    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var store: DataStoreTriggerStore

    private val alarm = Trigger(
        id = "a1",
        kind = TriggerKind.ALARM,
        label = "Despertar",
        enabled = true,
        hour = 7,
        minute = 30,
    )

    private val legacyAlarmLine = "a1|ALARM|true|7|30|||Despertar"

    private val timer = Trigger(
        id = "t1",
        kind = TriggerKind.TIMER,
        label = "Té",
        enabled = true,
        durationSeconds = 300,
        endsAtEpochMs = 1_800_000_000_000,
    )

    @Before
    fun setUp() {
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { File(tempFolder.root, "test.preferences_pb") },
        )
        store = DataStoreTriggerStore(dataStore)
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun `reads triggers from triggers_v2 when present`() = runBlocking {
        val expected = listOf(alarm, timer)
        dataStore.edit { it[keyV2] = TriggerCodec.encode(expected) }

        assertEquals(expected, store.triggers.first())
    }

    @Test
    fun `falls back to triggers_v1 and decodes legacy as daily`() = runBlocking {
        dataStore.edit { it[keyV1] = legacyAlarmLine }

        val triggers = store.triggers.first()

        assertEquals(listOf(alarm), triggers)
        assertEquals(AlarmRepeat.Daily, triggers.single().repeat)
        assertNull(triggers.single().snoozedUntilEpochMs)
        assertNull(triggers.single().lastHandledOccurrenceEpochMs)
    }

    @Test
    fun `prefers triggers_v2 over triggers_v1`() = runBlocking {
        val newer = alarm.copy(label = "Nueva", hour = 8)
        dataStore.edit {
            it[keyV1] = legacyAlarmLine
            it[keyV2] = TriggerCodec.encode(listOf(newer))
        }

        assertEquals(listOf(newer), store.triggers.first())
    }

    @Test
    fun `first write stores v2 and removes v1 in the same edit`() = runBlocking {
        dataStore.edit { it[keyV1] = legacyAlarmLine }

        store.upsert(timer)

        val preferences = dataStore.data.first()
        assertNull(preferences[keyV1])
        assertEquals(TriggerCodec.encode(listOf(alarm, timer)), preferences[keyV2])
    }

    @Test
    fun `empty list in v2 does not fall back to v1`() = runBlocking {
        dataStore.edit {
            it[keyV1] = legacyAlarmLine
            it[keyV2] = ""
        }

        assertTrue(store.triggers.first().isEmpty())
    }

    @Test
    fun `update transforms atomically and returns updated trigger`() = runBlocking {
        store.upsert(alarm)
        val expected = alarm.copy(
            snoozedUntilEpochMs = 1_800_000_060_000,
            lastHandledOccurrenceEpochMs = 1_800_000_000_000,
        )

        val result = store.update("a1") { current ->
            current.copy(
                snoozedUntilEpochMs = 1_800_000_060_000,
                lastHandledOccurrenceEpochMs = 1_800_000_000_000,
            )
        }

        assertEquals(expected, result)
        assertEquals(expected, store.get("a1"))
        assertEquals(listOf(expected), store.triggers.first())
    }

    @Test
    fun `update returns null for unknown id and writes nothing`() = runBlocking {
        dataStore.edit { it[keyV1] = legacyAlarmLine }

        val result = store.update("missing") { it.copy(label = "Nunca") }

        assertNull(result)
        val preferences = dataStore.data.first()
        assertEquals(legacyAlarmLine, preferences[keyV1])
        assertNull(preferences[keyV2])
    }

    @Test
    fun `update keeps previous value when transform result invalid`() = runBlocking {
        store.upsert(alarm)

        val result = store.update("a1") { it.copy(hour = 99) }

        assertNull(result)
        assertEquals(alarm, store.get("a1"))
    }

    @Test
    fun `setEnabled false clears snooze and disables`() = runBlocking {
        val snoozed = alarm.copy(
            snoozedUntilEpochMs = 1_800_000_060_000,
            lastHandledOccurrenceEpochMs = 1_800_000_000_000,
        )
        store.upsert(snoozed)

        store.setEnabled("a1", false)

        assertEquals(
            snoozed.copy(enabled = false, snoozedUntilEpochMs = null),
            store.get("a1"),
        )

        store.setEnabled("a1", true)

        assertEquals(
            snoozed.copy(enabled = true, snoozedUntilEpochMs = null),
            store.get("a1"),
        )
    }

    @Test
    fun `upsert replaces existing`() = runBlocking {
        store.upsert(alarm)
        val replacement = alarm.copy(
            label = "Nuevo",
            hour = 6,
            repeat = AlarmRepeat.Weekdays(setOf(DayOfWeek.TUESDAY)),
        )

        store.upsert(replacement)

        assertEquals(listOf(replacement), store.triggers.first())
    }

    @Test
    fun `upsert ignores invalid`() = runBlocking {
        store.upsert(alarm.copy(hour = 99))

        assertNull(store.get("a1"))
        assertTrue(store.triggers.first().isEmpty())
    }

    @Test
    fun `delete removes`() = runBlocking {
        store.upsert(alarm)
        store.upsert(timer)

        store.delete("a1")

        assertNull(store.get("a1"))
        assertEquals(listOf(timer), store.triggers.first())
    }
}
