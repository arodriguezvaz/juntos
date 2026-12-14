import asyncio
import hashlib
import hmac
import logging
import re
import time
import unicodedata
from collections import defaultdict
from contextlib import asynccontextmanager
from datetime import datetime, timedelta, timezone
from pathlib import Path
from zoneinfo import ZoneInfo

from fastapi import Depends, FastAPI, File, Form, HTTPException, Request, UploadFile, status
from fastapi.responses import FileResponse, JSONResponse
from pydantic import BaseModel, Field

from app.auth import User, get_current_user, get_user_name
from app.config import settings
from app.db import get_conn, get_or_create_ble_uuid, init_db
from app.detector import run_detection_cycle
from app.media import (
    delete_media_files,
    delete_single_media_file,
    process_and_save_avatar,
    process_and_save_image,
    process_and_save_video,
)
from app.notifications import flush_pending_notifications, queue_activity

logger = logging.getLogger(__name__)


async def _detector_loop() -> None:
    while True:
        try:
            await asyncio.to_thread(run_detection_cycle, settings.db_path)
        except Exception:
            logger.exception("Error en ciclo del detector de reencuentros")
        await asyncio.sleep(settings.detector_interval_seconds)


async def _notification_flush_loop() -> None:
    while True:
        try:
            await asyncio.to_thread(flush_pending_notifications, settings.db_path)
        except Exception:
            logger.exception("Error enviando notificaciones agrupadas")
        await asyncio.sleep(20)


@asynccontextmanager
async def lifespan(_: FastAPI):
    init_db(settings.db_path)
    settings.media_dir.mkdir(parents=True, exist_ok=True)
    task = asyncio.create_task(_detector_loop())
    notif_task = asyncio.create_task(_notification_flush_loop())
    try:
        yield
    finally:
        task.cancel()
        notif_task.cancel()
        for t in (task, notif_task):
            try:
                await t
            except asyncio.CancelledError:
                pass


app = FastAPI(title="Juntos API", version="0.1.0", lifespan=lifespan)


class PingRequest(BaseModel):
    lat: float
    lon: float
    accuracy: float
    timestamp: str


class ProximityPingRequest(BaseModel):
    rssi: int = Field(ge=-127, le=0)


class DeviceTokenRequest(BaseModel):
    fcm_token: str


class LoginRequest(BaseModel):
    name: str
    password: str


class ReactionRequest(BaseModel):
    emoji: str


class CommentRequest(BaseModel):
    text: str


def _normalize_name(text: str) -> str:
    decomposed = unicodedata.normalize("NFKD", text)
    without_marks = "".join(ch for ch in decomposed if not unicodedata.combining(ch))
    return without_marks.strip().lower()


def _get_avatar_map(conn) -> dict[str, str]:
    rows = conn.execute("SELECT user_id, avatar_filename FROM profiles").fetchall()
    return {
        row["user_id"]: f"/media/{row['avatar_filename']}"
        for row in rows
        if row["avatar_filename"]
    }


def _other_user_id(current_user_id: str) -> str:
    return "user_b" if current_user_id == "user_a" else "user_a"


def _now_iso() -> str:
    return datetime.now(timezone.utc).isoformat()


def _format_encounter_title(dt_utc: datetime) -> str:
    local_dt = dt_utc.astimezone(ZoneInfo(settings.timezone))
    months = [
        "ene", "feb", "mar", "abr", "may", "jun",
        "jul", "ago", "sep", "oct", "nov", "dic",
    ]
    return f"{local_dt.day} {months[local_dt.month - 1]} · {local_dt.strftime('%H:%M')}"


@app.get("/health")
def health():
    return {"status": "ok"}


@app.get("/info")
def server_info():
    users = (
        [
            {"id": "user_a", "name": settings.user_a_name},
            {"id": "user_b", "name": settings.user_b_name},
        ]
        if settings.public_user_names
        else []
    )
    return {
        "app": "juntos",
        "version": app.version,
        "users": users,
    }


_LOGIN_FAILURES: dict[str, list[float]] = defaultdict(list)
_LOGIN_WINDOW_SECONDS = 300.0
_LOGIN_MAX_ATTEMPTS = 10


def _check_login_rate_limit(client_ip: str) -> None:
    now = time.monotonic()
    recent = [t for t in _LOGIN_FAILURES[client_ip] if now - t < _LOGIN_WINDOW_SECONDS]
    _LOGIN_FAILURES[client_ip] = recent
    if len(recent) >= _LOGIN_MAX_ATTEMPTS:
        raise HTTPException(
            status_code=status.HTTP_429_TOO_MANY_REQUESTS,
            detail="Demasiados intentos. Espera unos minutos.",
        )


@app.post("/login")
def login(payload: LoginRequest, request: Request):
    client_ip = request.client.host if request.client else "unknown"
    _check_login_rate_limit(client_ip)

    target = _normalize_name(payload.name)
    if target == _normalize_name(settings.user_a_name) or target == "user_a":
        user_id, user_name, token = "user_a", settings.user_a_name, settings.user_a_token
        expected_password = settings.user_a_password or settings.app_password
    elif target == _normalize_name(settings.user_b_name) or target == "user_b":
        user_id, user_name, token = "user_b", settings.user_b_name, settings.user_b_token
        expected_password = settings.user_b_password or settings.app_password
    else:
        _LOGIN_FAILURES[client_ip].append(time.monotonic())
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Nombre o contraseña incorrectos",
        )

    if not expected_password:
        logger.warning(
            "Login de %s rechazado: no hay contraseña configurada (APP_PASSWORD o la individual)",
            user_id,
        )
        _LOGIN_FAILURES[client_ip].append(time.monotonic())
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Nombre o contraseña incorrectos",
        )

    if not hmac.compare_digest(
        payload.password.strip().encode("utf-8"),
        expected_password.strip().encode("utf-8"),
    ):
        _LOGIN_FAILURES[client_ip].append(time.monotonic())
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Nombre o contraseña incorrectos",
        )

    with get_conn(settings.db_path) as conn:
        avatars = _get_avatar_map(conn)
        ble_uuid = get_or_create_ble_uuid(conn, settings.ble_service_uuid)

    return {
        "token": token,
        "user_id": user_id,
        "name": user_name,
        "avatar_url": avatars.get(user_id),
        "ble_service_uuid": ble_uuid,
    }


@app.get("/me")
def me(current_user: User = Depends(get_current_user)):
    with get_conn(settings.db_path) as conn:
        avatars = _get_avatar_map(conn)
        ble_uuid = get_or_create_ble_uuid(conn, settings.ble_service_uuid)
    return {
        "user_id": current_user.id,
        "name": current_user.name,
        "avatar_url": avatars.get(current_user.id),
        "ble_service_uuid": ble_uuid,
    }


@app.post("/profile/avatar")
async def upload_avatar(
    file: UploadFile = File(...),
    current_user: User = Depends(get_current_user),
):
    raw_bytes = await file.read()
    if not raw_bytes:
        raise HTTPException(status_code=400, detail="Archivo vacío")

    try:
        filename = await asyncio.to_thread(
            process_and_save_avatar, raw_bytes, settings.media_dir, current_user.id
        )
    except Exception as exc:
        raise HTTPException(status_code=400, detail="Imagen no válida") from exc

    old_filename = None
    with get_conn(settings.db_path) as conn:
        prev = conn.execute(
            "SELECT avatar_filename FROM profiles WHERE user_id = ?",
            (current_user.id,),
        ).fetchone()
        if prev is not None:
            old_filename = prev["avatar_filename"]

        conn.execute(
            """
            INSERT INTO profiles (user_id, avatar_filename, updated_at)
            VALUES (?, ?, ?)
            ON CONFLICT(user_id) DO UPDATE SET
                avatar_filename = excluded.avatar_filename,
                updated_at = excluded.updated_at
            """,
            (current_user.id, filename, _now_iso()),
        )

    if old_filename and old_filename != filename:
        delete_single_media_file(settings.media_dir, old_filename)

    return {"avatar_url": f"/media/{filename}"}


@app.post("/ping")
def post_ping(payload: PingRequest, current_user: User = Depends(get_current_user)):
    try:
        dt = datetime.fromisoformat(payload.timestamp.replace("Z", "+00:00"))
    except ValueError as exc:
        raise HTTPException(status_code=400, detail="Timestamp inválido") from exc

    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=timezone.utc)
    dt_utc = dt.astimezone(timezone.utc)

    now_utc = datetime.now(timezone.utc)
    if dt_utc - now_utc > timedelta(minutes=5):
        raise HTTPException(status_code=400, detail="Timestamp futuro no permitido")

    with get_conn(settings.db_path) as conn:
        conn.execute(
            "INSERT INTO pings (user_id, lat, lon, accuracy, timestamp) VALUES (?, ?, ?, ?, ?)",
            (current_user.id, payload.lat, payload.lon, payload.accuracy, dt_utc.isoformat()),
        )
    return {"status": "ok"}


@app.post("/proximity")
def post_proximity(payload: ProximityPingRequest, current_user: User = Depends(get_current_user)):
    now_utc = datetime.now(timezone.utc)
    with get_conn(settings.db_path) as conn:
        last = conn.execute(
            "SELECT reported_at FROM proximity_pings WHERE reporter_user_id = ? ORDER BY id DESC LIMIT 1",
            (current_user.id,),
        ).fetchone()
        if last is not None:
            last_dt = datetime.fromisoformat(last["reported_at"])
            if last_dt.tzinfo is None:
                last_dt = last_dt.replace(tzinfo=timezone.utc)
            if now_utc - last_dt < timedelta(seconds=settings.proximity_min_interval_seconds):
                raise HTTPException(status_code=429, detail="Demasiados pings de proximidad")

        conn.execute(
            "INSERT INTO proximity_pings (reporter_user_id, rssi, reported_at) VALUES (?, ?, ?)",
            (current_user.id, payload.rssi, now_utc.isoformat()),
        )
    return {"status": "ok"}


@app.post("/device-token")
def post_device_token(payload: DeviceTokenRequest, current_user: User = Depends(get_current_user)):
    with get_conn(settings.db_path) as conn:
        conn.execute(
            """
            INSERT INTO device_tokens (user_id, fcm_token, updated_at)
            VALUES (?, ?, ?)
            ON CONFLICT(user_id) DO UPDATE SET
                fcm_token = excluded.fcm_token,
                updated_at = excluded.updated_at
            """,
            (current_user.id, payload.fcm_token, _now_iso()),
        )
    return {"status": "ok"}


@app.post("/encounters/manual")
def create_manual_encounter(current_user: User = Depends(get_current_user)):
    now = datetime.now(timezone.utc)
    title = _format_encounter_title(now)
    with get_conn(settings.db_path) as conn:
        cur = conn.execute(
            "INSERT INTO encounters (title, kind, started_at, created_by) VALUES (?, 'manual', ?, ?)",
            (title, now.isoformat(), current_user.id),
        )
        encounter_id = cur.lastrowid
    return {"encounter_id": encounter_id, "title": title}


@app.get("/album")
def get_album(current_user: User = Depends(get_current_user)):
    with get_conn(settings.db_path) as conn:
        avatars = _get_avatar_map(conn)
        encounters = conn.execute(
            "SELECT id, title, kind, started_at, created_by FROM encounters ORDER BY started_at DESC, id DESC"
        ).fetchall()
        photos = conn.execute(
            "SELECT id, encounter_id, filename, thumb_filename, caption, author, created_at, "
            "blur_data, media_type, duration_ms, lat, lon "
            "FROM photos ORDER BY created_at DESC, id DESC"
        ).fetchall()
        reaction_rows = conn.execute(
            "SELECT photo_id, user_id, emoji FROM photo_reactions ORDER BY id ASC"
        ).fetchall()
        comment_rows = conn.execute(
            "SELECT id, photo_id, user_id, text, created_at FROM photo_comments ORDER BY id ASC"
        ).fetchall()

    reactions_by_photo: dict[int, dict[str, dict]] = {}
    for r in reaction_rows:
        per_photo = reactions_by_photo.setdefault(r["photo_id"], {})
        entry = per_photo.setdefault(r["emoji"], {"emoji": r["emoji"], "count": 0, "mine": False})
        entry["count"] += 1
        if r["user_id"] == current_user.id:
            entry["mine"] = True

    comments_by_photo: dict[int, list[dict]] = {}
    for c in comment_rows:
        comments_by_photo.setdefault(c["photo_id"], []).append(
            {
                "id": c["id"],
                "author": c["user_id"],
                "author_name": get_user_name(c["user_id"]),
                "text": c["text"],
                "is_mine": c["user_id"] == current_user.id,
                "created_at": c["created_at"],
            }
        )

    photos_by_encounter: dict[int, list[dict]] = {}
    for p in photos:
        photos_by_encounter.setdefault(p["encounter_id"], []).append(
            {
                "id": p["id"],
                "thumb_url": f"/media/{p['thumb_filename']}",
                "full_url": f"/media/{p['filename']}",
                "blur_data": p["blur_data"],
                "media_type": p["media_type"],
                "duration_ms": p["duration_ms"],
                "lat": p["lat"],
                "lon": p["lon"],
                "caption": p["caption"],
                "author": p["author"],
                "author_name": get_user_name(p["author"]),
                "author_avatar_url": avatars.get(p["author"]),
                "is_mine": p["author"] == current_user.id,
                "created_at": p["created_at"],
                "reactions": list(reactions_by_photo.get(p["id"], {}).values()),
                "comments": comments_by_photo.get(p["id"], []),
            }
        )

    result = []
    for e in encounters:
        enc_photos = photos_by_encounter.get(e["id"], [])
        if not enc_photos:
            continue
        result.append(
            {
                "id": e["id"],
                "title": e["title"],
                "kind": e["kind"],
                "started_at": e["started_at"],
                "photos": enc_photos,
            }
        )
    return {"encounters": result}


@app.get("/activity")
def get_activity(
    limit: int = 50,
    current_user: User = Depends(get_current_user),
):
    safe_limit = max(1, min(limit, 100))
    other = _other_user_id(current_user.id)
    other_name = get_user_name(other)

    with get_conn(settings.db_path) as conn:
        rows = conn.execute(
            """
            SELECT * FROM (
                SELECT
                    'reaction' AS type,
                    r.id AS item_id,
                    r.photo_id AS photo_id,
                    p.thumb_filename AS thumb_filename,
                    p.blur_data AS blur_data,
                    p.media_type AS media_type,
                    r.emoji AS emoji,
                    NULL AS text,
                    NULL AS comment_id,
                    r.created_at AS created_at
                FROM photo_reactions r
                JOIN photos p ON p.id = r.photo_id
                WHERE r.user_id = ?

                UNION ALL

                SELECT
                    'comment' AS type,
                    c.id AS item_id,
                    c.photo_id AS photo_id,
                    p.thumb_filename AS thumb_filename,
                    p.blur_data AS blur_data,
                    p.media_type AS media_type,
                    NULL AS emoji,
                    c.text AS text,
                    c.id AS comment_id,
                    c.created_at AS created_at
                FROM photo_comments c
                JOIN photos p ON p.id = c.photo_id
                WHERE c.user_id = ?

                UNION ALL

                SELECT
                    'photo' AS type,
                    p.id AS item_id,
                    p.id AS photo_id,
                    p.thumb_filename AS thumb_filename,
                    p.blur_data AS blur_data,
                    p.media_type AS media_type,
                    NULL AS emoji,
                    NULL AS text,
                    NULL AS comment_id,
                    p.created_at AS created_at
                FROM photos p
                WHERE p.author = ?
            )
            ORDER BY created_at DESC
            LIMIT ?
            """,
            (other, other, other, safe_limit),
        ).fetchall()

    items = []
    for row in rows:
        raw_text = row["text"]
        if raw_text is not None and len(raw_text) > 120:
            raw_text = raw_text[:119] + "…"
        items.append(
            {
                "id": f"{row['type']}-{row['item_id']}",
                "type": row["type"],
                "actor": other,
                "actor_name": other_name,
                "photo_id": row["photo_id"],
                "thumb_url": f"/media/{row['thumb_filename']}",
                "blur_data": row["blur_data"],
                "media_type": row["media_type"],
                "emoji": row["emoji"],
                "text": raw_text,
                "comment_id": row["comment_id"],
                "created_at": row["created_at"],
            }
        )
    return items


def _parse_taken_at(taken_at: str | None) -> datetime:
    if taken_at and taken_at.strip():
        try:
            dt = datetime.fromisoformat(taken_at.strip().replace("Z", "+00:00"))
            if dt.tzinfo is None:
                dt = dt.replace(tzinfo=timezone.utc)
            return dt.astimezone(timezone.utc)
        except ValueError:
            pass
    return datetime.now(timezone.utc)


def _is_video_upload(file: UploadFile) -> bool:
    ctype = (file.content_type or "").lower()
    if ctype.startswith("video/"):
        return True
    suffix = Path(file.filename or "").suffix.lower()
    return suffix in {".mp4", ".mov", ".webm", ".mkv"}


def _coords_match(lat_a: float | None, lon_a: float | None, lat_b: float | None, lon_b: float | None) -> bool:
    if lat_a is None and lon_a is None and lat_b is None and lon_b is None:
        return True
    if lat_a is None or lon_a is None or lat_b is None or lon_b is None:
        return False
    return round(lat_a, 5) == round(lat_b, 5) and round(lon_a, 5) == round(lon_b, 5)


def _photo_row_to_response(row, current_user_id: str, duplicate: bool = False) -> dict:
    return {
        "id": row["id"],
        "encounter_id": row["encounter_id"],
        "thumb_url": f"/media/{row['thumb_filename']}",
        "full_url": f"/media/{row['filename']}",
        "blur_data": row["blur_data"],
        "media_type": row["media_type"],
        "duration_ms": row["duration_ms"],
        "lat": row["lat"],
        "lon": row["lon"],
        "caption": row["caption"],
        "author": row["author"],
        "author_name": get_user_name(row["author"]),
        "is_mine": row["author"] == current_user_id,
        "created_at": row["created_at"],
        "duplicate": duplicate,
    }


def _find_duplicate_photo(
    conn,
    content_hash: str,
    media_type: str,
    has_taken_at: bool,
    photo_dt: datetime,
    lat: float | None,
    lon: float | None,
):
    row = conn.execute(
        "SELECT * FROM photos WHERE content_hash = ? LIMIT 1",
        (content_hash,),
    ).fetchone()
    if row is not None:
        return row

    if not has_taken_at:
        return None

    target_sec = photo_dt.astimezone(timezone.utc).strftime("%Y-%m-%dT%H:%M:%S")
    candidates = conn.execute(
        "SELECT * FROM photos WHERE media_type = ? AND substr(created_at, 1, 19) = ?",
        (media_type, target_sec),
    ).fetchall()
    for cand in candidates:
        if _coords_match(cand["lat"], cand["lon"], lat, lon):
            return cand
    return None


@app.post("/photos", status_code=status.HTTP_201_CREATED)
async def upload_photo(
    file: UploadFile = File(...),
    encounter_id: int | None = Form(default=None),
    caption: str | None = Form(default=None),
    taken_at: str | None = Form(default=None),
    lat: float | None = Form(default=None),
    lon: float | None = Form(default=None),
    source_hash: str | None = Form(default=None),
    current_user: User = Depends(get_current_user),
):
    raw_bytes = await file.read()
    if not raw_bytes:
        raise HTTPException(status_code=400, detail="Archivo vacío")

    clean_hash = source_hash.strip().lower() if source_hash else ""
    content_hash = (
        clean_hash
        if re.fullmatch(r"[0-9a-f]{64}", clean_hash)
        else hashlib.sha256(raw_bytes).hexdigest()
    )
    has_taken_at = bool(taken_at and taken_at.strip())
    photo_dt = _parse_taken_at(taken_at)
    is_video = _is_video_upload(file)
    media_type = "video" if is_video else "photo"

    with get_conn(settings.db_path) as conn:
        dup_row = _find_duplicate_photo(
            conn, content_hash, media_type, has_taken_at, photo_dt, lat, lon
        )
        if dup_row is not None:
            return JSONResponse(
                status_code=status.HTTP_200_OK,
                content=_photo_row_to_response(dup_row, current_user.id, duplicate=True),
            )

    if is_video:
        max_bytes = settings.max_video_mb * 1024 * 1024
        if len(raw_bytes) > max_bytes:
            raise HTTPException(
                status_code=413,
                detail=f"El vídeo supera el límite de {settings.max_video_mb} MB",
            )
        try:
            filename, thumb_filename, blur_data, duration_ms = await asyncio.to_thread(
                process_and_save_video,
                raw_bytes,
                settings.media_dir,
                settings.max_video_seconds,
            )
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc
        except Exception as exc:
            raise HTTPException(status_code=400, detail="Vídeo no válido") from exc
    else:
        try:
            filename, thumb_filename, blur_data = await asyncio.to_thread(
                process_and_save_image, raw_bytes, settings.media_dir
            )
        except Exception as exc:
            raise HTTPException(status_code=400, detail="Imagen no válida") from exc
        duration_ms = None

    clean_caption = caption.strip() if caption and caption.strip() else None

    with get_conn(settings.db_path) as conn:
        target_encounter_id = encounter_id
        if target_encounter_id is not None:
            row = conn.execute("SELECT id FROM encounters WHERE id = ?", (target_encounter_id,)).fetchone()
            if row is None:
                delete_media_files(settings.media_dir, filename, thumb_filename)
                raise HTTPException(status_code=404, detail="Encuentro no encontrado")
        else:
            all_encounters = conn.execute(
                "SELECT id, started_at FROM encounters ORDER BY started_at DESC, id DESC"
            ).fetchall()
            for enc in all_encounters:
                enc_dt = datetime.fromisoformat(enc["started_at"])
                if enc_dt.tzinfo is None:
                    enc_dt = enc_dt.replace(tzinfo=timezone.utc)
                if abs(photo_dt - enc_dt) < timedelta(hours=12):
                    target_encounter_id = enc["id"]
                    break

            if target_encounter_id is None:
                cur = conn.execute(
                    "INSERT INTO encounters (title, kind, started_at, created_by) VALUES (?, 'manual', ?, ?)",
                    (_format_encounter_title(photo_dt), photo_dt.isoformat(), current_user.id),
                )
                target_encounter_id = cur.lastrowid

        cur = conn.execute(
            """
            INSERT INTO photos (
                encounter_id, filename, thumb_filename, caption, author,
                created_at, blur_data, media_type, duration_ms, lat, lon, content_hash
            )
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (
                target_encounter_id,
                filename,
                thumb_filename,
                clean_caption,
                current_user.id,
                photo_dt.isoformat(),
                blur_data,
                media_type,
                duration_ms,
                lat,
                lon,
                content_hash,
            ),
        )
        photo_id = cur.lastrowid
        queue_activity(conn, _other_user_id(current_user.id), "photo")

    return {
        "id": photo_id,
        "encounter_id": target_encounter_id,
        "thumb_url": f"/media/{thumb_filename}",
        "full_url": f"/media/{filename}",
        "blur_data": blur_data,
        "media_type": media_type,
        "duration_ms": duration_ms,
        "lat": lat,
        "lon": lon,
        "caption": clean_caption,
        "author": current_user.id,
        "author_name": current_user.name,
        "is_mine": True,
        "created_at": photo_dt.isoformat(),
        "duplicate": False,
    }


@app.get("/media/{filename}")
def get_media(filename: str, _: User = Depends(get_current_user)):
    if "/" in filename or "\\" in filename or ".." in filename or Path(filename).name != filename:
        raise HTTPException(status_code=400, detail="Nombre de archivo inválido")
    file_path = settings.media_dir / filename
    if not file_path.exists() or not file_path.is_file():
        raise HTTPException(status_code=404, detail="Archivo no encontrado")
    return FileResponse(
        file_path,
        media_type="video/mp4" if filename.endswith(".mp4") else "image/jpeg",
        headers={"Cache-Control": "private, max-age=31536000, immutable"},
    )


class CaptionUpdateRequest(BaseModel):
    caption: str | None = None


@app.patch("/photos/{photo_id}")
def update_photo_caption(
    photo_id: int,
    payload: CaptionUpdateRequest,
    current_user: User = Depends(get_current_user),
):
    clean_caption = payload.caption.strip() if payload.caption and payload.caption.strip() else None
    if clean_caption is not None and len(clean_caption) > 300:
        raise HTTPException(status_code=400, detail="Pie de foto demasiado largo (máx. 300)")

    with get_conn(settings.db_path) as conn:
        photo = conn.execute(
            "SELECT id, author FROM photos WHERE id = ?",
            (photo_id,),
        ).fetchone()
        if photo is None:
            raise HTTPException(status_code=404, detail="Foto no encontrada")
        if photo["author"] != current_user.id:
            raise HTTPException(status_code=403, detail="Solo puedes editar tus propias fotos")
        conn.execute(
            "UPDATE photos SET caption = ? WHERE id = ?",
            (clean_caption, photo_id),
        )

    return {"id": photo_id, "caption": clean_caption}


@app.delete("/photos/{photo_id}")
def delete_photo(photo_id: int, current_user: User = Depends(get_current_user)):
    with get_conn(settings.db_path) as conn:
        photo = conn.execute(
            "SELECT id, encounter_id, filename, thumb_filename, author FROM photos WHERE id = ?",
            (photo_id,),
        ).fetchone()
        if photo is None:
            raise HTTPException(status_code=404, detail="Foto no encontrada")
        if photo["author"] != current_user.id:
            raise HTTPException(status_code=403, detail="Solo puedes borrar tus propias fotos")

        conn.execute("DELETE FROM photos WHERE id = ?", (photo_id,))
        remaining = conn.execute(
            "SELECT COUNT(*) AS cnt FROM photos WHERE encounter_id = ?",
            (photo["encounter_id"],),
        ).fetchone()["cnt"]
        if remaining == 0:
            conn.execute("DELETE FROM encounters WHERE id = ?", (photo["encounter_id"],))

    delete_media_files(settings.media_dir, photo["filename"], photo["thumb_filename"])
    return {"status": "deleted"}


@app.post("/photos/{photo_id}/reactions")
def toggle_reaction(
    photo_id: int,
    payload: ReactionRequest,
    current_user: User = Depends(get_current_user),
):
    emoji = payload.emoji.strip()
    if not emoji or len(emoji) > 16:
        raise HTTPException(status_code=400, detail="Emoji inválido")

    with get_conn(settings.db_path) as conn:
        photo = conn.execute("SELECT id FROM photos WHERE id = ?", (photo_id,)).fetchone()
        if photo is None:
            raise HTTPException(status_code=404, detail="Foto no encontrada")

        existing = conn.execute(
            "SELECT id FROM photo_reactions WHERE photo_id = ? AND user_id = ? AND emoji = ?",
            (photo_id, current_user.id, emoji),
        ).fetchone()
        if existing is not None:
            conn.execute("DELETE FROM photo_reactions WHERE id = ?", (existing["id"],))
            return {"status": "removed"}

        cur = conn.execute(
            "INSERT OR IGNORE INTO photo_reactions (photo_id, user_id, emoji, created_at) VALUES (?, ?, ?, ?)",
            (photo_id, current_user.id, emoji, _now_iso()),
        )
        if cur.rowcount > 0:
            queue_activity(conn, _other_user_id(current_user.id), "reaction")
    return {"status": "added"}


@app.post("/photos/{photo_id}/comments", status_code=status.HTTP_201_CREATED)
def add_comment(
    photo_id: int,
    payload: CommentRequest,
    current_user: User = Depends(get_current_user),
):
    text = payload.text.strip()
    if not text:
        raise HTTPException(status_code=400, detail="Comentario vacío")
    if len(text) > 300:
        raise HTTPException(status_code=400, detail="Comentario demasiado largo (máx. 300)")

    now = _now_iso()
    with get_conn(settings.db_path) as conn:
        photo = conn.execute("SELECT id FROM photos WHERE id = ?", (photo_id,)).fetchone()
        if photo is None:
            raise HTTPException(status_code=404, detail="Foto no encontrada")

        cur = conn.execute(
            "INSERT INTO photo_comments (photo_id, user_id, text, created_at) VALUES (?, ?, ?, ?)",
            (photo_id, current_user.id, text, now),
        )
        comment_id = cur.lastrowid
        queue_activity(conn, _other_user_id(current_user.id), "comment")

    return {
        "id": comment_id,
        "author": current_user.id,
        "author_name": current_user.name,
        "text": text,
        "is_mine": True,
        "created_at": now,
    }


@app.delete("/comments/{comment_id}")
def delete_comment(comment_id: int, current_user: User = Depends(get_current_user)):
    with get_conn(settings.db_path) as conn:
        comment = conn.execute(
            "SELECT id, user_id FROM photo_comments WHERE id = ?",
            (comment_id,),
        ).fetchone()
        if comment is None:
            raise HTTPException(status_code=404, detail="Comentario no encontrado")
        if comment["user_id"] != current_user.id:
            raise HTTPException(status_code=403, detail="Solo puedes borrar tus propios comentarios")
        conn.execute("DELETE FROM photo_comments WHERE id = ?", (comment_id,))
    return {"status": "deleted"}
