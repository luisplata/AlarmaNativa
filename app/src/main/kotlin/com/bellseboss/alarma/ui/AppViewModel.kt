package com.bellseboss.alarma.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bellseboss.alarma.alarm.AlarmRepeat
import com.bellseboss.alarma.alarm.DismissOutcome
import com.bellseboss.alarma.alarm.PermissionChecker
import com.bellseboss.alarma.alarm.PermissionStatus
import com.bellseboss.alarma.alarm.SnoozeOutcome
import com.bellseboss.alarma.alarm.Trigger
import com.bellseboss.alarma.alarm.TriggerCoordinator
import com.bellseboss.alarma.alarm.TriggerKind
import com.bellseboss.alarma.data.TriggerStore
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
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
    /**
     * Id del trigger que está sonando; `null` si no hay timbre activo. La pantalla de timbre
     * sigue visible mientras el trigger persistido siga habilitado y conserve el posponer y la
     * marca de ocurrencia atendida que tenía al empezar a sonar: detenerlo, posponerlo,
     * eliminarlo o deshabilitarlo desde la pantalla o la notificación la cierra.
     */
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
 * Activity en cada `onResume` para releer permisos y reconciliar lo persistido, incluido el
 * catch-up de alarmas y temporalizadores vencidos dentro de la ventana de gracia).
 */
class AppViewModel(
    private val store: TriggerStore,
    private val coordinator: TriggerCoordinator,
    private val permissionChecker: PermissionChecker,
    private val onDismissRinging: (String) -> Unit,
    private val onSnoozeRinging: (String) -> Unit,
    private val clock: () -> Instant = { Instant.now() },
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) : ViewModel() {

    /**
     * Foto del trigger tomada cuando empezó a sonar: id, posponer y ocurrencia atendida. La
     * pantalla de timbre se muestra mientras el trigger persistido siga habilitado y conserve
     * esos mismos valores; cualquier acción (Detener, posponer, eliminar, deshabilitar) los
     * cambia y la cierra, venga de la pantalla o de la notificación, sin IPC adicional.
     */
    private data class RingSession(
        val triggerId: String,
        val snoozedUntilEpochMs: Long?,
        val lastHandledOccurrenceEpochMs: Long?,
    )

    private val screen = MutableStateFlow<Screen>(Screen.Home())
    private val editError = MutableStateFlow<String?>(null)
    private val unschedulableIds = MutableStateFlow<Set<String>>(emptySet())
    private val ringSession = MutableStateFlow<RingSession?>(null)
    private val permissionStatus = MutableStateFlow(permissionChecker.current())

    /**
     * Id del timbre pedido por la Activity mientras se verifica contra el store. Evita que una
     * reconciliación en [refresh] (por ejemplo, al abrir la app desde la notificación de un
     * temporalizador que acaba de vencer) reprograme o elimine el trigger que está sonando.
     */
    private var pendingRingId: String? = null

    val uiState: StateFlow<UiState> = combine(
        store.triggers,
        screen,
        editError,
        unschedulableIds,
        ringSession,
    ) { triggers, currentScreen, error, unschedulable, session ->
        UiState(
            triggers = triggers,
            screen = currentScreen,
            editError = error,
            unschedulableIds = unschedulable,
            ringingId = session?.takeIf { ringing ->
                triggers.any { trigger ->
                    trigger.id == ringing.triggerId &&
                        trigger.enabled &&
                        trigger.snoozedUntilEpochMs == ringing.snoozedUntilEpochMs &&
                        trigger.lastHandledOccurrenceEpochMs == ringing.lastHandledOccurrenceEpochMs
                }
            }?.triggerId,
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
     * Guarda una alarma nueva ([alarmId] nulo) o la edición de una existente, con la regla de
     * repetición [repeat] (por defecto [AlarmRepeat.Daily]).
     *
     * Editar o guardar una alarma limpia su posponer ([Trigger.snoozedUntilEpochMs]). Valida
     * primero lo estructural ([Trigger.validate]: hora, minuto, etiqueta y repetición) y después
     * lo que depende del reloj inyectado ([Trigger.validateAlarm]: días de la semana no vacíos,
     * intervalo 2..365 y fecha estrictamente futura). Si algo falla no persiste nada y deja el
     * mensaje en [UiState.editError] (la pantalla queda en el editor).
     *
     * Si es válida normaliza la repetición (siete días de la semana → [AlarmRepeat.Daily]) y, si
     * es [AlarmRepeat.EveryNDays], fija su ancla con [AlarmRepeat.anchorFor] (hoy si la hora está
     * estrictamente adelante, si no mañana; se vuelve a fijar en cada guardado). Luego persiste el
     * trigger, lo programa en el sistema con [TriggerCoordinator.apply] (próxima ocurrencia
     * estricta, nunca recupera una recién pasada) y vuelve al inicio; si el sistema no pudo
     * programarlo, el trigger igual queda guardado y su id pasa a [UiState.unschedulableIds].
     */
    fun saveAlarm(
        alarmId: String?,
        hour: Int,
        minute: Int,
        label: String,
        repeat: AlarmRepeat = AlarmRepeat.Daily,
    ) {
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
                existing.copy(
                    hour = hour,
                    minute = minute,
                    label = label.trim(),
                    repeat = repeat,
                    snoozedUntilEpochMs = null,
                )
            } else {
                Trigger.newAlarm(hour = hour, minute = minute, label = label, repeat = repeat)
            }
            val validationError = candidate.validate()
            if (validationError != null) {
                editError.value = validationError.message
                return@launch
            }
            val now = clock()
            val zoneId = zone()
            val finalRepeat = when (repeat) {
                is AlarmRepeat.Weekdays ->
                    if (repeat.days == AlarmRepeat.ALL_DAYS) AlarmRepeat.Daily else repeat

                is AlarmRepeat.EveryNDays ->
                    AlarmRepeat.EveryNDays(
                        days = repeat.days,
                        anchor = AlarmRepeat.anchorFor(hour, minute, now, zoneId),
                    )

                else -> repeat.normalized()
            }
            val timeError = Trigger.validateAlarm(finalRepeat, hour, minute, now, zoneId)
            if (timeError != null) {
                editError.value = timeError.message
                return@launch
            }
            val saved = candidate.copy(repeat = finalRepeat)
            store.upsert(saved)
            val scheduled = coordinator.apply(saved)
            unschedulableIds.update { ids ->
                if (scheduled) ids - saved.id else ids + saved.id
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
     * Si está habilitado guarda la [RingSession] con su estado de posponer y ocurrencia
     * atendida; la pantalla se mantiene visible mientras el store conserve esos valores.
     */
    fun ring(triggerId: String) {
        pendingRingId = triggerId
        viewModelScope.launch {
            val trigger = store.get(triggerId)
            if (trigger != null && trigger.enabled) {
                ringSession.value = RingSession(
                    triggerId = trigger.id,
                    snoozedUntilEpochMs = trigger.snoozedUntilEpochMs,
                    lastHandledOccurrenceEpochMs = trigger.lastHandledOccurrenceEpochMs,
                )
            }
            if (pendingRingId == triggerId) {
                pendingRingId = null
            }
        }
    }

    /**
     * "Detener": cierra la pantalla de timbre, avisa al servicio para que corte el audio y
     * retire la notificación, y delega el disparo en [TriggerCoordinator.dismiss]: la alarma
     * repetible queda habilitada y reprogramada para su próxima ocurrencia, la de una fecha
     * sin futuro queda deshabilitada y el temporalizador se elimina. Si la alarma no se pudo
     * reprogramar queda marcada en [UiState.unschedulableIds] ("no sonará"). Sin timbre activo
     * no hace nada; llamarlo dos veces actúa una sola vez.
     */
    fun dismissRinging() {
        val triggerId = ringSession.value?.triggerId ?: return
        ringSession.value = null
        onDismissRinging(triggerId)
        viewModelScope.launch {
            when (coordinator.dismiss(triggerId)) {
                DismissOutcome.REARM_FAILED -> unschedulableIds.update { it + triggerId }
                DismissOutcome.REARMED,
                DismissOutcome.DISABLED,
                DismissOutcome.TIMER_DELETED -> unschedulableIds.update { it - triggerId }

                DismissOutcome.NOTHING -> Unit
            }
        }
    }

    /**
     * "Posponer 10 min": cierra la pantalla de timbre, avisa al servicio para que corte el
     * audio y retire la notificación, y delega en [TriggerCoordinator.snooze]: la alarma queda
     * habilitada con posponer a ahora + 10 minutos y programada para ese instante (la
     * ocurrencia actual queda atendida); un temporalizador no se toca. Si el posponer no se
     * pudo programar la alarma queda marcada en [UiState.unschedulableIds] ("no sonará"). Sin
     * timbre activo no hace nada; llamarlo dos veces actúa una sola vez.
     */
    fun snoozeRinging() {
        val triggerId = ringSession.value?.triggerId ?: return
        ringSession.value = null
        onSnoozeRinging(triggerId)
        viewModelScope.launch {
            when (coordinator.snooze(triggerId)) {
                SnoozeOutcome.FAILED -> unschedulableIds.update { it + triggerId }
                SnoozeOutcome.SNOOZED -> unschedulableIds.update { it - triggerId }
                SnoozeOutcome.NOT_APPLICABLE -> Unit
            }
        }
    }

    /**
     * Relee el estado de los permisos y reconcilia lo persistido con el sistema en cada
     * reanudación de la Activity (`onResume`), haya cambiado o no la capacidad de programar
     * alarmas exactas: re-programa los triggers habilitados con la ventana de catch-up de
     * [TriggerCoordinator] (una alarma o un temporalizador vencidos hace a lo sumo
     * [TriggerCoordinator.CATCH_UP_GRACE_MS] se programan para sonar de inmediato; una alarma
     * fuera de la ventana pasa a su próximo disparo), elimina los temporalizadores vencidos
     * hace más tiempo y actualiza [UiState.unschedulableIds] con los que quedaron sin disparo.
     * Así volver de los ajustes de permisos actualiza la tarjeta y re-programa las alarmas sin
     * reiniciar la app, y abrirla dentro de la ventana recupera un disparo perdido.
     *
     * Si hay un timbre en curso (o pedido y aún sin verificar) no reconcilia, para no reprogramar
     * ni eliminar el trigger que está sonando; se reintenta en la próxima reanudación.
     */
    fun refresh() {
        val status = permissionChecker.current()
        permissionStatus.value = status
        if (uiState.value.ringingId != null || pendingRingId != null) return
        viewModelScope.launch {
            unschedulableIds.value = coordinator.reconcile()
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
