---
title: "Sonido de alarma en bucle"
summary: "Suena la alarma del sistema en bucle: arranca al 20 % del volumen del reproductor y sube 10 puntos cada 10 segundos hasta el 100 % a los 80 segundos. Si no se puede reproducir, cae a la notificación o al timbre. El servicio en primer plano existe solo mientras suena."
order: 6
source: app/src/main/kotlin/com/bellseboss/alarma/alarm/RingtonePlayer.kt
---

Evidencia: RingtonePlayer.kt (MediaPlayer en loop, USAGE_ALARM, cadena alarma → notificación → timbre, sube la ganancia del reproductor con AlarmVolume: 0,2 → 1,0 en 80 s con VolumeShaper STEP y ticker de respaldo); AlarmVolume.kt (INITIAL_GAIN 0,2, +0,1 cada 10 s, RAMP_DURATION_MS 80 s; nunca toca el volumen de las transmisiones del sistema ni DND); RingingService.kt (FGS mediaPlayback efímero, START_NOT_STICKY, se detiene al detener o al posponer).
