package com.bellseboss.alarma

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.bellseboss.alarma.alarm.RingingIntents
import com.bellseboss.alarma.ui.App
import com.bellseboss.alarma.ui.AppViewModel

/**
 * Única Activity de la app. Además de la UI normal recibe el intent del timbre
 * (`alarmanativa://ringing/{id}`): avisa al [AppViewModel] para mostrar la pantalla de timbre y,
 * sólo mientras hay un timbre visible, deja la ventana sobre el bloqueo y enciende la pantalla.
 */
class MainActivity : ComponentActivity() {

  private val appViewModel: AppViewModel by viewModels {
    (application as AlarmaApp).container.appViewModelFactory
  }

  /** `true` mientras la pantalla de timbre está visible en esta Activity. */
  private var ringingVisible = false

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    handleRingingIntent(intent)
    setContent {
      App(
        viewModel = appViewModel,
        onRingingChange = ::onRingingChange,
      )
    }
  }

  override fun onResume() {
    super.onResume()
    // Relee permisos y reconcilia siempre lo persistido (con la ventana de catch-up): al volver
    // de los ajustes, o al abrir la app dentro de la ventana de una alarma o temporalizador
    // vencidos, la tarjeta y los disparos quedan al día.
    appViewModel.refresh()
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    handleRingingIntent(intent)
  }

  override fun onStop() {
    super.onStop()
    // Si la Activity se va con un intent de timbre que no llegó a mostrarse, no deja la
    // ventana habilitada sobre el bloqueo.
    if (!ringingVisible) applyRingingWindow(false)
  }

  private fun handleRingingIntent(intent: Intent?) {
    val triggerId = RingingIntents.ringingTriggerIdOf(intent) ?: return
    applyRingingWindow(true)
    appViewModel.ring(triggerId)
  }

  private fun onRingingChange(ringing: Boolean) {
    ringingVisible = ringing
    applyRingingWindow(ringing)
  }

  /** Ventana sobre el bloqueo y pantalla encendida: sólo con el timbre visible. */
  private fun applyRingingWindow(ringing: Boolean) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
      setShowWhenLocked(ringing)
      setTurnScreenOn(ringing)
    } else {
      @Suppress("DEPRECATION")
      val flags = WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
        WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
      if (ringing) {
        window.addFlags(flags)
      } else {
        window.clearFlags(flags)
      }
    }
  }
}
