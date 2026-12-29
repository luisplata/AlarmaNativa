# Assets para Play Store

Acá vive todo lo que se sube al listing de Play. Los límites de cada pieza se verificaron contra los [requisitos de assets de Play](https://support.google.com/googleplay/android-developer/answer/9866151). Los pasos manuales de Play Console están en el [README de la raíz](../../README.md#pasos-manuales-en-play-console).

## Qué hay

| Archivo | Qué es | Especificación de Play | Verificado |
|---|---|---|---|
| `icon-512.png` | Ícono de la app en la tienda | PNG 512×512, 32 bits (RGBA), full-bleed, ≤1 MiB | 512×512 RGBA con alpha opaco (255), 53.509 B |
| `icon-source.svg` | Fuente vectorial del ícono (canvas 108×108 de svg-mcp) | — | Se usa para regenerar los PNG |
| `feature-graphic.png` | Gráfico de funciones | PNG/JPEG 1024×500, RGB sin alpha, ≤1 MB, sin texto | 1024×500 RGB, 64.251 B |
| `screenshots/01-alarmas-permisos.png` | Primer arranque: tarjeta de permisos y lista vacía | Teléfono, 9:16, PNG 24 bits sin alpha | 1080×2400 RGB |
| `screenshots/02-alarmas.png` | Lista con 3 alarmas (07:30 Levantarme, 09:00 Trabajo, 23:00 Dormir desactivada) | Ídem | 1080×2400 RGB |
| `screenshots/03-editor.png` | Editor "Nueva alarma" con 07:30 y etiqueta | Ídem | 1080×2400 RGB |
| `screenshots/04-temporalizador.png` | Temporalizador activo "Pizza" (5 min) | Ídem | 1080×2400 RGB |
| `screenshots/05-timbre.png` | Pantalla de timbre real de un temporalizador de 10 s | Ídem | 1080×2400 RGB |

Play pide entre 2 y 8 capturas de teléfono, cada lado entre 320 y 3840 px y ratio máximo 2:1. Con 5 capturas 1080×2400 (ratio 9:20) alcanza. No hay capturas de tablet ni video; son opcionales.

## Cómo se generaron

### Ícono

- **Diseño**: canvas de 108×108 en svg-mcp (`ic_launcher_background` + `ic_launcher_foreground` + `ic_launcher_monochrome` son la traducción a vector drawable de ese canvas). Concepto "dial nocturno": fondo `#00506E`, halo `#0F6285`, esfera `#F7F9FD`, campanas/patas/martillo `#87CFF9`, agujas `#101416` en 7:30 y eje con punto cielo. El motivo entra en el círculo seguro de 66 dp.
- **PNG**: svg-mcp exportó el canvas a 864 px (8 px/dp). Con PIL se recorta el centro de 72 dp (la zona visible del ícono adaptativo) y se generan:
  - `app/src/main/res/mipmap-{m,h,xh,xxh,xxxh}dpi/ic_launcher.png` (rectángulo redondeado, radio 20 %) e `ic_launcher_round.png` (círculo) en 48, 72, 96, 144 y 192 px.
  - `store/play/icon-512.png`: 512×512 full-bleed, alpha opaco.
- **Feature graphic**: canvas 1024×500 en svg-mcp (reloj a la izquierda, anillos concéntricos `#23759B`/`#87CFF9` de sonido a la derecha, sin texto porque la fuente de svg-mcp es pixel 5×7). Exportado a PNG y convertido a RGB con PIL (`Image.convert("RGB")`).

### Capturas

- **AVD**: `android emulator create medium_phone` (perfil Medium Phone: 1080×2400 a 420 dpi, Android 16 / API 36, imagen `system-images;android-36;google_apis_playstore;x86_64`, aceleración WHPX). Arranque: `android emulator start --headless medium_phone`.
- **APK**: artifact `alarma-nativa-debug-apk` del CI de `main` (run 52567711965, commit 6a04a3f, el primero con el ícono nuevo). Se instaló con `adb install -r app-debug.apk`; no se compiló local.
- **Datos**: permisos de notificación concedidos con `adb shell pm grant com.bellseboss.alarma android.permission.POST_NOTIFICATIONS` después de capturar el 01. Las alarmas se crearon desde la UI (07:30 "Levantarme", 09:00 "Trabajo", 23:00 "Dormir" y se apagó el switch de Dormir).
- **Secuencia**:
  1. `01`: primer arranque real, con la tarjeta "Para que la alarma suene completa" (en API 36 sólo falta POST_NOTIFICATIONS) y la lista vacía.
  2. `02`: tras conceder notificaciones y crear las 3 alarmas.
  3. `03`: editor "Nueva alarma" con 07:30 y la etiqueta escrita, teclado oculto.
  4. `04`: pestaña Temporalizador, preset de 5 min, etiqueta "Pizza", "Iniciar"; se captura la cuenta regresiva corriendo.
  5. `05`: se cancela ese temporalizador, se arma uno de 10 s con etiqueta "Pizza", se toca "Iniciar" y, cuando suena (notificación "Sonando. Tocá para abrir la alarma."), se toca la notificación para abrir el timbre. La captura es de la pantalla de timbre real (reloj actual, "Pizza", botón "Descartar") mientras el servicio sigue sonando.
- **Captura**: `adb exec-out screencap -p` (1080×2400 RGBA) y PIL `convert("RGB")` + `optimize=True`. El tamaño ya era 1080×2400; no hizo falta `wm size`.
- **Notas del emulador**: el primer intento de timbre real dejó el emulador lento y hubo que reiniciarlo en frío (los datos de la app persisten en DataStore). En el reinicio, el launcher y la pantalla de arranque mostraron el ícono nuevo sin recortes. El emulador es headless: el audio del timbre no se verificó de oído, sólo el servicio y la UI.

## Regenerar

1. **Ícono**: recrear el canvas de 108×108 en svg-mcp (fuente en `icon-source.svg`), exportar PNG a escala 8 (864 px) y correr el recorte/derivados con PIL: centro de 72 dp → tamaños legacy con máscara (20 % redondeado / círculo) + `icon-512.png`. Los vector drawables (`res/drawable/ic_launcher_{background,foreground,monochrome}.xml`) usan los mismos paths y colores; si cambia el diseño, actualizarlos a mano o desde el SVG exportado.
2. **Feature graphic**: recrear el canvas 1024×500 en svg-mcp, exportar PNG y convertir a RGB con PIL.
3. **Capturas**: crear el AVD, arrancarlo headless, bajar el artifact `alarma-nativa-debug-apk` del último CI verde de `main` (`gh run download <run-id> -n alarma-nativa-debug-apk`), instalar, repetir la secuencia de arriba y convertir cada captura a RGB.
4. **Verificar**: que `icon-512.png` sea 512×512 RGBA (≤1 MiB), `feature-graphic.png` 1024×500 RGB, y cada captura 1080×2400 RGB sin alpha.
