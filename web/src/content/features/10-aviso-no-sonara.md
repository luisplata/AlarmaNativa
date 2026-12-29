---
title: "Aviso de que no va a sonar"
summary: "Si el sistema no aceptó programar una alarma o un temporalizador, la fila te avisa antes de que confíes en ella. Dice: «No sonará: activá Alarmas y recordatorios en Ajustes»."
order: 10
source: app/src/main/res/values/strings.xml
---

Evidencia: trigger_unschedulable_badge en strings.xml; se dibuja en AlarmRow (AlarmsScreen.kt) y en ActiveTimer (TimerScreen.kt) cuando el id está en unschedulableIds.
