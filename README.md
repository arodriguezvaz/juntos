# Juntos

App privada de Android + backend ligero para **2 personas** que detecta cuándo lleváis un rato físicamente juntos tras haber estado separados y os avisa para guardar una foto o un vídeo del momento en un álbum compartido.

---

## Arquitectura

```
App Android (Kotlin + Compose)
   │  HTTPS (DuckDNS + Let's Encrypt)
   ▼
Nginx Proxy Manager (red Docker externa "proxy")
   │  HTTP 127.0.0.1:8010 -> 8000
   ▼
juntos-api (FastAPI + SQLite + Pillow + FFmpeg)
   ├── /app/data/juntos.db
   ├── /app/data/media/          (fotos 2000px, vídeos 720p/30s, miniaturas 600px, LQIP y avatares 256px)
   ├── Detector cada 5 min       (BLE + GPS -> FCM)
   └── Backup nocturno (04:15)   (rclone -> Cloudflare R2)
```

---

## Estructura del proyecto

- [`backend/`](backend): API REST con FastAPI, SQLite, procesado de fotos y vídeos con Pillow + FFmpeg, detector de reencuentros, notificaciones FCM y scripts de backup a Cloudflare R2.
- [`android/`](android): App Android nativa (Kotlin, Jetpack Compose, Material 3, `minSdk 26`, `targetSdk 36`, sin Hilt ni Room).
- [`SELF_HOSTING.md`](SELF_HOSTING.md): Guía paso a paso para desplegar tu propia instancia privada.
- [`AGENTS.md`](AGENTS.md): Reglas y comandos de referencia para agentes de IA.

---

## Contrato API

Todas las rutas de la API salvo `GET /health`, `GET /info` y `POST /login` requieren `Authorization: Bearer <token>`.

| Método | Ruta | Descripción |
| :--- | :--- | :--- |
| `GET` | `/health` | Comprobación de estado (`{"status": "ok"}`, sin auth) |
| `GET` | `/info` | Identificación del servidor y lista de nombres (si `PUBLIC_USER_NAMES=true`, sin auth) |
| `POST` | `/login` | `{ name, password }` → `{ token, user_id, name, avatar_url, ble_service_uuid }`; máximo 10 fallos por IP cada 5 min |
| `GET` | `/me` | Devuelve `{ user_id, name, avatar_url, ble_service_uuid }` del token actual |
| `POST` | `/profile/avatar` | `multipart/form-data` (`file`); recorta a 256×256 y devuelve `{ avatar_url }` |
| `POST` | `/ping` | Recibe `{ lat, lon, accuracy, timestamp }` |
| `POST` | `/proximity` | Recibe `{ rssi }` de un anuncio BLE; mínimo 60 s entre pings por defecto |
| `POST` | `/device-token` | Registra `{ fcm_token }` para notificaciones push |
| `POST` | `/encounters/manual` | Crea un encuentro manual y devuelve `{ encounter_id, title }` |
| `GET` | `/album` | Encuentros con fotos/vídeos, reacciones y comentarios |
| `POST` | `/photos` | `multipart/form-data` (`file` obligatorio; `encounter_id`, `caption`, `taken_at`, `lat` y `lon` opcionales); admite imagen o vídeo |
| `GET` | `/media/{filename}` | Sirve fotos, vídeos, miniaturas y avatares autenticados |
| `DELETE` | `/photos/{photo_id}` | Borra un recuerdo propio (foto o vídeo) y sus archivos |
| `POST` | `/photos/{photo_id}/reactions` | `{ emoji }`; alterna la reacción del usuario actual |
| `POST` | `/photos/{photo_id}/comments` | `{ text }` (máx. 300 caracteres); crea un comentario |
| `DELETE` | `/comments/{comment_id}` | Borra un comentario propio |

### Límites de subida

- **Fotos:** se redimensionan a 2000 px, miniatura de 600 px, LQIP de 16×16 y sin EXIF/GPS.
- **Vídeos:** máximo 30 s y 30 MB; el servidor los convierte a MP4 H.264 720p con audio AAC 96 kbps, sin metadatos, miniatura y LQIP.
- **Avatares:** recorte cuadrado de 256×256 y sin EXIF/GPS.
- **Comentarios:** 300 caracteres. **Reacciones:** emoji de hasta 16 caracteres.
- **Proxy:** `client_max_body_size 45M;` para que quepan los vídeos de hasta 30 MB.

---

## Detector de reencuentros (Backend)

Ejecutado cada 5 minutos en segundo plano (`backend/app/detector.py`):
- **BLE primero:** si hay un `proximity_ping` reciente (≤ 15 min) con `rssi ≥ -85`, se considera que estáis juntos.
- **GPS de refuerzo:** si BLE no confirma, se calcula Haversine con el `accuracy` de ambos dispositivos (se descartan pings de más de 45 min o con `accuracy > 200 m`).
- **Condición:** separados (`> 2 h` sin verse o distancia `> 1 km`) → juntos `≥ 20 min` a `< 150 m`.
- **Anti-spam:** cooldown configurable de `10 h`, horario silencioso `23:00–08:00` (`Europe/Madrid`) y purga automática de pings `> 48 h`.
- **Privacidad:** la notificación FCM solo contiene texto genérico y el `encounter_id`.

---

## Desarrollo y pruebas

### Backend
```bash
cd backend
python3 -m venv .venv
.venv/bin/pip install -r requirements.txt
.venv/bin/python -m pytest -q
```

### Android
1. Abrir `android/` en Android Studio (o compilar por CLI):
   ```bash
   cd android
   JAVA_HOME=/opt/android-studio/jbr ./gradlew :app:assembleDebug
   ```
2. Para activar notificaciones push (FCM), descarga `google-services.json` desde Firebase Console (package `com.juntos.app`) y colócalo en `android/app/google-services.json`.

Todas las variables de configuración (tokens, contraseña, detector, BLE, vídeo, FCM y R2) están documentadas en [`backend/.env.example`](backend/.env.example).

---

## Release del APK

El workflow [`.github/workflows/release-android.yml`](.github/workflows/release-android.yml) firma y publica el APK al crear un tag `v*`:

```bash
git tag v1.0.0
git push origin v1.0.0
```

También se puede lanzar manualmente desde GitHub Actions. Secretos necesarios: `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` y `ANDROID_KEY_PASSWORD`; opcionalmente `GOOGLE_SERVICES_JSON_BASE64`. El APK queda adjunto en la Release como `juntos-v1.0.0.apk`.

---

## Despliegue *self-hosted*

Consulta la guía paso a paso en [`SELF_HOSTING.md`](SELF_HOSTING.md) para desplegar tu propia instancia con Docker Compose, reverse proxy HTTPS (`client_max_body_size 45M;`), notificaciones push opcionales (Firebase FCM) y backups nocturnos en Cloudflare R2 ([`backend/backup/README_BACKUP.md`](backend/backup/README_BACKUP.md)).
