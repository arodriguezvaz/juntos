"""Importa fotos de una exportación de Google Takeout al álbum de Juntos conservando la fecha real.

Detecta automáticamente el autor por el modelo de cámara EXIF: si contiene "pixel" -> user_a,
cualquier otro dispositivo (Galaxy, Xiaomi, o sin EXIF) -> user_b (configurable por CLI).

Uso:
    python scripts/import_takeout.py /ruta/a/Takeout/Google_Fotos/MiAlbum
    python scripts/import_takeout.py /ruta/a/takeout.zip
    python scripts/import_takeout.py /ruta/a/takeout.zip --author user_a
"""

from __future__ import annotations

import argparse
import hashlib
import json
import sys
import tempfile
import zipfile
from datetime import datetime, timedelta, timezone
from pathlib import Path

from PIL import Image

ROOT_DIR = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT_DIR))

from app.config import settings  # noqa: E402
from app.db import get_conn, init_db  # noqa: E402
from app.main import _format_encounter_title  # noqa: E402
from app.media import process_and_save_image  # noqa: E402

IMAGE_EXTENSIONS = {".jpg", ".jpeg", ".png", ".webp"}


def _parse_exif_datetime(img_path: Path) -> datetime | None:
    try:
        with Image.open(img_path) as img:
            exif = img.getexif()
            raw = exif.get(36867) or exif.get(306)  # DateTimeOriginal / DateTime
            if not raw:
                return None
            dt = datetime.strptime(str(raw).strip(), "%Y:%m:%d %H:%M:%S")
            return dt.replace(tzinfo=timezone.utc)
    except Exception:
        return None


def _detect_author_from_exif(
    img_path: Path,
    user_a_keyword: str = "pixel",
    default_author: str = "user_b",
) -> str:
    try:
        with Image.open(img_path) as img:
            exif = img.getexif()
            make = str(exif.get(271) or "")
            model = str(exif.get(272) or "")
            device_info = f"{make} {model}".lower()
            if user_a_keyword.lower() in device_info:
                return "user_a"
    except Exception:
        pass
    return default_author


def _find_takeout_json(img_path: Path) -> Path | None:
    candidates = [
        Path(f"{img_path}.json"),
        Path(f"{img_path}.supplemental-metadata.json"),
        img_path.with_suffix(".json"),
    ]
    for cand in candidates:
        if cand.is_file():
            return cand
    return None


def _extract_taken_datetime(img_path: Path) -> datetime:
    json_path = _find_takeout_json(img_path)
    if json_path is not None:
        try:
            data = json.loads(json_path.read_text(encoding="utf-8"))
            ts = (data.get("photoTakenTime") or {}).get("timestamp") or (
                data.get("creationTime") or {}
            ).get("timestamp")
            if ts is not None:
                return datetime.fromtimestamp(int(ts), tz=timezone.utc)
        except Exception:
            pass

    exif_dt = _parse_exif_datetime(img_path)
    if exif_dt is not None:
        return exif_dt

    return datetime.fromtimestamp(img_path.stat().st_mtime, tz=timezone.utc)


def import_directory(
    source_dir: Path,
    forced_author: str | None = None,
    user_a_device: str = "pixel",
    default_author: str = "user_b",
) -> int:
    init_db(settings.db_path)
    settings.media_dir.mkdir(parents=True, exist_ok=True)

    images = sorted(
        p for p in source_dir.rglob("*") if p.is_file() and p.suffix.lower() in IMAGE_EXTENSIONS
    )
    if not images:
        print(f"No se encontraron imágenes en {source_dir}")
        return 0

    counts = {"user_a": 0, "user_b": 0}
    with get_conn(settings.db_path) as conn:
        for img_path in images:
            author = forced_author or _detect_author_from_exif(
                img_path,
                user_a_keyword=user_a_device,
                default_author=default_author,
            )
            photo_dt = _extract_taken_datetime(img_path)

            try:
                raw_bytes = img_path.read_bytes()
                content_hash = hashlib.sha256(raw_bytes).hexdigest()
                if conn.execute(
                    "SELECT 1 FROM photos WHERE content_hash = ? LIMIT 1", (content_hash,)
                ).fetchone():
                    continue
                filename, thumb_filename, blur_data = process_and_save_image(raw_bytes, settings.media_dir)
            except Exception as exc:
                print(f"Omitida {img_path.name}: {exc}")
                continue

            target_encounter_id = None
            encounters = conn.execute(
                "SELECT id, started_at FROM encounters ORDER BY started_at DESC, id DESC"
            ).fetchall()
            for enc in encounters:
                enc_dt = datetime.fromisoformat(enc["started_at"])
                if enc_dt.tzinfo is None:
                    enc_dt = enc_dt.replace(tzinfo=timezone.utc)
                if abs(photo_dt - enc_dt) < timedelta(hours=12):
                    target_encounter_id = enc["id"]
                    break

            if target_encounter_id is None:
                cur = conn.execute(
                    "INSERT INTO encounters (title, kind, started_at, created_by) VALUES (?, 'manual', ?, ?)",
                    (_format_encounter_title(photo_dt), photo_dt.isoformat(), author),
                )
                target_encounter_id = cur.lastrowid

            conn.execute(
                """
                INSERT INTO photos (encounter_id, filename, thumb_filename, caption, author, created_at, blur_data, content_hash)
                VALUES (?, ?, ?, NULL, ?, ?, ?, ?)
                """,
                (target_encounter_id, filename, thumb_filename, author, photo_dt.isoformat(), blur_data, content_hash),
            )
            counts[author] = counts.get(author, 0) + 1

    total = counts["user_a"] + counts["user_b"]
    print(f"Importadas {total} fotos (user_a: {counts['user_a']}, user_b: {counts['user_b']}).")
    return total


def main() -> None:
    parser = argparse.ArgumentParser(description="Importar álbum de Google Takeout a Juntos")
    parser.add_argument("source", type=Path, help="Carpeta o archivo .zip de Google Takeout")
    parser.add_argument(
        "--author",
        choices=["user_a", "user_b"],
        default=None,
        help="Fuerza este autor para todas las fotos (si se omite, detecta por EXIF)",
    )
    parser.add_argument(
        "--user-a-device",
        default="pixel",
        help="Texto en Make/Model EXIF para identificar a user_a (por defecto: pixel)",
    )
    parser.add_argument(
        "--default-author",
        choices=["user_a", "user_b"],
        default="user_b",
        help="Autor por defecto cuando no coincide con --user-a-device (por defecto: user_b)",
    )
    args = parser.parse_args()

    if not args.source.exists():
        raise SystemExit(f"No existe la ruta: {args.source}")

    if args.source.is_file() and args.source.suffix.lower() == ".zip":
        with tempfile.TemporaryDirectory() as tmpdir:
            with zipfile.ZipFile(args.source, "r") as zf:
                zf.extractall(tmpdir)
            import_directory(
                Path(tmpdir),
                forced_author=args.author,
                user_a_device=args.user_a_device,
                default_author=args.default_author,
            )
    else:
        import_directory(
            args.source,
            forced_author=args.author,
            user_a_device=args.user_a_device,
            default_author=args.default_author,
        )


if __name__ == "__main__":
    main()
