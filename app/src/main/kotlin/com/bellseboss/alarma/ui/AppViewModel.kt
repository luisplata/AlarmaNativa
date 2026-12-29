package com.bellseboss.alarma.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bellseboss.alarma.alarm.PermissionChecker
import com.bellseboss.alarma.alarm.PermissionStatus
import com.bellseboss.alarma.alarm.Trigger
import com.bellseboss.alarma.alarm.TriggerCoordinator
import com.bellseboss.alarma.alarm.TriggerKind
import com.bellseboss.alarma.data.TriggerStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Pestañas de la pantalla de inicio. */
enum class HomeTab {
    /** Lista de alarmas. */
    ALARMS,

    /** Temporalizador: duración, cuenta regresiva y cancelar. */
    TIMER,
}

/**
 * Pantalla visible de la app. No hay librería de navegación: el estado decide qué se muestra y
 * [androidx.activity.compose.BackHandler] vuelve al inicio.
 */
sealed interface Screen {
    /** Pantalla de inicio; [tab] indica si se ve la lista de alarmas o el temporalizador. */
    data class Home(val tab: HomeTab = HomeTab.ALARMS) : Screen

    /** Editor de alarma; [alarmId] nulo significa una alarma nueva. */
    data class EditAlarm(val alarmId: String? = null) : Screen
}

/** Estado completo de la UI, derivado del store persistido y del estado efímero del editor. */
data class UiState(
    /** Todos los triggers persistidos: alarmas y temporalizadores. */
    val triggers: List<Trigger> = emptyList(),
    val screen: Screen = Screen.Home(),
    /** Mensaje de validación del editor de alarma o del temporalizador; `null` si no hay error. */
    val editError: String? = null,
    /** Ids de triggers persistidos que el sistema no aceptó programar (sin permiso exacto o error). */
    val unschedulableIds: Set<String> = emptySet(),
    /** Id del trigger que está sonando ahora; `null` si no hay timbre activo. */
    val ringingId: String? = null,
    /** Estado de los permisos de alarma exacta, notificaciones y pantalla completa que muestra la UI. */
    val permissionStatus: PermissionStatus = PermissionStatus(),
    /**
     * Temporalizador activo que muestra la pestaña Temporalizador: el habilitado que vence
     * primero, o `null` si no hay ninguno.
     */
    val activeTimer: Trigger? = null,
)

/**
 * Único ViewModel de la app: expone [uiState] y ejecuta las acciones del usuario sobre el
 * [TriggerStore] y el [TriggerCoordinator]. No hace trabajo periódico en segundo plano: sólo
 * reacciona a acciones puntuales, al flujo de triggers persistidos y a [refresh] (que llama la
 * Activity al volver al frente para releer permisos y reconciliar cuando cambió el de alarmas
 * exactas).
 */
class AppViewModel(
    private val store: TriggerStore,
    private val coordinator: TriggerCoordinator,
    private val permissionChecker: PermissionChecker,
    private val onDismissRinging: (String) -> Unit,
) : ViewModel() {

    private val screen = MutableStateFlow<Screen>(Screen.Home())
    private val editError = MutableStateFlow<String?>(null)
    private val unschedulableIds = MutableStateFlow<Set<String>>(emptySet())
    private val ringingTriggerId = MutableStateFlow<String?>(null)
    private val permissionStatus = MutableStateFlow(permissionChecker.current())

    /**
     * Capacidad de programar alarmas exactas con la que se reconcilió por última vez; `null`
     * hasta la primera reconciliación (que ocurre en el primer [refresh], al abrir la app).
     */
    private var reconciledExactAlarmGranted: Boolean? = null

    /**
     * Id del timbre pedido por la Activity mientras se verifica contra el store. Evita que una
     * reconciliación en el primer [refresh] (por ejemplo, al abrir la app desde la notificación
     * de un temporalizador que acaba de vencer) complete el trigger que está sonando.
     */
    private var pendingRingId: String? = null

    init {
        // Si el trigger que está sonando deja de estar activo (por ejemplo, se descartó desde
        // la notificación y RingingService lo completó), se cierra la pantalla de timbre.
        viewModelScope.launch {
            store.triggers.collect { triggers ->
                val current = ringingTriggerId.value
                if (current != null && triggers.none { it.id == current && it.enabled }) {
                    ringingTriggerId.value = null
                }
            }
        }
    }

    val uiState: StateFlow<UiState> = combine(
        store.triggers,
        screen,
        editError,
        unschedulableIds,
        ringingTriggerId,
    ) { triggers, currentScreen, error, unschedulable, requestedRingingId ->
        UiState(
            triggers = triggers,
            screen = currentScreen,
            editError = error,
            unschedulableIds = unschedulable,
            ringingId = requestedRingingId?.takeIf { id ->
                triggers.any { it.id == id && it.enabled }
            },
            activeTimer = triggers
                .filter { it.kind == TriggerKind.TIMER && it.enabled }
                .minByOrNull { it.endsAtEpochMs ?: Long.MAX_VALUE },
        )
    }.combine(permissionStatus) { state, permissions ->
        state.copy(permissionStatus = permissions)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = UiState(),
    )

    /** Abre el editor para una alarma nueva. */
    fun startNewAlarm() {
        editError.value = null
        screen.value = Screen.EditAlarm(alarmId = null)
    }

    /** Abre el editor para la alarma existente [id]. */
    fun editAlarm(id: String) {
        editError.value = null
        screen.value = Screen.EditAlarm(alarmId = id)
    }

    /** Cierra el editor sin guardar y vuelve a la lista. */
    fun closeEditor() {
        editError.value = null
        screen.value = Screen.Home()
    }

    /** Cambia la pestaña visible de la pantalla de inicio: alarmas o temporalizador. */
    fun selectTab(tab: HomeTab) {
        editError.value = null
        screen.value = Screen.Home(tab = tab)
    }

    /**
     * Guarda una alarma nueva ([alarmId] nulo) o la edición de una existente.
     *
     * Si la validación falla no persiste nada y deja el mensaje en [UiState.editError] (la
     * pantalla queda en el editor). Si es válida, persiste el trigger, lo programa en el sistema
     * y vuelve al inicio; si el sistema no pudo programarlo, el trigger igual queda guardado y su
     * id pasa a [UiState.unschedulableIds].
     */
    fun saveAlarm(alarmId: String?, hour: Int, minute: Int, label: String) {
        viewModelScope.launch {
            val existing = alarmId?.let { id ->
                store.get(id)?.takeIf { it.kind == TriggerKind.ALARM }
            }
            if (alarmId != null && existing == null) {
                // La alarma a editar ya no existe (por ejemplo, se eliminó): no hay nada que guardar.
                editError.value = null
                screen.value = Screen.Home()
                return@launch
            }
            val candidate = if (existing != null) {
                existing.copy(hour = hour, minute = minute, label = label.trim())
            } else {
                Trigger.newAlarm(hour = hour, minute = minute, label = label)
            }
            val validationError = candidate.validate()
            if (validationError != null) {
                editError.value = validationError.message
                return@launch
            }
            store.upsert(candidate)
            val scheduled = coordinator.apply(candidate)
            unschedulableIds.update { ids ->
                if (scheduled) ids - candidate.id else ids + candidate.id
            }
            editError.value = null
            screen.value = Screen.Home()
        }
    }

    /** Activa o desactiva una alarma; persiste el cambio y registra o cancela su disparo. */
    fun setAlarmEnabled(id: String, enabled: Boolean) {
        viewModelScope.launch {
            store.setEnabled(id, enabled)
            val updated = store.get(id) ?: return@launch
            val scheduled = coordinator.apply(updated)
            unschedulableIds.update { ids -> if (scheduled) ids - id else ids + id }
        }
    }

    /** Elimina una alarma y cancela su disparo pendiente. */
    fun deleteAlarm(id: String) {
        viewModelScope.launch {
            val existing = store.get(id) ?: return@launch
            store.delete(id)
            coordinator.apply(existing.copy(enabled = false))
            unschedulableIds.update { it - id }
            if (screen.value == Screen.EditAlarm(alarmId = id)) {
                editError.value = null
                screen.value = Screen.Home()
            }
        }
    }

    /**
     * Inicia un temporalizador de [durationSeconds] segundos con la etiqueta opcional [label].
     *
     * Valida con [Trigger.validate]: si la duración o la etiqueta no son válidas no persiste
     * nada y deja el mensaje en [UiState.editError]. Si es válido, el [TriggerCoordinator]
     * calcula el instante de vencimiento (ahora + duración), lo persiste en el store y lo
     * programa en el sistema; si el sistema no pudo programarlo, el temporalizador igual queda
     * guardado y su id pasa a [UiState.unschedulableIds]. La cuenta regresiva de la pantalla y
     * el timbre salen del mismo store y del mismo disparo exacto que las alarmas.
     */
    fun startTimer(durationSeconds: Long, label: String) {
        viewModelScope.launch {
            val candidate = Trigger.newTimer(durationSeconds = durationSeconds, label = label)
            val validationError = candidate.validate()
            if (validationError != null) {
                editError.value = validationError.message
                return@launch
            }
            // apply() persiste el temporalizador con el endsAtEpochMs calculado por el coordinador.
            val scheduled = coordinator.apply(candidate)
            unschedulableIds.update { ids ->
                if (scheduled) ids - candidate.id else ids + candidate.id
            }
            editError.value = null
        }
    }

    /**
     * Cancela el temporalizador [id]: lo elimina del store y cancela su disparo pendiente en el
     * sistema. Si [id] no es un temporalizador persistido (por ejemplo, es una alarma o ya no
     * existe) no hace nada.
     */
    fun cancelTimer(id: String) {
        viewModelScope.launch {
            val existing = store.get(id)?.takeIf { it.kind == TriggerKind.TIMER } ?: return@launch
            store.delete(id)
            coordinator.apply(existing.copy(enabled = false))
            unschedulableIds.update { it - id }
        }
    }

    /**
     * Muestra la pantalla de timbre para [triggerId] (llega desde el intent de MainActivity
     * cuando un trigger dispara). Si el trigger ya no existe o está deshabilitado, se ignora.
     */
    fun ring(triggerId: String) {
        pendingRingId = triggerId
        viewModelScope.launch {
            val trigger = store.get(triggerId)
            if (trigger != null && trigger.enabled) {
                ringingTriggerId.value = triggerId
            }
            if (pendingRingId == triggerId) {
                pendingRingId = null
            }
        }
    }

    /**
     * Descarta el timbre en curso: cierra la pantalla, avisa al servicio del timbre para que
     * corte el audio y retire la notificación, y completa el disparo (la alarma queda
     * deshabilitada, el temporalizador se elimina). Sin timbre activo no hace nada.
     */
    fun dismissRinging() {
        val triggerId = ringingTriggerId.value ?: return
        ringingTriggerId.value = null
        onDismissRinging(triggerId)
        viewModelScope.launch {
            store.completeFire(triggerId)
        }
    }

    /**
     * Relee el estado de los permisos y, si cambió la capacidad de programar alarmas exactas
     * (o es la primera lectura, al abrir la app), reconcilia lo persistido con el sistema:
     * re-programa los triggers habilitados, completa los temporalizadores vencidos y actualiza
     * [UiState.unschedulableIds] con los que quedaron sin disparo. La Activity la llama en cada
     * `onResume`, así volver de los ajustes de permisos actualiza la tarjeta y re-programa las
     * alarmas sin reiniciar la app.
     *
     * Si no cambió la capacidad de alarmas exactas no repite la reconciliación, y si hay un
     * timbre en curso (o pedido y aún sin verificar) espera a terminar para no completar el
     * trigger que está sonando.
     */
    fun refresh() {
        val status = permissionChecker.current()
        permissionStatus.value = status
        if (ringingTriggerId.value != null || pendingRingId != null) return
        if (reconciledExactAlarmGranted == status.exactAlarmGranted) return
        reconciledExactAlarmGranted = status.exactAlarmGranted
        viewModelScope.launch {
            unschedulableIds.value = coordinator.reconcile()
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
