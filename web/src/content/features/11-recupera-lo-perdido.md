---
title: "Recupera lo que se perdió hace hasta 5 minutos"
summary: "Si una alarma o un temporalizador venció hace 5 minutos o menos, suena apenas volvés a abrir la app o el teléfono termina de arrancar, en lugar de saltar al día siguiente o darse por vencido."
order: 11
source: app/src/main/kotlin/com/bellseboss/alarma/alarm/TriggerCoordinator.kt
---

Evidencia: TriggerCoordinator.CATCH_UP_GRACE_MS = 300.000 ms (inclusive) y reconcile() usan TriggerMath.reconcileAlarmAt / isWithinCatchUpGrace (TriggerMath.kt); AppViewModel.refresh() reconcilia en cada onResume (MainActivity.kt) y BootReceiver.kt al arrancar o al cambiar el permiso de alarmas exactas. Un catch-up que no se puede programar no se mueve al día siguiente: se reintenta en la próxima reconciliación (TriggerCoordinatorTest.kt, AppViewModelTest.kt).
