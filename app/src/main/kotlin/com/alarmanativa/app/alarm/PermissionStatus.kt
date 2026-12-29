package com.alarmanativa.app.alarm

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * Estado de los permisos que la app necesita para mostrar y sonar la alarma: notificaciones
 * (API 33+, se piden en tiempo de ejecución) y alarma a pantalla completa sobre el bloqueo
 * (API 34+, permiso especial). En versiones anteriores el sistema no los exige y se consideran
 * concedidos.
 */
data class PermissionStatus(
    val notificationsGranted: Boolean = true,
    val fullScreenIntentGranted: Boolean = true,
) {
    /** `true` si falta al menos uno de los permisos. */
    val hasMissing: Boolean
        get() = !notificationsGranted || !fullScreenIntentGranted
}

/** Consulta el estado actual de los permisos; la UI la relee cuando corresponde refrescar. */
fun interface PermissionChecker {
    fun current(): PermissionStatus
}

/** [PermissionChecker] sobre el estado real del sistema. */
class AndroidPermissionChecker(context: Context) : PermissionChecker {

    private val appContext: Context = context.applicationContext

    override fun current(): PermissionStatus = PermissionStatus(
        notificationsGranted = notificationsGranted(),
        fullScreenIntentGranted = fullScreenIntentGranted(),
    )

    private fun notificationsGranted(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    private fun fullScreenIntentGranted(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
            appContext.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()
}
