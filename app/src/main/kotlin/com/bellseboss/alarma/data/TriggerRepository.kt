package com.bellseboss.alarma.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.bellseboss.alarma.alarm.Trigger
import com.bellseboss.alarma.alarm.TriggerKind
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Instancia única de DataStore para los triggers (archivo `triggers`). */
val Context.triggersDataStore: DataStore<Preferences> by preferencesDataStore(name = "triggers")

/**
 * Persistencia de [Trigger]. Es la única fuente de verdad: todo el estado de alarmas y
 * temporalizadores vive acá y sobrevive a la muerte del proceso.
 */
interface TriggerStore {
    val triggers: Flow<List<Trigger>>
    suspend fun upsert(trigger: Trigger)
    suspend fun delete(id: String)
    suspend fun setEnabled(id: String, enabled: Boolean)
    suspend fun get(id: String): Trigger?
    /** Alarma → queda deshabilitada; temporalizador → se elimina. */
    suspend fun completeFire(id: String)
}

/**
 * [TriggerStore] respaldado por DataStore Preferences, con la lista completa serializada por
 * [TriggerCodec] bajo la clave `triggers_v1`.
 */
class DataStoreTriggerStore(
    private val dataStore: DataStore<Preferences>,
) : TriggerStore {

    private val key = stringPreferencesKey(KEY_TRIGGERS_V1)

    override val triggers: Flow<List<Trigger>> =
        dataStore.data
            .catch { error ->
                if (error is IOException) emit(emptyPreferences()) else throw error
            }
            .map { preferences -> TriggerCodec.decode(preferences[key].orEmpty()) }

    override suspend fun upsert(trigger: Trigger) {
        if (trigger.validate() != null) return
        dataStore.edit { preferences ->
            val current = TriggerCodec.decode(preferences[key].orEmpty())
            val next = if (current.any { it.id == trigger.id }) {
                current.map { if (it.id == trigger.id) trigger else it }
            } else {
                current + trigger
            }
            preferences[key] = TriggerCodec.encode(next)
        }
    }

    override suspend fun delete(id: String) {
        dataStore.edit { preferences ->
            val current = TriggerCodec.decode(preferences[key].orEmpty())
            preferences[key] = TriggerCodec.encode(current.filterNot { it.id == id })
        }
    }

    override suspend fun setEnabled(id: String, enabled: Boolean) {
        dataStore.edit { preferences ->
            val current = TriggerCodec.decode(preferences[key].orEmpty())
            if (current.none { it.id == id }) return@edit
            val next = current.map { if (it.id == id) it.copy(enabled = enabled) else it }
            preferences[key] = TriggerCodec.encode(next)
        }
    }

    override suspend fun get(id: String): Trigger? =
        triggers.first().firstOrNull { it.id == id }

    override suspend fun completeFire(id: String) {
        dataStore.edit { preferences ->
            val current = TriggerCodec.decode(preferences[key].orEmpty())
            val target = current.firstOrNull { it.id == id } ?: return@edit
            val next = when (target.kind) {
                TriggerKind.ALARM -> current.map {
                    if (it.id == id) it.copy(enabled = false) else it
                }

                TriggerKind.TIMER -> current.filterNot { it.id == id }
            }
            preferences[key] = TriggerCodec.encode(next)
        }
    }

    private companion object {
        const val KEY_TRIGGERS_V1 = "triggers_v1"
    }
}
