package com.bellseboss.alarma.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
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

    /** Inserta o reemplaza el trigger; ignora los que no pasan [Trigger.validate]. */
    suspend fun upsert(trigger: Trigger)
    suspend fun delete(id: String)

    /** Activa o desactiva; desactivar también limpia el posponer pendiente. */
    suspend fun setEnabled(id: String, enabled: Boolean)
    suspend fun get(id: String): Trigger?

    /**
     * Lee el trigger [id] y lo transforma con [transform] de forma atómica dentro de la misma
     * edición del store. Devuelve el trigger actualizado, o `null` si no existe o si el
     * resultado no es válido (en ese caso no escribe nada).
     */
    suspend fun update(id: String, transform: (Trigger) -> Trigger): Trigger?

    /** Alarma → queda deshabilitada sin posponer; temporalizador → se elimina. */
    suspend fun completeFire(id: String)
}

/**
 * [TriggerStore] respaldado por DataStore Preferences, con la lista completa serializada por
 * [TriggerCodec] bajo la clave `triggers_v2`.
 *
 * Lee `triggers_v2` si la clave está presente (aunque esté vacía) y, si no, cae a `triggers_v1`
 * con el formato legacy de 8 campos (repetición diaria y sin estado por disparo). Toda escritura
 * guarda `triggers_v2` y elimina `triggers_v1` en la misma edición, de modo que la migración es
 * atómica y `triggers_v1` nunca queda tras la primera escritura.
 */
class DataStoreTriggerStore(
    private val dataStore: DataStore<Preferences>,
) : TriggerStore {

    private val keyV2 = stringPreferencesKey(KEY_TRIGGERS_V2)
    private val keyV1 = stringPreferencesKey(KEY_TRIGGERS_V1)

    override val triggers: Flow<List<Trigger>> =
        dataStore.data
            .catch { error ->
                if (error is IOException) emit(emptyPreferences()) else throw error
            }
            .map { preferences -> read(preferences) }

    override suspend fun upsert(trigger: Trigger) {
        if (trigger.validate() != null) return
        dataStore.edit { preferences ->
            val current = read(preferences)
            val next = if (current.any { it.id == trigger.id }) {
                current.map { if (it.id == trigger.id) trigger else it }
            } else {
                current + trigger
            }
            write(preferences, next)
        }
    }

    override suspend fun delete(id: String) {
        dataStore.edit { preferences ->
            val current = read(preferences)
            write(preferences, current.filterNot { it.id == id })
        }
    }

    override suspend fun setEnabled(id: String, enabled: Boolean) {
        dataStore.edit { preferences ->
            val current = read(preferences)
            if (current.none { it.id == id }) return@edit
            val next = current.map { trigger ->
                when {
                    trigger.id != id -> trigger
                    enabled -> trigger.copy(enabled = true)
                    else -> trigger.copy(enabled = false, snoozedUntilEpochMs = null)
                }
            }
            write(preferences, next)
        }
    }

    override suspend fun get(id: String): Trigger? =
        triggers.first().firstOrNull { it.id == id }

    override suspend fun update(id: String, transform: (Trigger) -> Trigger): Trigger? {
        var updated: Trigger? = null
        dataStore.edit { preferences ->
            val current = read(preferences)
            val existing = current.firstOrNull { it.id == id } ?: return@edit
            val candidate = transform(existing)
            if (candidate.id != id || candidate.validate() != null) return@edit
            write(preferences, current.map { if (it.id == id) candidate else it })
            updated = candidate
        }
        return updated
    }

    override suspend fun completeFire(id: String) {
        dataStore.edit { preferences ->
            val current = read(preferences)
            val target = current.firstOrNull { it.id == id } ?: return@edit
            val next = when (target.kind) {
                TriggerKind.ALARM -> current.map {
                    if (it.id == id) {
                        it.copy(enabled = false, snoozedUntilEpochMs = null)
                    } else {
                        it
                    }
                }

                TriggerKind.TIMER -> current.filterNot { it.id == id }
            }
            write(preferences, next)
        }
    }

    /** Lista vigente: `triggers_v2` si existe (aunque sea `""`), si no `triggers_v1`. */
    private fun read(preferences: Preferences): List<Trigger> {
        val raw = preferences[keyV2] ?: preferences[keyV1].orEmpty()
        return TriggerCodec.decode(raw)
    }

    /** Escritura v2 y eliminación de la clave legacy en la misma edición. */
    private fun write(preferences: MutablePreferences, triggers: List<Trigger>) {
        preferences[keyV2] = TriggerCodec.encode(triggers)
        preferences.remove(keyV1)
    }

    companion object {
        const val KEY_TRIGGERS_V2 = "triggers_v2"
        const val KEY_TRIGGERS_V1 = "triggers_v1"
    }
}
