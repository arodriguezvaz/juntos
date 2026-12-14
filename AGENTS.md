# AGENTS.md — Proyecto Juntos

Guía de contexto y convenciones para agentes de IA trabajando en este repositorio.

## 1. Visión general
**Juntos** es una app privada *self-hosted* para **2 personas** (`user_a` y `user_b`, configurables en `.env`) que detecta cuando llevan un rato físicamente juntos tras haber estado separados y envía una notificación push para inmortalizar el momento con una foto o un vídeo en un álbum compartido.

- **Simplicidad ante todo:** no añadir sobre-ingeniería multiusuario, registro ni dependencias innecesarias.

## 2. Estructura del monorepo
- `backend/`: API en Python (FastAPI + SQLite + Docker Compose).
  - `app/main.py`: endpoints REST (`GET /health`, `GET /info`, `POST /login`, `GET /me`, `POST /profile/avatar`, `GET /album`, `GET /activity`, `POST /photos` con `taken_at`/`lat`/`lon`/`source_hash` y subida de imagen o vídeo, `PATCH /photos/{photo_id}` para editar el pie de foto, `GET /media/{filename}`, `DELETE /photos/{photo_id}`, `POST /photos/{photo_id}/reactions`, `POST /photos/{photo_id}/comments`, `DELETE /comments/{comment_id}`, `POST /encounters/manual`, `POST /ping`, `POST /proximity`, `POST /device-token`) y loops asíncronos (`_detector_loop`, `_notification_flush_loop`).
  - `app/detector.py`: máquina de estados híbrida (BLE reciente con `rssi >= -85` en los últimos 15 min; si no, GPS como refuerzo), cálculo Haversine con `accuracy`, cooldown, horario silencioso y purga de pings >48 h.
  - `app/notifications.py`: envío de push FCM vía `firebase-admin`.
  - `app/media.py`: fotos (2000 px / 600 px), vídeos (MP4 720p, máx. 30 s), avatares 256 px, micro-placeholder LQIP 16×16 (`blur_data`) y eliminación de EXIF/GPS con Pillow + FFmpeg.
  - `app/db.py`, `app/auth.py`, `app/config.py`: SQLite (`encounters`, `photos` con `content_hash`, `pings`, `proximity_pings`, `device_tokens`, `detector_state`, `profiles`, `photo_reactions`, `photo_comments`, `pending_notifications`), auth Bearer estática (`hmac.compare_digest`), login por nombre + contraseña (`USER_A_PASSWORD`/`USER_B_PASSWORD` o `APP_PASSWORD`), `ble_service_uuid` único por instancia, rate limit de login y `pydantic-settings`.
  - `scripts/import_takeout.py`: importación masiva de álbumes de Google Takeout conservando fechas reales y detectando autor por modelo EXIF (`pixel` → `user_a`, resto → `user_b`).
  - `backup/`: `backup_to_r2.sh` (lee credenciales R2 desde `.env` o `rclone.conf`), `rclone.conf.example`, `README_BACKUP.md`.
  - `tests/`: `test_api.py`, `test_detector.py`.
- `android/`: App nativa Android (Kotlin + Jetpack Compose + Material 3).
  - `minSdk = 26`, `targetSdk = 36`, `compileSdk = 36`, **AGP 9.0.1**, **Kotlin 2.2.10**, **Gradle 9.3.1**.
  - **Sin Hilt ni Room** en V1: inyección manual en `AppContainer` (`JuntosApplication.kt`), persistencia en `DataStore` (`SettingsStore.kt`, sin URL de servidor hardcodeada y con `bleServiceUuid` dinámico), caché persistente de imágenes (`filesDir/image_cache`, 250 MB, `respectCacheHeaders(false)`).
  - Pantallas principales: `setup/SetupScreen.kt` (flujo en 2 pasos con GlassTokens/Haze: URL del servidor → `GET /info` → selector de nombres o entrada manual + contraseña), `album/AlbumScreen.kt` + `album/MosaicGrid.kt` (mosaico asimétrico estilo Google Fotos con zoom 3↔5 columnas por pellizco, selección por arrastre, bola de scroll rápido, LQIP 16×16 y badge/duración de vídeos), `viewer/PhotoViewerDialog.kt` (visor inmersivo in-window con reacciones, comentarios y reproducción de vídeo con Media3 ExoPlayer) y `settings/SettingsScreen.kt` (botón manual, pausa, permisos de ubicación + BLE, servidor y cierre de sesión).
  - Estructura UI (`ui/`): `album/` (pantalla, ViewModel, mosaico, barras, hojas y píldora de subida), `viewer/` (visor y reproductor de vídeo), `settings/` (pantalla + ViewModel), `setup/` (login), `common/` (`PhotoShareHelper`) y `components/` (catálogo reutilizable: `GlassIconButton`, `GlassPill`, `GlassCard`, `GlassSheet`, `GlassTopBar`, `GlassFab`, `JuntosButton`, `ActionTile`). `JuntosApp.kt` queda en la raíz de `ui/` y `theme/` centraliza tokens y tipografía.
  - Detección híbrida en segundo plano: `location/` (`WorkManager` cada 15 min) + `proximity/` (`BleProximityService` como FGS `connectedDevice`, arrancado desde `MainActivity.onStart`, `BootReceiver` y `SettingsScreen`, y detenido al cerrar sesión o desactivar la proximidad).
  - Vídeos: el cliente acepta hasta 30 s / 30 MB; el servidor transcribe a MP4 H.264 720p + AAC 96 kbps sin metadatos, extrae miniatura 600 px y LQIP, y el visor los reproduce con Media3.
  - Icono de app: Adaptive Icon vectorial de un círculo terracota centrado (`ic_launcher.xml`, `ic_launcher_background.xml`, `ic_launcher_foreground.xml`, `ic_launcher_monochrome.xml`).
  - Nota AGP 9.0.1: `org.jetbrains.kotlin.android` está integrado en AGP 9; no añadirlo en `app/build.gradle.kts`.
  - `google-services` plugin se aplica condicionalmente solo si existe `android/app/google-services.json`.
  - Release: `.github/workflows/release-android.yml` firma el APK con secretos (`ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`) y lo adjunta a la GitHub Release al crear un tag `v*`.

## 3. Comandos de verificación
- **Backend tests:**
  ```bash
  cd backend && .venv/bin/python -m pytest -q
  ```
- **Android build (debug APK):**
  ```bash
  cd android && JAVA_HOME=/opt/android-studio/jbr ./gradlew :app:assembleDebug
  ```

## 4. Privacidad, seguridad y despliegue
- **Nunca commitear secretos ni datos locales:** `.env`, `backend/data/`, `backend/secrets/`, `backend/.venv/`, `android/local.properties`, `android/app/google-services.json`.
- **Privacidad de medios:** eliminar siempre metadatos EXIF/GPS de los archivos tanto en cliente (`ImageProcessor.kt`) como en servidor (`media.py`). Las coordenadas `lat/lon` se envían aparte y se guardan en la tabla `photos` (se devuelven en `/album`); cualquier uso futuro debe documentarse.
- **Notificaciones FCM:** enviar solo mensaje genérico + `encounter_id` en `data` (nunca coordenadas ni nombres).
- **Despliegue *self-hosted*:**
  - El contenedor escucha en `127.0.0.1:8010:8000` (en `backend/docker-compose.selfhost.yml` sin red externa; en `backend/docker-compose.yml` conectado a la red Docker externa `proxy` para Nginx Proxy Manager).
  - Si se sincroniza por `rsync` a un servidor remoto, excluir `.venv`, `__pycache__`, `.pytest_cache`, `data`, `.env`, `secrets`.
  - CI: `.github/workflows/ci-backend.yml` ejecuta `pytest` en `ubuntu-latest` en cada push/PR que toque `backend/`.
  - El reverse proxy (ej. Nginx Proxy Manager) debe tener `client_max_body_size 45M;` para admitir vídeos de hasta 30 MB.

## 5. Sistema de diseño y tokens UI
- **Paleta principal:** acento terracota cálido `#D97757` (`Terracotta`), fondo claro crema `#FAF7F2` (`CreamCanvas`), fondo oscuro `#131411` (`DarkBackground`) y verde de estado `#5E9E6E` (`LocationActive`).
- **Tipografía:** Playfair Display (títulos editoriales y notas) y Poppins (interfaz y etiquetas), empaquetadas en `res/font/` y centralizadas en `Type.kt`.
- **Cristal translúcido (`GlassTokens` + `Haze`):**
  - Usar siempre las constantes de `android/app/src/main/java/com/juntos/app/ui/theme/GlassTokens.kt` (`BlurBar = 28.dp`, `BlurControl = 24.dp`, `BlurSheet = 32.dp`, `TintControlAlpha`, `TintSheetAlpha`, `BorderAlpha`, tamaños táctiles) para mantener consistencia en toda la app.
  - **Superficies:** las tarjetas y superficies elevadas usan `surfaceContainerLowest` en ambos modos (blanco en claro y `#1C1C19` en oscuro), para que nunca queden hundidas respecto al fondo.
  - **Overlays in-window:** los paneles desplegables (añadir recuerdo, comentarios) y el visor de fotos deben renderizarse dentro de la misma ventana Compose con `AnimatedVisibility` + `BackHandler` (no como `Dialog` ni `ModalBottomSheet` separados) para que `hazeEffect` difumine realmente las fotos detrás y se respete el *edge-to-edge*.
  - En las barras superiores usar degradado vertical suave hacia `Color.Transparent` junto a `HazeProgressive.verticalGradient(1f → 0f)` sin divisores duros.
