---
title: "Sonido de alarma en bucle"
summary: "Suena la alarma del sistema en bucle, con respaldo a notificación o timbre si no se puede reproducir. El servicio en primer plano existe solo mientras suena."
order: 6
source: app/src/main/kotlin/com/bellseboss/alarma/alarm/RingtonePlayer.kt
---

Evidencia: RingtonePlayer.kt (MediaPlayer en loop, USAGE_ALARM, cadena alarma → notificación → timbre); RingingService.kt (FGS mediaPlayback efímero, START_NOT_STICKY, se detiene al descartar).
