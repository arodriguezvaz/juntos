# Guía de despliegue *self-hosted* (Juntos)

Juntos está diseñado para que cada pareja despliegue su propio servidor privado con Docker Compose y conecte la app Android directamente a su dominio.

---

## 1. Requisitos previos

- Un servidor Linux (VPS, Raspberry Pi, Oracle Cloud Free Tier, etc.) con **Docker** y **Docker Compose**.
- Un dominio o subdominio con HTTPS (por ejemplo usando Nginx Proxy Manager, Caddy o Traefik + Let's Encrypt).

---

## 2. Configurar el backend

1. Clona el repositorio y entra en `backend/`:
   ```bash
   git clone <URL_DEL_REPOSITORIO> juntos
   cd juntos/backend
   ```

2. Crea tu archivo `.env` a partir de la plantilla:
   ```bash
   cp .env.example .env
   ```

3. Edita `.env` con tus datos:
   - Genera dos tokens largos y aleatorios (por ejemplo con `openssl rand -hex 24`) para `USER_A_TOKEN` y `USER_B_TOKEN`.
   - Configura `USER_A_NAME` y `USER_B_NAME` con vuestros nombres.
   - Configura `APP_PASSWORD` (contraseña compartida) o, si preferís contraseñas distintas, `USER_A_PASSWORD` y `USER_B_PASSWORD`.
   - Opcional: si no quieres que `GET /info` muestre vuestros nombres antes de iniciar sesión, cambia `PUBLIC_USER_NAMES=false` (en la app se escribirá el nombre manualmente).
   - Opcional: `BLE_SERVICE_UUID` se autogenera de forma única para vuestra instancia al primer arranque; no hace falta rellenarlo salvo que quieras migrar un UUID existente.
   - Ajusta `TIMEZONE` a vuestra zona horaria (por ejemplo `Europe/Madrid`, `America/Mexico_City`, etc.).

4. Crea los directorios locales y levanta el contenedor:
   ```bash
   mkdir -p data secrets
   docker compose -f docker-compose.selfhost.yml up -d --build
   ```

5. Comprueba que responde en local:
   ```bash
   curl http://127.0.0.1:8010/health
   # {"status":"ok"}
   ```

---

## 3. Configurar HTTPS (Reverse Proxy)

Apunta tu dominio (ej. `https://juntos.tudominio.com`) a `http://127.0.0.1:8010` con certificado TLS (Let's Encrypt).

> **Importante:** permite subidas de al menos **45 MB** para soportar vídeos de hasta 30 MB:
> - **Nginx / Nginx Proxy Manager:** añade `client_max_body_size 45M;` (puedes usar `backend/nginx.conf.example` como base).
> - **Caddy:** funciona sin límite estricto por defecto.

---

## 4. Conectar la app Android

1. Instala el APK en ambos móviles.
2. En la pantalla inicial, introduce la URL de tu servidor (`https://juntos.tudominio.com`) y pulsa **Continuar**.
3. Elige tu nombre (o escríbelo manualmente) e introduce la contraseña configurada en `.env`.
4. Concede los permisos de ubicación en segundo plano y dispositivos cercanos (BLE) en **Ajustes** para activar la detección de reencuentros.

La app obtendrá automáticamente el `ble_service_uuid` único de vuestro servidor para que vuestros móviles solo se detecten entre sí, aunque otras parejas cercanas también usen Juntos.

---

## 5. Notificaciones Push propias (Opcional, Firebase FCM)

La app funciona completamente sin Firebase (álbum, vídeos, reacciones, comentarios, detección BLE y GPS). Si además queréis recibir **notificaciones push** en vuestra instancia propia:

1. Crea un proyecto gratuito en [Firebase Console](https://console.firebase.google.com/).
2. Registra una app Android con el paquete `com.juntos.app` y descarga `google-services.json`.
3. En Firebase Console → *Configuración del proyecto → Cuentas de servicio*, genera una clave privada JSON y guárdala en tu servidor como `backend/secrets/firebase-service-account.json`.
4. Compila tu propio APK colocando `google-services.json` en `android/app/google-services.json` (o haciendo *fork* del repositorio y usando el workflow `.github/workflows/release-android.yml` con el secreto `GOOGLE_SERVICES_JSON_BASE64`).
5. Reinicia el contenedor del backend:
   ```bash
   docker compose -f docker-compose.selfhost.yml restart
   ```

---

## 6. Copias de seguridad (Opcional)

Puedes programar backups nocturnos incrementales hacia Cloudflare R2 siguiendo [`backend/backup/README_BACKUP.md`](backend/backup/README_BACKUP.md).
