import base64
import io
import subprocess
import tempfile
import uuid
from pathlib import Path
from PIL import Image, ImageOps


def generate_blur_data(img: Image.Image) -> str:
    """Genera una micro-miniatura JPEG de 16x16 codificada en base64 (LQIP)."""
    blur_img = img.copy()
    blur_img.thumbnail((16, 16), Image.Resampling.BILINEAR)
    buf = io.BytesIO()
    blur_img.save(buf, format="JPEG", quality=40, optimize=True)
    return base64.b64encode(buf.getvalue()).decode("ascii")


def process_and_save_image(file_bytes: bytes, media_dir: Path) -> tuple[str, str, str]:
    """Redimensiona, elimina EXIF/GPS y guarda imagen principal, miniatura y LQIP."""
    media_dir.mkdir(parents=True, exist_ok=True)
    image_id = uuid.uuid4().hex
    filename = f"{image_id}.jpg"
    thumb_filename = f"thumb_{image_id}.jpg"

    with Image.open(io.BytesIO(file_bytes)) as img:
        img = ImageOps.exif_transpose(img)
        if img.mode != "RGB":
            img = img.convert("RGB")

        full_img = img.copy()
        full_img.thumbnail((2000, 2000), Image.Resampling.LANCZOS)
        # Guardar sin exif ni info extra para eliminar datos GPS/cámara
        full_img.save(media_dir / filename, format="JPEG", quality=85, optimize=True)

        thumb_img = img.copy()
        thumb_img.thumbnail((600, 600), Image.Resampling.LANCZOS)
        thumb_img.save(media_dir / thumb_filename, format="JPEG", quality=82, optimize=True)

        blur_data = generate_blur_data(thumb_img)

    return filename, thumb_filename, blur_data


def process_and_save_video(
    file_bytes: bytes,
    media_dir: Path,
    max_seconds: int = 30,
) -> tuple[str, str, str, int]:
    """Valida duración, comprime a MP4 720p sin metadatos y extrae miniatura + LQIP."""
    media_dir.mkdir(parents=True, exist_ok=True)
    video_id = uuid.uuid4().hex
    filename = f"{video_id}.mp4"
    thumb_filename = f"thumb_{video_id}.jpg"

    with tempfile.TemporaryDirectory() as tmpdir:
        tmp_path = Path(tmpdir)
        in_path = tmp_path / "input"
        in_path.write_bytes(file_bytes)

        probe = subprocess.run(
            [
                "ffprobe",
                "-v", "error",
                "-show_entries", "format=duration",
                "-of", "default=noprint_wrappers=1:nokey=1",
                str(in_path),
            ],
            capture_output=True,
            text=True,
            check=False,
        )
        if probe.returncode != 0 or not probe.stdout.strip():
            raise ValueError("Vídeo no válido")
        duration_sec = float(probe.stdout.strip())
        duration_ms = max(0, int(round(duration_sec * 1000)))
        if duration_sec > max_seconds + 1.5:
            raise ValueError(f"El vídeo supera el límite de {max_seconds} segundos")

        out_path = media_dir / filename
        transcode = subprocess.run(
            [
                "ffmpeg", "-y",
                "-i", str(in_path),
                "-vf", "scale='min(1280,iw)':'min(720,ih)':force_original_aspect_ratio=decrease:force_divisible_by=2",
                "-c:v", "libx264",
                "-preset", "veryfast",
                "-crf", "26",
                "-pix_fmt", "yuv420p",
                "-c:a", "aac",
                "-b:a", "96k",
                "-movflags", "+faststart",
                "-map_metadata", "-1",
                str(out_path),
            ],
            capture_output=True,
            text=True,
            check=False,
        )
        if transcode.returncode != 0 or not out_path.exists():
            raise ValueError("No se pudo procesar el vídeo")

        frame_path = tmp_path / "frame.jpg"
        subprocess.run(
            [
                "ffmpeg", "-y",
                "-i", str(out_path),
                "-ss", "00:00:00.200",
                "-frames:v", "1",
                str(frame_path),
            ],
            capture_output=True,
            check=False,
        )
        if not frame_path.exists():
            subprocess.run(
                [
                    "ffmpeg", "-y",
                    "-i", str(out_path),
                    "-frames:v", "1",
                    str(frame_path),
                ],
                capture_output=True,
                check=False,
            )
        if not frame_path.exists():
            out_path.unlink(missing_ok=True)
            raise ValueError("No se pudo extraer miniatura del vídeo")

        with Image.open(frame_path) as img:
            if img.mode != "RGB":
                img = img.convert("RGB")
            thumb_img = img.copy()
            thumb_img.thumbnail((600, 600), Image.Resampling.LANCZOS)
            thumb_img.save(media_dir / thumb_filename, format="JPEG", quality=82, optimize=True)
            blur_data = generate_blur_data(thumb_img)

    return filename, thumb_filename, blur_data, duration_ms


def process_and_save_avatar(file_bytes: bytes, media_dir: Path, user_id: str) -> str:
    """Recorta en cuadrado 256x256, elimina EXIF/GPS y guarda el avatar."""
    media_dir.mkdir(parents=True, exist_ok=True)
    filename = f"avatar_{user_id}_{uuid.uuid4().hex}.jpg"

    with Image.open(io.BytesIO(file_bytes)) as img:
        img = ImageOps.exif_transpose(img)
        if img.mode != "RGB":
            img = img.convert("RGB")
        avatar_img = ImageOps.fit(img, (256, 256), method=Image.Resampling.LANCZOS)
        avatar_img.save(media_dir / filename, format="JPEG", quality=85, optimize=True)

    return filename


def delete_single_media_file(media_dir: Path, filename: str | None) -> None:
    if not filename:
        return
    path = media_dir / filename
    if path.exists() and path.is_file():
        path.unlink()


def delete_media_files(media_dir: Path, filename: str, thumb_filename: str) -> None:
    for name in (filename, thumb_filename):
        delete_single_media_file(media_dir, name)
