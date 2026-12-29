package com.bellseboss.alarma

import android.app.Application
import com.bellseboss.alarma.di.AppContainer

/**
 * [Application] de la app. Sólo construye el grafo manual de dependencias ([AppContainer]);
 * no arranca servicios, tareas periódicas ni ningún trabajo en segundo plano.
 */
class AlarmaApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
