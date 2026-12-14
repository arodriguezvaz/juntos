import logging
from datetime import datetime, timedelta, timezone
from pathlib import Path
import firebase_admin
from firebase_admin import credentials, messaging

from app.config import settings
from app.db import get_conn

logger = logging.getLogger(__name__)
_firebase_ready = False


def _ensure_firebase_app() -> bool:
    global _firebase_ready
    if _firebase_ready:
        return True
    cred_path = settings.fcm_service_account_json
    if cred_path is None or not cred_path.exists():
        logger.warning("FCM service account JSON no configurado; notificaciones desactivadas.")
        return False
    try:
        if not firebase_admin._apps:
            cred = credentials.Certificate(str(cred_path))
            firebase_admin.initialize_app(cred)
        _firebase_ready = True
        return True
    except Exception:
        logger.exception("No se pudo inicializar Firebase Admin SDK")
        return False


def send_activity_push(
    tokens: list[str],
    title: str,
    body: str,
    data: dict[str, str] | None = None,
) -> int:
    """Envía una notificación genérica de actividad por FCM."""
    if not tokens:
        return 0
    if not _ensure_firebase_app():
        return 0

    sent = 0
    for token in tokens:
        msg = messaging.Message(
            notification=messaging.Notification(title=title, body=body),
            data=data or {"type": "activity"},
            token=token,
        )
        try:
            messaging.send(msg)
            sent += 1
        except Exception:
            logger.exception("Error enviando push FCM de actividad a token %s...", token[:10])
    return sent


def send_reunion_push(tokens: list[str], encounter_id: int) -> int:
    """Envía una notificación genérica por FCM con el encounter_id."""
    if not tokens:
        return 0
    if not _ensure_firebase_app():
        return 0

    sent = 0
    for token in tokens:
        msg = messaging.Message(
            notification=messaging.Notification(
                title="Juntos",
                body="Parece que lleváis un rato juntos. ¿Inmortalizamos el momento?",
            ),
            data={
                "encounter_id": str(encounter_id),
                "type": "reunion",
            },
            token=token,
        )
        try:
            messaging.send(msg)
            sent += 1
        except Exception:
            logger.exception("Error enviando push FCM a token %s...", token[:10])
    return sent


_QUIET_WINDOW_SECONDS = 120
_MAX_WAIT_SECONDS = 600


def _activity_body(kind: str, count: int) -> str:
    if kind == "photo":
        return (
            "Nuevo recuerdo en vuestro álbum"
            if count == 1
            else f"Se han subido {count} nuevos recuerdos a tu álbum"
        )
    if kind == "comment":
        return (
            "Nuevo comentario en un recuerdo"
            if count == 1
            else f"Tienes {count} nuevos comentarios"
        )
    if kind == "reaction":
        return (
            "Nueva reacción en un recuerdo"
            if count == 1
            else f"Tienes {count} nuevas reacciones"
        )
    return "Nueva actividad en Juntos"


def queue_activity(conn, recipient: str, kind: str, now: datetime | None = None) -> None:
    """Encola una notificación de actividad para agruparla antes de enviarla."""
    now_iso = (now or datetime.now(timezone.utc)).isoformat()
    conn.execute(
        """
        INSERT INTO pending_notifications (recipient, kind, count, first_at, last_at)
        VALUES (?, ?, 1, ?, ?)
        ON CONFLICT(recipient, kind) DO UPDATE SET
            count = count + 1,
            last_at = excluded.last_at
        """,
        (recipient, kind, now_iso, now_iso),
    )


def flush_pending_notifications(db_path: Path, now: datetime | None = None) -> int:
    """Envía notificaciones agrupadas cuya ventana de espera ha expirado."""
    current = now or datetime.now(timezone.utc)
    quiet_cutoff = current - timedelta(seconds=_QUIET_WINDOW_SECONDS)
    max_cutoff = current - timedelta(seconds=_MAX_WAIT_SECONDS)
    total_sent = 0

    with get_conn(db_path) as conn:
        rows = conn.execute(
            "SELECT recipient, kind, count, first_at, last_at FROM pending_notifications"
        ).fetchall()

        for row in rows:
            last_at = datetime.fromisoformat(row["last_at"])
            first_at = datetime.fromisoformat(row["first_at"])
            if last_at.tzinfo is None:
                last_at = last_at.replace(tzinfo=timezone.utc)
            if first_at.tzinfo is None:
                first_at = first_at.replace(tzinfo=timezone.utc)

            if last_at <= quiet_cutoff or first_at <= max_cutoff:
                tokens = [
                    r["fcm_token"]
                    for r in conn.execute(
                        "SELECT fcm_token FROM device_tokens WHERE user_id = ?",
                        (row["recipient"],),
                    ).fetchall()
                ]
                body = _activity_body(row["kind"], int(row["count"]))
                total_sent += send_activity_push(
                    tokens,
                    title="Juntos",
                    body=body,
                    data={"type": "activity", "kind": row["kind"]},
                )
                conn.execute(
                    "DELETE FROM pending_notifications WHERE recipient = ? AND kind = ?",
                    (row["recipient"], row["kind"]),
                )

    return total_sent
