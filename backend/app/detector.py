import math
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Callable, Literal
from zoneinfo import ZoneInfo

from app.config import settings
from app.db import get_conn
from app.notifications import send_reunion_push

MAX_ACCEPTABLE_ACCURACY_M = 200.0
STALE_PING_MINUTES = 45

SignalStatus = Literal["together", "separated", "unknown"]


def haversine_meters(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    """Distancia real en metros entre dos coordenadas WGS84."""
    r = 6_371_000.0
    phi1 = math.radians(lat1)
    phi2 = math.radians(lat2)
    d_phi = math.radians(lat2 - lat1)
    d_lambda = math.radians(lon2 - lon1)
    a = (
        math.sin(d_phi / 2) ** 2
        + math.cos(phi1) * math.cos(phi2) * math.sin(d_lambda / 2) ** 2
    )
    return 2 * r * math.atan2(math.sqrt(a), math.sqrt(1 - a))


def _format_encounter_title(dt_utc: datetime) -> str:
    local_dt = dt_utc.astimezone(ZoneInfo(settings.timezone))
    months = [
        "ene", "feb", "mar", "abr", "may", "jun",
        "jul", "ago", "sep", "oct", "nov", "dic",
    ]
    return f"{local_dt.day} {months[local_dt.month - 1]} · {local_dt.strftime('%H:%M')}"


def _is_quiet_hour(dt_utc: datetime) -> bool:
    local_hour = dt_utc.astimezone(ZoneInfo(settings.timezone)).hour
    start = settings.quiet_hour_start
    end = settings.quiet_hour_end
    if start > end:
        return local_hour >= start or local_hour < end
    return start <= local_hour < end


def _get_state(conn, key: str, default: str = "") -> str:
    row = conn.execute("SELECT value FROM detector_state WHERE key = ?", (key,)).fetchone()
    return row["value"] if row is not None else default


def _set_state(conn, key: str, value: str) -> None:
    conn.execute(
        """
        INSERT INTO detector_state (key, value) VALUES (?, ?)
        ON CONFLICT(key) DO UPDATE SET value = excluded.value
        """,
        (key, value),
    )


def _parse_iso(ts: str) -> datetime:
    dt = datetime.fromisoformat(ts.replace("Z", "+00:00"))
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=timezone.utc)
    return dt.astimezone(timezone.utc)


def _ble_recent(conn, now: datetime) -> bool:
    cutoff = (now - timedelta(minutes=settings.ble_stale_minutes)).isoformat()
    row = conn.execute(
        """
        SELECT rssi, reported_at FROM proximity_pings
        WHERE reported_at >= ? AND rssi >= ?
        ORDER BY id DESC LIMIT 1
        """,
        (cutoff, settings.ble_min_rssi),
    ).fetchone()
    return row is not None


def _gps_evaluate(conn, now: datetime) -> SignalStatus:
    ping_a = conn.execute(
        "SELECT lat, lon, accuracy, timestamp FROM pings WHERE user_id = 'user_a' "
        "ORDER BY id DESC LIMIT 1"
    ).fetchone()
    ping_b = conn.execute(
        "SELECT lat, lon, accuracy, timestamp FROM pings WHERE user_id = 'user_b' "
        "ORDER BY id DESC LIMIT 1"
    ).fetchone()

    if ping_a is None or ping_b is None:
        return "unknown"

    try:
        dt_a = _parse_iso(ping_a["timestamp"])
        dt_b = _parse_iso(ping_b["timestamp"])
    except ValueError:
        return "unknown"

    stale_delta = timedelta(minutes=STALE_PING_MINUTES)
    if (now - dt_a > stale_delta) or (now - dt_b > stale_delta):
        return "unknown"

    acc_a = max(0.0, float(ping_a["accuracy"]))
    acc_b = max(0.0, float(ping_b["accuracy"]))
    if acc_a > MAX_ACCEPTABLE_ACCURACY_M or acc_b > MAX_ACCEPTABLE_ACCURACY_M:
        return "unknown"

    dist = haversine_meters(ping_a["lat"], ping_a["lon"], ping_b["lat"], ping_b["lon"])
    combined_acc = acc_a + acc_b

    if dist - combined_acc >= settings.separated_distance_meters:
        return "separated"

    is_together = (
        dist <= settings.together_distance_meters
        or (
            dist <= settings.together_distance_meters + 50.0
            and dist - combined_acc <= settings.together_distance_meters
        )
    )
    return "together" if is_together else "unknown"


def evaluate_signals(conn, now: datetime) -> SignalStatus:
    """Evalúa BLE reciente primero y, si no confirma, evalúa los pings GPS."""
    if _ble_recent(conn, now):
        return "together"
    return _gps_evaluate(conn, now)


def run_detection_cycle(
    db_path: Path,
    now_utc: datetime | None = None,
    send_push_fn: Callable[[list[str], int], int] = send_reunion_push,
) -> int | None:
    """
    Ejecuta un ciclo de detección de reencuentros.
    Devuelve el encounter_id creado si se disparó un reencuentro, o None.
    """
    now = (now_utc or datetime.now(timezone.utc)).astimezone(timezone.utc)
    retention_cutoff = (now - timedelta(hours=settings.ping_retention_hours)).isoformat()

    with get_conn(db_path) as conn:
        # 1. Purgar pings > 48h (GPS y BLE)
        conn.execute("DELETE FROM pings WHERE timestamp < ?", (retention_cutoff,))
        conn.execute("DELETE FROM proximity_pings WHERE reported_at < ?", (retention_cutoff,))

        signal = evaluate_signals(conn, now)

        if signal == "separated":
            _set_state(conn, "was_separated", "1")
            _set_state(conn, "together_since", "")
            return None

        if signal == "unknown":
            last_together_at = _get_state(conn, "last_together_at")
            if not last_together_at or (
                now - _parse_iso(last_together_at) >= timedelta(hours=settings.separated_hours)
            ):
                _set_state(conn, "was_separated", "1")
                _set_state(conn, "together_since", "")
            return None

        # signal == "together"
        _set_state(conn, "last_together_at", now.isoformat())

        was_separated = _get_state(conn, "was_separated", "1") == "1"
        if not was_separated:
            return None

        together_since_raw = _get_state(conn, "together_since")
        if not together_since_raw:
            _set_state(conn, "together_since", now.isoformat())
            return None

        together_since = _parse_iso(together_since_raw)
        if now - together_since < timedelta(minutes=settings.together_min_minutes):
            return None

        # Comprobar horario silencioso y cooldown
        if _is_quiet_hour(now):
            return None

        last_notified_raw = _get_state(conn, "last_notified_at")
        if last_notified_raw:
            last_notified = _parse_iso(last_notified_raw)
            if now - last_notified < timedelta(hours=settings.cooldown_hours):
                return None

        # Crear encuentro automático y enviar push
        title = _format_encounter_title(now)
        cur = conn.execute(
            "INSERT INTO encounters (title, kind, started_at, created_by) VALUES (?, 'auto', ?, 'system')",
            (title, now.isoformat()),
        )
        encounter_id = int(cur.lastrowid)

        _set_state(conn, "was_separated", "0")
        _set_state(conn, "together_since", "")
        _set_state(conn, "last_notified_at", now.isoformat())

        tokens = [
            row["fcm_token"]
            for row in conn.execute("SELECT fcm_token FROM device_tokens").fetchall()
            if row["fcm_token"]
        ]

    send_push_fn(tokens, encounter_id)
    return encounter_id
