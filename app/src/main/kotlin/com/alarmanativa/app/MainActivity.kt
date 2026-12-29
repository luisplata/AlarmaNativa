package com.alarmanativa.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.alarmanativa.app.ui.App
import com.alarmanativa.app.ui.AppViewModel

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    val container = (application as AlarmaApp).container
    setContent {
      val appViewModel: AppViewModel = viewModel(factory = container.appViewModelFactory)
      App(viewModel = appViewModel)
    }
  }
}
