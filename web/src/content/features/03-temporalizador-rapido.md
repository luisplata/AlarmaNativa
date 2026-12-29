---
title: "Temporalizador rápido"
summary: "Atajos de 1, 5, 10, 15, 30 y 60 minutos, o minutos y segundos a mano: de 1 segundo a 24 horas."
order: 3
source: app/src/main/kotlin/com/bellseboss/alarma/ui/TimerScreen.kt
---

Evidencia: PRESET_MINUTES en TimerScreen.kt, rango 1 s–86.400 s en Trigger.kt, cuenta regresiva con TriggerMath.formatCountdown y cancelación del temporalizador activo.
