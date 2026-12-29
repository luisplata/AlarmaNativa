package com.bellseboss.alarma.alarm

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * Estado de los permisos que la app necesita para programar y mostrar la alarma: alarma exacta
 * (API 31-32, permiso especial "Alarmas y recordatorios"), notificaciones (API 33+, se piden en
 * tiempo de ejecución) y alarma a pantalla completa sobre el bloqueo (API 34+, permiso especial).
 * En las versiones anteriores a cada requisito el sistema no lo exige y se considera concedido.
 */
data class PermissionStatus(
    val notificationsGranted: Boolean = true,
    val fullScreenIntentGranted: Boolean = true,
    val exactAlarmGranted: Boolean = true,
) {
    /** `true` si falta al menos uno de los permisos. */
    val hasMissing: Boolean
        get() = !notificationsGranted || !fullScreenIntentGranted || !exactAlarmGranted
}

/** Consulta el estado actual de los permisos; la UI la relee cuando corresponde refrescar. */
fun interface PermissionChecker {
    fun current(): PermissionStatus
}

/** [PermissionChecker] sobre el estado real del sistema. */
class AndroidPermissionChecker(context: Context) : PermissionChecker {

    private val appContext: Context = context.applicationContext
    private val alarmManager: AlarmManager = appContext.getSystemService(AlarmManager::class.java)

    override fun current(): PermissionStatus = PermissionStatus(
        notificationsGranted = notificationsGranted(),
        fullScreenIntentGranted = fullScreenIntentGranted(),
        exactAlarmGranted = exactAlarmGranted(),
    )

    private fun notificationsGranted(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    private fun fullScreenIntentGranted(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
            appContext.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()

    private fun exactAlarmGranted(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
}
