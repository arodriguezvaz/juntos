import io
import uuid
from pathlib import Path

import pytest
from fastapi.testclient import TestClient
from PIL import Image

from app.config import settings
from app.main import app

TEST_PASSWORD = "test_password_123"


@pytest.fixture()
def client(tmp_path: Path):
    settings.data_dir = tmp_path
    settings.user_a_token = "token_a"
    settings.user_a_name = "Lucía"
    settings.user_b_token = "token_b"
    settings.user_b_name = "Mateo"
    settings.app_password = TEST_PASSWORD
    settings.user_a_password = ""
    settings.user_b_password = ""
    settings.public_user_names = True
    settings.ble_service_uuid = ""
    with TestClient(app) as c:
        yield c


def _make_test_jpeg() -> bytes:
    img = Image.new("RGB", (3000, 1500), color=(217, 119, 87))
    exif = Image.Exif()
    exif[271] = "TestCamera"  # Make
    buf = io.BytesIO()
    img.save(buf, format="JPEG", exif=exif)
    return buf.getvalue()


def test_auth_required(client: TestClient):
    res = client.get("/album")
    assert res.status_code == 401

    res_bad = client.get("/album", headers={"Authorization": "Bearer wrong"})
    assert res_bad.status_code == 401


def test_me_and_manual_encounter(client: TestClient):
    headers_a = {"Authorization": "Bearer token_a"}
    me = client.get("/me", headers=headers_a)
    assert me.status_code == 200
    body = me.json()
    assert body["user_id"] == "user_a"
    assert body["name"] == "Lucía"
    assert body["avatar_url"] is None
    assert uuid.UUID(body["ble_service_uuid"])

    enc = client.post("/encounters/manual", headers=headers_a)
    assert enc.status_code == 200
    assert isinstance(enc.json()["encounter_id"], int)


def test_upload_album_media_and_delete(client: TestClient):
    headers_a = {"Authorization": "Bearer token_a"}
    headers_b = {"Authorization": "Bearer token_b"}

    img_bytes = _make_test_jpeg()
    upload = client.post(
        "/photos",
        headers=headers_a,
        files={"file": ("test.jpg", img_bytes, "image/jpeg")},
        data={"caption": "Brindando juntos"},
    )
    assert upload.status_code == 201
    photo = upload.json()
    assert photo["caption"] == "Brindando juntos"
    assert photo["author"] == "user_a"
    assert photo["is_mine"] is True

    # Verificar que se eliminó EXIF y se redimensionó a máx 2000px
    full_res = client.get(photo["full_url"], headers=headers_b)
    assert full_res.status_code == 200
    with Image.open(io.BytesIO(full_res.content)) as saved:
        assert max(saved.size) == 2000
        assert len(saved.getexif()) == 0

    thumb_res = client.get(photo["thumb_url"], headers=headers_b)
    assert thumb_res.status_code == 200
    with Image.open(io.BytesIO(thumb_res.content)) as thumb:
        assert max(thumb.size) == 600

    # Álbum visto por user_b
    album_b = client.get("/album", headers=headers_b)
    assert album_b.status_code == 200
    encounters = album_b.json()["encounters"]
    assert len(encounters) == 1
    assert encounters[0]["photos"][0]["is_mine"] is False

    # user_b no puede borrar foto de user_a
    del_forbidden = client.delete(f"/photos/{photo['id']}", headers=headers_b)
    assert del_forbidden.status_code == 403

    # user_a sí puede borrar su foto
    del_ok = client.delete(f"/photos/{photo['id']}", headers=headers_a)
    assert del_ok.status_code == 200

    # Álbum queda vacío
    album_after = client.get("/album", headers=headers_a)
    assert album_after.json()["encounters"] == []


def test_ping_and_device_token(client: TestClient):
    headers_a = {"Authorization": "Bearer token_a"}
    r1 = client.post(
        "/ping",
        headers=headers_a,
        json={"lat": 40.4168, "lon": -3.7038, "accuracy": 15.0, "timestamp": "2026-12-02T10:00:00Z"},
    )
    assert r1.status_code == 200

    r2 = client.post("/device-token", headers=headers_a, json={"fcm_token": "fcm_123"})
    assert r2.status_code == 200


def test_login_and_profile_avatar(client: TestClient):
    bad = client.post("/login", json={"name": "Mateo", "password": "wrong"})
    assert bad.status_code == 401

    ok_a = client.post("/login", json={"name": "Lucía", "password": TEST_PASSWORD})
    assert ok_a.status_code == 200
    assert ok_a.json()["token"] == "token_a"
    assert ok_a.json()["user_id"] == "user_a"

    # Nombre sin tilde ni mayúsculas: la búsqueda se normaliza
    ok_a_plain = client.post("/login", json={"name": "lucia", "password": TEST_PASSWORD})
    assert ok_a_plain.status_code == 200
    assert ok_a_plain.json()["user_id"] == "user_a"

    ok_b = client.post("/login", json={"name": "mateo", "password": TEST_PASSWORD})
    assert ok_b.status_code == 200
    assert ok_b.json()["token"] == "token_b"
    assert ok_b.json()["name"] == "Mateo"

    headers_b = {"Authorization": "Bearer token_b"}
    avatar_res = client.post(
        "/profile/avatar",
        headers=headers_b,
        files={"file": ("avatar.jpg", _make_test_jpeg(), "image/jpeg")},
    )
    assert avatar_res.status_code == 200
    avatar_url = avatar_res.json()["avatar_url"]
    assert avatar_url.startswith("/media/avatar_user_b_")

    me_b = client.get("/me", headers=headers_b)
    assert me_b.json()["avatar_url"] == avatar_url

    img_res = client.get(avatar_url, headers=headers_b)
    assert img_res.status_code == 200
    with Image.open(io.BytesIO(img_res.content)) as saved:
        assert saved.size == (256, 256)

    client.post(
        "/photos",
        headers=headers_b,
        files={"file": ("p.jpg", _make_test_jpeg(), "image/jpeg")},
    )
    album = client.get("/album", headers=headers_b).json()
    assert album["encounters"][0]["photos"][0]["author_avatar_url"] == avatar_url


def test_server_info_exposes_users_only_when_public(client: TestClient):
    info = client.get("/info")
    assert info.status_code == 200
    body = info.json()
    assert body["app"] == "juntos"
    assert body["version"] == app.version
    assert body["users"] == [
        {"id": "user_a", "name": "Lucía"},
        {"id": "user_b", "name": "Mateo"},
    ]

    settings.public_user_names = False
    hidden = client.get("/info").json()
    assert hidden["app"] == "juntos"
    assert hidden["users"] == []


def test_login_with_individual_passwords(client: TestClient):
    import app.main as main_mod

    main_mod._LOGIN_FAILURES.clear()
    settings.user_a_password = "solo_lucia_123"
    settings.user_b_password = "solo_mateo_456"

    ok_a = client.post("/login", json={"name": "Lucía", "password": "solo_lucia_123"})
    assert ok_a.status_code == 200
    assert ok_a.json()["user_id"] == "user_a"

    # La contraseña compartida deja de valer para quien tiene la suya
    assert client.post("/login", json={"name": "Lucía", "password": TEST_PASSWORD}).status_code == 401
    # Y la de la otra persona tampoco
    assert client.post("/login", json={"name": "Lucía", "password": "solo_mateo_456"}).status_code == 401

    ok_b = client.post("/login", json={"name": "mateo", "password": "solo_mateo_456"})
    assert ok_b.status_code == 200
    assert ok_b.json()["user_id"] == "user_b"
    assert ok_b.json()["name"] == "Mateo"
    assert client.post("/login", json={"name": "Mateo", "password": TEST_PASSWORD}).status_code == 401

    main_mod._LOGIN_FAILURES.clear()


def test_login_rejected_without_configured_password(client: TestClient):
    import app.main as main_mod

    main_mod._LOGIN_FAILURES.clear()
    settings.app_password = ""

    assert client.post("/login", json={"name": "Lucía", "password": ""}).status_code == 401
    assert client.post("/login", json={"name": "Lucía", "password": "cualquier_cosa"}).status_code == 401

    # Usuario inexistente con contraseña correcta sigue siendo 401
    settings.app_password = TEST_PASSWORD
    assert client.post("/login", json={"name": "Nadie", "password": TEST_PASSWORD}).status_code == 401

    main_mod._LOGIN_FAILURES.clear()


def test_ble_service_uuid_is_valid_stable_and_configurable(client: TestClient):
    login = client.post("/login", json={"name": "Lucía", "password": TEST_PASSWORD})
    assert login.status_code == 200
    generated = login.json()["ble_service_uuid"]
    assert uuid.UUID(generated)

    headers_a = {"Authorization": "Bearer token_a"}
    me_uuid = client.get("/me", headers=headers_a).json()["ble_service_uuid"]
    other_login = client.post("/login", json={"name": "Mateo", "password": TEST_PASSWORD}).json()
    me_uuid_again = client.get("/me", headers=headers_a).json()["ble_service_uuid"]

    assert me_uuid == generated
    assert other_login["ble_service_uuid"] == generated
    assert me_uuid_again == generated

    # Si se configura, se usa ese UUID (normalizado a minúsculas)
    settings.ble_service_uuid = "ABCDEF01-2345-6789-ABCD-EF0123456789"
    configured = "abcdef01-2345-6789-abcd-ef0123456789"
    assert client.get("/me", headers=headers_a).json()["ble_service_uuid"] == configured
    configured_login = client.post("/login", json={"name": "Lucía", "password": TEST_PASSWORD}).json()
    assert configured_login["ble_service_uuid"] == configured

    # Un valor inválido cae al UUID ya persistido
    settings.ble_service_uuid = "no-es-un-uuid"
    assert client.get("/me", headers=headers_a).json()["ble_service_uuid"] == generated


def test_reactions_and_comments(client: TestClient):
    headers_a = {"Authorization": "Bearer token_a"}
    headers_b = {"Authorization": "Bearer token_b"}

    photo = client.post(
        "/photos",
        headers=headers_a,
        files={"file": ("p.jpg", _make_test_jpeg(), "image/jpeg")},
    ).json()
    photo_id = photo["id"]

    # Reacción: añadir y luego quitar (toggle)
    r1 = client.post(f"/photos/{photo_id}/reactions", headers=headers_b, json={"emoji": "❤️"})
    assert r1.status_code == 200
    assert r1.json()["status"] == "added"

    c1 = client.post(
        f"/photos/{photo_id}/comments",
        headers=headers_b,
        json={"text": "El mejor rato de la semana."},
    )
    assert c1.status_code == 201
    comment_id = c1.json()["id"]

    album_a = client.get("/album", headers=headers_a).json()
    p_a = album_a["encounters"][0]["photos"][0]
    assert p_a["reactions"] == [{"emoji": "❤️", "count": 1, "mine": False}]
    assert len(p_a["comments"]) == 1
    assert p_a["comments"][0]["author_name"] == "Mateo"
    assert p_a["comments"][0]["is_mine"] is False

    # user_a no puede borrar comentario de user_b
    assert client.delete(f"/comments/{comment_id}", headers=headers_a).status_code == 403
    assert client.delete(f"/comments/{comment_id}", headers=headers_b).status_code == 200

    # Toggle quita la reacción
    r2 = client.post(f"/photos/{photo_id}/reactions", headers=headers_b, json={"emoji": "❤️"})
    assert r2.json()["status"] == "removed"


def test_activity_push_sent_to_other_user(client: TestClient, monkeypatch):
    from datetime import datetime, timedelta, timezone
    import app.notifications as notif_mod
    from app.config import settings

    headers_a = {"Authorization": "Bearer token_a"}
    headers_b = {"Authorization": "Bearer token_b"}

    client.post("/device-token", headers=headers_a, json={"fcm_token": "tok_a"})
    client.post("/device-token", headers=headers_b, json={"fcm_token": "tok_b"})

    sent: list[tuple[list[str], str]] = []

    def fake_activity_push(tokens: list[str], title: str, body: str, data: dict | None = None) -> int:
        sent.append((tokens, body))
        return len(tokens)

    monkeypatch.setattr(notif_mod, "send_activity_push", fake_activity_push)

    photo = client.post(
        "/photos",
        headers=headers_a,
        files={"file": ("p.jpg", _make_test_jpeg(), "image/jpeg")},
    ).json()
    client.post(f"/photos/{photo['id']}/reactions", headers=headers_b, json={"emoji": "❤️"})
    client.post(f"/photos/{photo['id']}/comments", headers=headers_a, json={"text": "Hola"})

    # No se envían de inmediato
    assert len(sent) == 0

    # Tras 3 minutos sin actividad se envían agrupadas
    notif_mod.flush_pending_notifications(
        settings.db_path, now=datetime.now(timezone.utc) + timedelta(minutes=3)
    )

    assert len(sent) == 3
    assert (["tok_b"], "Nuevo recuerdo en vuestro álbum") in sent
    assert (["tok_a"], "Nueva reacción en un recuerdo") in sent
    assert (["tok_b"], "Nuevo comentario en un recuerdo") in sent


def test_grouped_notifications_multiple_photos(client: TestClient, monkeypatch):
    from datetime import datetime, timedelta, timezone
    import app.notifications as notif_mod
    from app.config import settings

    headers_a = {"Authorization": "Bearer token_a"}
    headers_b = {"Authorization": "Bearer token_b"}
    client.post("/device-token", headers=headers_b, json={"fcm_token": "tok_b"})

    sent: list[tuple[list[str], str]] = []
    monkeypatch.setattr(
        notif_mod,
        "send_activity_push",
        lambda tokens, title, body, data=None: sent.append((tokens, body)) or len(tokens),
    )

    for i in range(3):
        res = client.post(
            "/photos",
            headers=headers_a,
            files={"file": (f"p{i}.jpg", _make_test_jpeg(), "image/jpeg")},
            data={"source_hash": f"{i:064x}"},
        )
        assert res.status_code == 201

    assert len(sent) == 0
    notif_mod.flush_pending_notifications(
        settings.db_path, now=datetime.now(timezone.utc) + timedelta(minutes=3)
    )
    assert sent == [(["tok_b"], "Se han subido 3 nuevos recuerdos a tu álbum")]


def test_duplicate_photo_detection(client: TestClient):
    headers_a = {"Authorization": "Bearer token_a"}
    img_bytes = _make_test_jpeg()

    r1 = client.post(
        "/photos",
        headers=headers_a,
        files={"file": ("dup1.jpg", img_bytes, "image/jpeg")},
        data={"taken_at": "2026-06-01T12:00:00Z", "lat": "40.41677", "lon": "-3.70379"},
    )
    assert r1.status_code == 201
    assert r1.json()["duplicate"] is False

    # Mismo archivo (mismo hash)
    r2 = client.post(
        "/photos",
        headers=headers_a,
        files={"file": ("dup1_copy.jpg", img_bytes, "image/jpeg")},
    )
    assert r2.status_code == 200
    assert r2.json()["duplicate"] is True
    assert r2.json()["id"] == r1.json()["id"]

    # Archivo distinto pero mismos metadatos (taken_at + lat/lon)
    r3 = client.post(
        "/photos",
        headers=headers_a,
        files={"file": ("dup_meta.jpg", img_bytes, "image/jpeg")},
        data={
            "source_hash": "a" * 64,
            "taken_at": "2026-06-01T12:00:00Z",
            "lat": "40.41677",
            "lon": "-3.70379",
        },
    )
    assert r3.status_code == 200
    assert r3.json()["duplicate"] is True
    assert r3.json()["id"] == r1.json()["id"]

    album = client.get("/album", headers=headers_a).json()
    assert len(album["encounters"][0]["photos"]) == 1


def test_patch_photo_caption(client: TestClient):
    headers_a = {"Authorization": "Bearer token_a"}
    headers_b = {"Authorization": "Bearer token_b"}

    photo = client.post(
        "/photos",
        headers=headers_a,
        files={"file": ("cap.jpg", _make_test_jpeg(), "image/jpeg")},
        data={"caption": "Inicial"},
    ).json()
    pid = photo["id"]

    # Otro usuario no puede editar
    r_forbidden = client.patch(f"/photos/{pid}", headers=headers_b, json={"caption": "Hack"})
    assert r_forbidden.status_code == 403

    # Autor puede editar
    r_ok = client.patch(f"/photos/{pid}", headers=headers_a, json={"caption": "  Editado  "})
    assert r_ok.status_code == 200
    assert r_ok.json() == {"id": pid, "caption": "Editado"}

    # Cadena vacía limpia el pie
    r_empty = client.patch(f"/photos/{pid}", headers=headers_a, json={"caption": "   "})
    assert r_empty.status_code == 200
    assert r_empty.json() == {"id": pid, "caption": None}

    # >300 caracteres -> 400
    r_long = client.patch(f"/photos/{pid}", headers=headers_a, json={"caption": "x" * 301})
    assert r_long.status_code == 400


def test_get_activity(client: TestClient):
    headers_a = {"Authorization": "Bearer token_a"}
    headers_b = {"Authorization": "Bearer token_b"}

    photo = client.post(
        "/photos",
        headers=headers_a,
        files={"file": ("act.jpg", _make_test_jpeg(), "image/jpeg")},
    ).json()
    pid = photo["id"]

    client.post(f"/photos/{pid}/reactions", headers=headers_b, json={"emoji": "❤️"})
    c = client.post(f"/photos/{pid}/comments", headers=headers_b, json={"text": "Qué fotaza"}).json()

    # user_a ve la reacción y el comentario de user_b (no su propia foto)
    act_a = client.get("/activity", headers=headers_a).json()
    assert len(act_a) == 2
    assert act_a[0]["type"] == "comment"
    assert act_a[0]["text"] == "Qué fotaza"
    assert act_a[0]["comment_id"] == c["id"]
    assert act_a[0]["photo_id"] == pid
    assert act_a[1]["type"] == "reaction"
    assert act_a[1]["emoji"] == "❤️"

    # user_b ve la foto subida por user_a
    act_b = client.get("/activity", headers=headers_b).json()
    assert len(act_b) == 1
    assert act_b[0]["type"] == "photo"
    assert act_b[0]["photo_id"] == pid

    # Al quitar la reacción y borrar el comentario desaparecen del historial
    client.post(f"/photos/{pid}/reactions", headers=headers_b, json={"emoji": "❤️"})
    client.delete(f"/comments/{c['id']}", headers=headers_b)
    assert client.get("/activity", headers=headers_a).json() == []


def test_unicode_auth_ping_validation_and_login_rate_limit(client: TestClient):
    from fastapi import HTTPException
    from fastapi.security import HTTPAuthorizationCredentials
    from app.auth import get_current_user
    import app.main as main_mod

    main_mod._LOGIN_FAILURES.clear()

    # No-ASCII en Bearer token o password no debe lanzar 500/TypeError
    with pytest.raises(HTTPException) as exc_info:
        get_current_user(HTTPAuthorizationCredentials(scheme="Bearer", credentials="tóken_ñ"))
    assert exc_info.value.status_code == 401

    res_bad_pass = client.post("/login", json={"name": "Lucía", "password": "ñandú"})
    assert res_bad_pass.status_code == 401

    # Ping inválido o futuro debe dar 400
    headers_a = {"Authorization": "Bearer token_a"}
    r_garbage = client.post(
        "/ping",
        headers=headers_a,
        json={"lat": 40.0, "lon": -3.0, "accuracy": 10.0, "timestamp": "garbage"},
    )
    assert r_garbage.status_code == 400

    r_future = client.post(
        "/ping",
        headers=headers_a,
        json={"lat": 40.0, "lon": -3.0, "accuracy": 10.0, "timestamp": "2035-01-01T00:00:00Z"},
    )
    assert r_future.status_code == 400

    # Rate limit en /login tras 10 fallos
    main_mod._LOGIN_FAILURES.clear()
    for _ in range(10):
        assert client.post("/login", json={"name": "Lucía", "password": "bad"}).status_code == 401
    assert client.post("/login", json={"name": "Lucía", "password": "bad"}).status_code == 429
    main_mod._LOGIN_FAILURES.clear()


def test_upload_photo_with_taken_at(client: TestClient):
    headers_a = {"Authorization": "Bearer token_a"}
    img_bytes = _make_test_jpeg()

    old_res = client.post(
        "/photos",
        headers=headers_a,
        files={"file": ("old.jpg", img_bytes, "image/jpeg")},
        data={"taken_at": "2024-06-15T18:30:00Z", "caption": "Foto antigua"},
    )
    assert old_res.status_code == 201
    old_photo = old_res.json()
    assert old_photo["created_at"].startswith("2024-06-15T18:30:00")

    recent_res = client.post(
        "/photos",
        headers=headers_a,
        files={"file": ("new.jpg", img_bytes, "image/jpeg")},
        data={"taken_at": "2026-11-23T12:00:00Z", "caption": "Foto reciente", "source_hash": "b" * 64},
    )
    assert recent_res.status_code == 201
    recent_photo = recent_res.json()
    assert recent_photo["encounter_id"] != old_photo["encounter_id"]

    album = client.get("/album", headers=headers_a).json()["encounters"]
    assert len(album) == 2
    assert album[0]["photos"][0]["caption"] == "Foto reciente"
    assert album[1]["photos"][0]["caption"] == "Foto antigua"


def test_proximity_endpoint_validation_and_rate_limit(client: TestClient):
    headers_a = {"Authorization": "Bearer token_a"}
    headers_b = {"Authorization": "Bearer token_b"}

    assert client.post("/proximity", json={"rssi": -65}).status_code == 401
    assert client.post("/proximity", headers=headers_a, json={"rssi": 10}).status_code == 422
    assert client.post("/proximity", headers=headers_a, json={"rssi": -150}).status_code == 422

    ok = client.post("/proximity", headers=headers_a, json={"rssi": -65})
    assert ok.status_code == 200
    assert ok.json() == {"status": "ok"}

    # Rate limit < 60s para el mismo usuario
    too_fast = client.post("/proximity", headers=headers_a, json={"rssi": -66})
    assert too_fast.status_code == 429

    # Otro usuario sí puede reportar inmediatamente
    ok_b = client.post("/proximity", headers=headers_b, json={"rssi": -70})
    assert ok_b.status_code == 200


def test_upload_photo_with_location_and_video_size_limit(client: TestClient):
    headers_a = {"Authorization": "Bearer token_a"}
    img_bytes = _make_test_jpeg()

    res = client.post(
        "/photos",
        headers=headers_a,
        files={"file": ("geo.jpg", img_bytes, "image/jpeg")},
        data={"lat": "42.8782", "lon": "-8.5448"},
    )
    assert res.status_code == 201
    photo = res.json()
    assert photo["media_type"] == "photo"
    assert photo["lat"] == pytest.approx(42.8782)
    assert photo["lon"] == pytest.approx(-8.5448)

    album = client.get("/album", headers=headers_a).json()["encounters"]
    assert album[0]["photos"][0]["lat"] == pytest.approx(42.8782)
    assert album[0]["photos"][0]["lon"] == pytest.approx(-8.5448)

    # Vídeo que supera max_video_mb -> 413
    oversized = b"0" * (31 * 1024 * 1024)
    too_big = client.post(
        "/photos",
        headers=headers_a,
        files={"file": ("big.mp4", oversized, "video/mp4")},
    )
    assert too_big.status_code == 413
