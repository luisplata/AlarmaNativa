package com.bellseboss.alarma.di

import android.content.Context
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.bellseboss.alarma.alarm.AlarmNotifications
import com.bellseboss.alarma.alarm.AlarmScheduler
import com.bellseboss.alarma.alarm.AndroidAlarmScheduler
import com.bellseboss.alarma.alarm.AndroidPermissionChecker
import com.bellseboss.alarma.alarm.PermissionChecker
import com.bellseboss.alarma.alarm.RingingService
import com.bellseboss.alarma.alarm.RingtonePlayer
import com.bellseboss.alarma.alarm.TriggerCoordinator
import com.bellseboss.alarma.data.DataStoreTriggerStore
import com.bellseboss.alarma.data.TriggerStore
import com.bellseboss.alarma.data.triggersDataStore
import com.bellseboss.alarma.ui.AppViewModel
import java.time.Instant
import java.time.ZoneId

/**
 * Grafo de dependencias armado a mano (sin Hilt ni KSP): un store sobre DataStore, un scheduler
 * sobre AlarmManager, un coordinador que los mantiene consistentes, las piezas del timbre
 * (notificación y reproductor, compartidas con el servicio), el chequeo de permisos y la
 * fábrica del único ViewModel. Se crea una sola vez en [com.bellseboss.alarma.AlarmaApp].
 */
class AppContainer(context: Context) {

    private val appContext: Context = context.applicationContext

    /** Reloj y zona compartidos por el coordinador y el ViewModel (reemplazables en tests). */
    private val clock: () -> Instant = { Instant.now() }
    private val zone: () -> ZoneId = { ZoneId.systemDefault() }

    val triggerStore: TriggerStore = DataStoreTriggerStore(appContext.triggersDataStore)

    val alarmScheduler: AlarmScheduler = AndroidAlarmScheduler(appContext)

    val triggerCoordinator: TriggerCoordinator =
        TriggerCoordinator(triggerStore, alarmScheduler, clock = clock, zone = zone)

    val alarmNotifications: AlarmNotifications = AlarmNotifications(appContext)

    val ringtonePlayer: RingtonePlayer = RingtonePlayer(appContext)

    val permissionChecker: PermissionChecker = AndroidPermissionChecker(appContext)

    val appViewModelFactory: ViewModelProvider.Factory = viewModelFactory {
        initializer {
            AppViewModel(
                store = triggerStore,
                coordinator = triggerCoordinator,
                permissionChecker = permissionChecker,
                onDismissRinging = { triggerId ->
                    RingingService.requestDismiss(appContext, triggerId)
                },
                onSnoozeRinging = { triggerId ->
                    RingingService.requestSnooze(appContext, triggerId)
                },
                clock = clock,
                zone = zone,
            )
        }
    }
}
