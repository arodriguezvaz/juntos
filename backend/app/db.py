import logging
import sqlite3
import uuid
from contextlib import contextmanager
from pathlib import Path

logger = logging.getLogger(__name__)

BLE_UUID_STATE_KEY = "ble_service_uuid"


def init_db(db_path: Path) -> None:
    db_path.parent.mkdir(parents=True, exist_ok=True)
    with sqlite3.connect(db_path) as conn:
        conn.execute("PRAGMA journal_mode = WAL")
        conn.execute("PRAGMA busy_timeout = 5000")
        conn.execute("PRAGMA foreign_keys = ON")
        conn.executescript(
            """
            CREATE TABLE IF NOT EXISTS encounters (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                title TEXT NOT NULL,
                kind TEXT NOT NULL DEFAULT 'manual',
                started_at TEXT NOT NULL,
                created_by TEXT NOT NULL
            );

            CREATE TABLE IF NOT EXISTS photos (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                encounter_id INTEGER NOT NULL,
                filename TEXT NOT NULL,
                thumb_filename TEXT NOT NULL,
                caption TEXT,
                author TEXT NOT NULL,
                created_at TEXT NOT NULL,
                blur_data TEXT,
                media_type TEXT NOT NULL DEFAULT 'photo',
                duration_ms INTEGER,
                lat REAL,
                lon REAL,
                FOREIGN KEY (encounter_id) REFERENCES encounters(id) ON DELETE CASCADE
            );

            CREATE TABLE IF NOT EXISTS pings (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                user_id TEXT NOT NULL,
                lat REAL NOT NULL,
                lon REAL NOT NULL,
                accuracy REAL NOT NULL,
                timestamp TEXT NOT NULL
            );

            CREATE TABLE IF NOT EXISTS proximity_pings (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                reporter_user_id TEXT NOT NULL,
                rssi INTEGER NOT NULL,
                reported_at TEXT NOT NULL
            );

            CREATE TABLE IF NOT EXISTS device_tokens (
                user_id TEXT PRIMARY KEY,
                fcm_token TEXT NOT NULL,
                updated_at TEXT NOT NULL
            );

            CREATE TABLE IF NOT EXISTS detector_state (
                key TEXT PRIMARY KEY,
                value TEXT NOT NULL
            );

            CREATE TABLE IF NOT EXISTS profiles (
                user_id TEXT PRIMARY KEY,
                avatar_filename TEXT,
                updated_at TEXT NOT NULL
            );

            CREATE TABLE IF NOT EXISTS photo_reactions (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                photo_id INTEGER NOT NULL,
                user_id TEXT NOT NULL,
                emoji TEXT NOT NULL,
                created_at TEXT NOT NULL,
                UNIQUE(photo_id, user_id, emoji),
                FOREIGN KEY (photo_id) REFERENCES photos(id) ON DELETE CASCADE
            );

            CREATE TABLE IF NOT EXISTS photo_comments (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                photo_id INTEGER NOT NULL,
                user_id TEXT NOT NULL,
                text TEXT NOT NULL,
                created_at TEXT NOT NULL,
                FOREIGN KEY (photo_id) REFERENCES photos(id) ON DELETE CASCADE
            );

            CREATE TABLE IF NOT EXISTS pending_notifications (
                recipient TEXT NOT NULL,
                kind TEXT NOT NULL,
                count INTEGER NOT NULL,
                first_at TEXT NOT NULL,
                last_at TEXT NOT NULL,
                PRIMARY KEY (recipient, kind)
            );
            """
        )
        cols = {row[1] for row in conn.execute("PRAGMA table_info(photos)").fetchall()}
        if "blur_data" not in cols:
            conn.execute("ALTER TABLE photos ADD COLUMN blur_data TEXT")
        if "media_type" not in cols:
            conn.execute("ALTER TABLE photos ADD COLUMN media_type TEXT NOT NULL DEFAULT 'photo'")
        if "duration_ms" not in cols:
            conn.execute("ALTER TABLE photos ADD COLUMN duration_ms INTEGER")
        if "lat" not in cols:
            conn.execute("ALTER TABLE photos ADD COLUMN lat REAL")
        if "lon" not in cols:
            conn.execute("ALTER TABLE photos ADD COLUMN lon REAL")
        if "content_hash" not in cols:
            conn.execute("ALTER TABLE photos ADD COLUMN content_hash TEXT")
        conn.execute("CREATE INDEX IF NOT EXISTS idx_photos_content_hash ON photos(content_hash)")


@contextmanager
def get_conn(db_path: Path):
    conn = sqlite3.connect(db_path)
    conn.row_factory = sqlite3.Row
    conn.execute("PRAGMA busy_timeout = 5000")
    conn.execute("PRAGMA foreign_keys = ON")
    try:
        yield conn
        conn.commit()
    finally:
        conn.close()


def _parse_uuid(value: str) -> str | None:
    try:
        return str(uuid.UUID(value.strip()))
    except (AttributeError, TypeError, ValueError):
        return None


def get_or_create_ble_uuid(conn, configured_uuid: str = "") -> str:
    """UUID del servicio BLE de esta pareja: configurado, persistido o generado."""
    configured = (configured_uuid or "").strip()
    if configured:
        parsed = _parse_uuid(configured)
        if parsed is not None:
            return parsed
        logger.warning(
            "BLE_SERVICE_UUID no es un UUID válido (%r); se usará el persistido en la base de datos",
            configured_uuid,
        )

    row = conn.execute(
        "SELECT value FROM detector_state WHERE key = ?",
        (BLE_UUID_STATE_KEY,),
    ).fetchone()
    if row is not None:
        stored = _parse_uuid(row[0] or "")
        if stored is not None:
            return stored

    generated = str(uuid.uuid4())
    conn.execute(
        """
        INSERT INTO detector_state (key, value) VALUES (?, ?)
        ON CONFLICT(key) DO UPDATE SET value = excluded.value
        """,
        (BLE_UUID_STATE_KEY, generated),
    )
    return generated
