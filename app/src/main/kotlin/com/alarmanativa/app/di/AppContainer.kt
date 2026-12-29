package com.alarmanativa.app.di

import android.content.Context
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.alarmanativa.app.alarm.AlarmNotifications
import com.alarmanativa.app.alarm.AlarmScheduler
import com.alarmanativa.app.alarm.AndroidAlarmScheduler
import com.alarmanativa.app.alarm.RingtonePlayer
import com.alarmanativa.app.alarm.TriggerCoordinator
import com.alarmanativa.app.data.DataStoreTriggerStore
import com.alarmanativa.app.data.TriggerStore
import com.alarmanativa.app.data.triggersDataStore
import com.alarmanativa.app.ui.AppViewModel

/**
 * Grafo de dependencias armado a mano (sin Hilt ni KSP): un store sobre DataStore, un scheduler
 * sobre AlarmManager, un coordinador que los mantiene consistentes, las piezas del timbre
 * (notificación y reproductor, compartidas con el servicio) y la fábrica del único ViewModel.
 * Se crea una sola vez en [com.alarmanativa.app.AlarmaApp].
 */
class AppContainer(context: Context) {

    private val appContext: Context = context.applicationContext

    val triggerStore: TriggerStore = DataStoreTriggerStore(appContext.triggersDataStore)

    val alarmScheduler: AlarmScheduler = AndroidAlarmScheduler(appContext)

    val triggerCoordinator: TriggerCoordinator = TriggerCoordinator(triggerStore, alarmScheduler)

    val alarmNotifications: AlarmNotifications = AlarmNotifications(appContext)

    val ringtonePlayer: RingtonePlayer = RingtonePlayer(appContext)

    val appViewModelFactory: ViewModelProvider.Factory = viewModelFactory {
        initializer { AppViewModel(triggerStore, triggerCoordinator) }
    }
}
