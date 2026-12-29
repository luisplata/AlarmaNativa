# AlarmaNativa

Alarma y temporalizador para Android con Jetpack Compose. Suena aunque la pantalla esté bloqueada: alarmas exactas, timbre a pantalla completa y un servicio en primer plano efímero que sólo vive mientras suena.

- Paquete: `com.bellseboss.alarma`
- minSdk 26, targetSdk 37, Kotlin + Compose
- Esquema interno del timbre: `alarmanativa://ringing/{id}`

## Build y tests

Requisitos: JDK 17 y Android SDK con API 37.

```bash
./gradlew assembleDebug test
```

El CI (`.github/workflows/android-ci.yml`) corre `./gradlew assembleDebug test` en cada push a `main` y en cada PR que toque algo fuera de `web/` (los cambios solo de `web/**` no lo disparan; ver [Web](#web)). El AAB de Play y el APK firmado se arman en `.github/workflows/release.yml` (ver [Release](#release)).

## Web

El sitio público es un proyecto Astro estático en `web/`, sin JS de cliente ni backend: https://luisplata.github.io/AlarmaNativa/ con `/funciones/`, `/descargas/` y `/privacidad/`. Lo publica `.github/workflows/web.yml` en GitHub Pages; en PRs solo corre `check` + `build`.

### Correrlo local

Requiere **Node 24** (el que pide `web/.nvmrc`; con `fnm` o `nvm`):

```bash
cd web
fnm use          # o: nvm use 24
npm ci
npm run dev      # http://localhost:4321/AlarmaNativa/
```

- Astro 7 exige Node `>=22.23.4` y `web/.npmrc` tiene `engine-strict=true`: con un Node anterior `npm ci` falla a propósito. Si tu Node local no llega, el build de referencia es el de CI (Node 24).
- Gates: `npm run check` (`astro check`) y `npm run build` (salida en `web/dist/`). CI es la fuente de verdad.
- `base: '/AlarmaNativa'` en `web/astro.config.mjs`: es un project site de Pages, así que todo link y asset interno tiene que resolverse bajo `/AlarmaNativa/`, también en dev. No escribas `/AlarmaNativa` a mano: los links salen de `web/src/consts/site.ts` vía `withBase`/`resolveHref`, y un link `PENDING` se muestra como "Próximamente" sin `href`.

### Contenido y publicación

| Qué | Dónde |
|---|---|
| Features (una por feature verificada en `main`, con `source`) | `web/src/content/features/*.md` |
| Versiones publicadas (`[]` mientras no haya un APK) | `web/src/content/releases.json` |
| Links externos y estado `PENDING` | `web/src/consts/site.ts` |
| Publicar | mergeá a `main`: `web.yml` valida y deploya a Pages |

Los cambios solo de `web/**` no disparan Android CI (`paths-ignore` en `.github/workflows/android-ci.yml`).

## Firma

El build de release se firma **sólo** con variables de entorno; no hay credenciales en el repo:

| Variable | Qué es |
|---|---|
| `KEYSTORE_PATH` | ruta absoluta al `.jks` de upload |
| `KEYSTORE_PASSWORD` | contraseña del keystore |
| `KEY_ALIAS` | alias de la key (`alarmanativa`) |
| `KEY_PASSWORD` | contraseña de la key (en PKCS12 es igual a `KEYSTORE_PASSWORD`) |

Sin las cuatro, `bundleRelease` (y las tareas de empaquetado y firmado de release) falla nombrándolas; `assembleDebug` y `test` funcionan igual. Es a propósito: no se genera un AAB sin firmar.

### Layout local de `.secrets/`

`.secrets/` está en `.gitignore` (junto con `*.jks`, `*.keystore`, `*.p12`, `key.properties` y `keystore.properties`). Ahí viven:

```text
.secrets/
├── alarmanativa-upload.jks   # upload key: RSA 2048, PKCS12, 10000 días, alias alarmanativa
└── keystore.properties       # storeFile, storePassword, keyAlias, keyPassword (sólo local)
```

Para compilar un release local, exportá las variables desde ese archivo:

```bash
export KEYSTORE_PATH="$PWD/.secrets/alarmanativa-upload.jks"
export KEYSTORE_PASSWORD="$(grep '^storePassword=' .secrets/keystore.properties | cut -d= -f2-)"
export KEY_ALIAS="$(grep '^keyAlias=' .secrets/keystore.properties | cut -d= -f2-)"
export KEY_PASSWORD="$(grep '^keyPassword=' .secrets/keystore.properties | cut -d= -f2-)"
./gradlew bundleRelease
```

### Secretos en GitHub

La upload key y sus datos viven en 4 Actions secrets (Settings, Secrets and variables, Actions):

| Secreto | Contenido |
|---|---|
| `KEYSTORE_BASE64` | `.secrets/alarmanativa-upload.jks` en base64 (`base64 -w0`) |
| `KEYSTORE_PASSWORD` | `storePassword` |
| `KEY_ALIAS` | `alarmanativa` |
| `KEY_PASSWORD` | `keyPassword` |

Para cargarlos o reemplazarlos (por ejemplo tras rotar la key):

```bash
base64 -w0 .secrets/alarmanativa-upload.jks | gh secret set KEYSTORE_BASE64
grep '^storePassword=' .secrets/keystore.properties | cut -d= -f2- | tr -d '\n' | gh secret set KEYSTORE_PASSWORD
printf '%s' alarmanativa | gh secret set KEY_ALIAS
grep '^keyPassword=' .secrets/keystore.properties | cut -d= -f2- | tr -d '\n' | gh secret set KEY_PASSWORD
```

### Backup

Guardá `.secrets/alarmanativa-upload.jks` y `.secrets/keystore.properties` en tu gestor de contraseñas, nunca en el repo ni en un chat. Si perdés la upload key, con Play App Signing activo podés pedir un reset de la upload key en Play Console y subir una nueva. No hace falta tumbar la app.

### Rotación

1. Generá una key nueva con `keytool` (mismo comando de abajo, cambiando el nombre del `.jks`).
2. Actualizá `.secrets/keystore.properties` con la password nueva.
3. Re-cargá los 4 secretos de GitHub con los comandos de arriba.
4. En Play Console: App integrity, Upload key certificate, pedí el reset y subí la key nueva.
5. Borrá la key vieja de `.secrets/`.

Así se generó la upload key actual (con `KEY_PASSWORD` igual a `STORE_PASSWORD` porque PKCS12 ignora una key password distinta):

```bash
KEYTOOL="/c/Program Files/Java/jdk-21/bin/keytool.exe"
STORE_PASSWORD="$(openssl rand -hex 24)"; export STORE_PASSWORD KEY_PASSWORD="$STORE_PASSWORD"
"$KEYTOOL" -genkeypair -keystore .secrets/alarmanativa-upload.jks -storetype PKCS12 -alias alarmanativa \
  -keyalg RSA -keysize 2048 -validity 10000 -storepass:env STORE_PASSWORD -keypass:env KEY_PASSWORD \
  -dname "CN=AlarmaNativa Upload, OU=Mobile, O=AlarmaNativa, L=Buenos Aires, ST=Buenos Aires, C=AR"
```

## Release

1. Bumpeá `versionCode` (siempre +1) y, si corresponde, `versionName` en `app/build.gradle.kts` (`defaultConfig`). Play exige un `versionCode` monotónico.
2. Mergeá el bump a `main`.
3. Dispará el workflow de una de las dos formas:
   - **Tag**: `git tag v1.0 && git push origin v1.0`. El tag tiene que ser `v<versionName>`; si no coincide, el workflow falla.
   - **Manual**: Actions, Release AAB, Run workflow sobre `main`. Crea o actualiza el release del tag `v<versionName>`.
4. `.github/workflows/release.yml` hace todo lo demás:
   - `test` + `bundleRelease` + `assembleRelease` firmados con los 4 secretos (`KEYSTORE_PATH` apunta a `$RUNNER_TEMP/upload.jks`, que se borra siempre al final). El APK se firma con la misma `signingConfig` de release, así que lleva la misma upload key.
   - Verifica el AAB (`jarsigner -verify`, `keytool -printcert -jarfile` con `CN=AlarmaNativa Upload`) y su manifiesto con bundletool 1.18.3 (`validate`, `dump manifest`: package `com.bellseboss.alarma`, `versionCode`, `versionName`, y que el tag coincida con `v<versionName>`).
   - Verifica el APK: firma con `apksigner verify --verbose --print-certs` (tiene que estar `CN=AlarmaNativa Upload`) y manifiesto con `aapt2 dump badging` (mismo package, `versionCode` y `versionName` que el AAB; si no coinciden, falla).
   - Después de verificar, copia las salidas de Gradle a un directorio de staging con nombres branded: `AlarmaNativa-v<versionName>.aab` y `AlarmaNativa-v<versionName>.apk`.
   - Sube dos artifacts (retención 30 días): `alarma-nativa-release-aab` y `alarma-nativa-release-apk` (adentro van los archivos branded).
   - Adjunta ambos al GitHub Release: `AlarmaNativa-v<versionName>.aab` (el que se sube a Play Console) y `AlarmaNativa-v<versionName>.apk` (firmado con la misma upload key, para instalar directo o QA). Idempotente: `release view` + `upload --clobber`, o `release create`.
5. Descargá el AAB o el APK branded desde Releases (`AlarmaNativa-v<versionName>.aab` / `.apk`), o con `gh run download <run-id> -n alarma-nativa-release-aab` / `-n alarma-nativa-release-apk`.

El release v1.0 sólo trae `AlarmaNativa-v1.0.aab` (el AAB original renombrado); el APK se adjunta a partir del próximo release, que además necesita su bump de `versionCode`.

### Verificación local de un AAB o APK descargado

No necesita keystore ni passwords (ejemplos con `AlarmaNativa-v1.0.aab` / `AlarmaNativa-v1.0.apk`):

```bash
jarsigner -verify AlarmaNativa-v1.0.aab            # debe decir "jar verified"
keytool -printcert -jarfile AlarmaNativa-v1.0.aab  # debe mostrar CN=AlarmaNativa Upload
java -jar bundletool-all-1.18.3.jar validate --bundle=AlarmaNativa-v1.0.aab
java -jar bundletool-all-1.18.3.jar dump manifest --bundle=AlarmaNativa-v1.0.aab --xpath=/manifest/@package
java -jar bundletool-all-1.18.3.jar dump manifest --bundle=AlarmaNativa-v1.0.aab --xpath=/manifest/@android:versionCode
java -jar bundletool-all-1.18.3.jar dump manifest --bundle=AlarmaNativa-v1.0.aab --xpath=/manifest/@android:versionName
```

Para el APK (los binarios están en `$ANDROID_HOME/build-tools/<versión>/`):

```bash
apksigner verify --verbose --print-certs AlarmaNativa-v1.0.apk  # DN con CN=AlarmaNativa Upload
aapt2 dump badging AlarmaNativa-v1.0.apk | grep '^package:'     # package, versionCode y versionName
```

## Pasos manuales en Play Console

1. **Cuenta de desarrollador**: US$25 (pago único), verificación de identidad y 2FA.
2. **Crear la app**: nombre AlarmaNativa, gratis, sin anuncios, package `com.bellseboss.alarma`. El package no se puede cambiar después.
3. **App content**:
   - Alarmas exactas: la app usa `USE_EXACT_ALARM` y `SCHEDULE_EXACT_ALARM` (hasta API 32) como función central.
   - Full-screen intent: `USE_FULL_SCREEN_INTENT` para la pantalla de timbre sobre el bloqueo.
   - Foreground service: tipo `mediaPlayback` mientras suena la alarma.
   - Data safety: la app no recopila ni comparte datos; todo queda local en DataStore.
   - Content rating y política de privacidad (URL pública).
   - Anuncios: no.
4. **Listing**: ícono 512×512, feature graphic 1024×500, al menos 4 capturas, descripción corta y larga.
5. **Play App Signing**: dejalo activado. La key de `.secrets/` es sólo la upload key.
6. **Primer upload manual**: subí el AAB a internal testing, probá desde Play y después promové a producción.

## Assets (`store/play/`)

| Asset | Especificación | Límite de Play |
|---|---|---|
| `icon-512.png` | PNG 512×512, 32 bits con alpha | ≤1024 KB |
| `feature-graphic.png` | PNG 1024×500, 24 bits sin alpha (o JPEG) | 1 MB |
| `screenshots/*.png` | capturas reales de la app en emulador, 1080×2400 (9:16), PNG 24 bits sin alpha | 2 a 8 por tipo de dispositivo, cada lado entre 320 y 3840 px, ratio máximo 2:1 |

Los detalles de cómo se generó cada pieza están en `store/play/README.md`.
