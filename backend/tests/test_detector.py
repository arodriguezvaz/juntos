from datetime import datetime, timedelta, timezone
from pathlib import Path

from app.db import get_conn, init_db
from app.detector import haversine_meters, run_detection_cycle


def _insert_ping(db_path: Path, user_id: str, lat: float, lon: float, accuracy: float, ts: datetime) -> None:
    with get_conn(db_path) as conn:
        conn.execute(
            "INSERT INTO pings (user_id, lat, lon, accuracy, timestamp) VALUES (?, ?, ?, ?, ?)",
            (user_id, lat, lon, accuracy, ts.isoformat()),
        )


def test_haversine_distance():
    # Puerta del Sol -> Retiro (~1.6 km)
    d = haversine_meters(40.4169, -3.7035, 40.4153, -3.6845)
    assert 1400 < d < 1800


def test_reunion_flow_cooldown_and_quiet_hours(tmp_path: Path):
    db_path = tmp_path / "test.db"
    init_db(db_path)

    with get_conn(db_path) as conn:
        conn.execute(
            "INSERT INTO device_tokens (user_id, fcm_token, updated_at) VALUES ('user_a', 'tok_a', '2026-12-02T10:00:00Z')"
        )
        conn.execute(
            "INSERT INTO device_tokens (user_id, fcm_token, updated_at) VALUES ('user_b', 'tok_b', '2026-12-02T10:00:00Z')"
        )

    pushes: list[tuple[list[str], int]] = []

    def fake_push(tokens: list[str], encounter_id: int) -> int:
        pushes.append((tokens, encounter_id))
        return len(tokens)

    # 12:00 UTC (13:00 Madrid): separados (> 1 km)
    t0 = datetime(2026, 12, 2, 12, 0, tzinfo=timezone.utc)
    _insert_ping(db_path, "user_a", 40.4169, -3.7035, 15.0, t0)
    _insert_ping(db_path, "user_b", 40.4400, -3.6900, 15.0, t0)
    assert run_detection_cycle(db_path, now_utc=t0, send_push_fn=fake_push) is None

    # 12:15 UTC: juntos (< 150 m) - empieza contador
    t1 = t0 + timedelta(minutes=15)
    _insert_ping(db_path, "user_a", 40.4169, -3.7035, 12.0, t1)
    _insert_ping(db_path, "user_b", 40.4170, -3.7036, 12.0, t1)
    assert run_detection_cycle(db_path, now_utc=t1, send_push_fn=fake_push) is None

    # 12:36 UTC (>= 20 min juntos): dispara encuentro auto + push
    t2 = t1 + timedelta(minutes=21)
    _insert_ping(db_path, "user_a", 40.4169, -3.7035, 10.0, t2)
    _insert_ping(db_path, "user_b", 40.4170, -3.7036, 10.0, t2)
    enc_id = run_detection_cycle(db_path, now_utc=t2, send_push_fn=fake_push)
    assert enc_id is not None
    assert len(pushes) == 1
    assert set(pushes[0][0]) == {"tok_a", "tok_b"}

    # Cooldown: aunque se separen y vuelvan a los 60 min, no debe notificar antes de 10h
    t3 = t2 + timedelta(minutes=30)
    _insert_ping(db_path, "user_a", 40.4169, -3.7035, 10.0, t3)
    _insert_ping(db_path, "user_b", 40.4400, -3.6900, 10.0, t3)
    assert run_detection_cycle(db_path, now_utc=t3, send_push_fn=fake_push) is None

    t4 = t3 + timedelta(minutes=10)
    _insert_ping(db_path, "user_a", 40.4169, -3.7035, 10.0, t4)
    _insert_ping(db_path, "user_b", 40.4170, -3.7036, 10.0, t4)
    assert run_detection_cycle(db_path, now_utc=t4, send_push_fn=fake_push) is None

    t5 = t4 + timedelta(minutes=25)
    _insert_ping(db_path, "user_a", 40.4169, -3.7035, 10.0, t5)
    _insert_ping(db_path, "user_b", 40.4170, -3.7036, 10.0, t5)
    assert run_detection_cycle(db_path, now_utc=t5, send_push_fn=fake_push) is None
    assert len(pushes) == 1


def test_quiet_hours_accuracy_and_purge(tmp_path: Path):
    db_path = tmp_path / "test_quiet.db"
    init_db(db_path)

    # Ping viejo > 48h debe purgarse
    old_ts = datetime(2026, 11, 29, 10, 0, tzinfo=timezone.utc)
    _insert_ping(db_path, "user_a", 40.4169, -3.7035, 10.0, old_ts)

    # 22:30 UTC = 23:30 Madrid (horario silencioso)
    t_quiet = datetime(2026, 12, 2, 22, 30, tzinfo=timezone.utc)
    _insert_ping(db_path, "user_a", 40.4169, -3.7035, 10.0, t_quiet)
    _insert_ping(db_path, "user_b", 40.4170, -3.7036, 10.0, t_quiet)
    assert run_detection_cycle(db_path, now_utc=t_quiet) is None

    t_quiet2 = t_quiet + timedelta(minutes=25)
    _insert_ping(db_path, "user_a", 40.4169, -3.7035, 10.0, t_quiet2)
    _insert_ping(db_path, "user_b", 40.4170, -3.7036, 10.0, t_quiet2)
    assert run_detection_cycle(db_path, now_utc=t_quiet2) is None

    # Ping con accuracy > 200m se descarta
    with get_conn(db_path) as conn:
        count_old = conn.execute("SELECT COUNT(*) AS c FROM pings WHERE timestamp < ?", ((t_quiet2 - timedelta(hours=48)).isoformat(),)).fetchone()["c"]
        assert count_old == 0

    t_day = datetime(2026, 12, 3, 11, 0, tzinfo=timezone.utc)
    _insert_ping(db_path, "user_a", 40.4169, -3.7035, 350.0, t_day)
    _insert_ping(db_path, "user_b", 40.4170, -3.7036, 10.0, t_day)
    assert run_detection_cycle(db_path, now_utc=t_day) is None


def _insert_proximity(db_path: Path, reporter: str, rssi: int, ts: datetime):
    with get_conn(db_path) as conn:
        conn.execute(
            "INSERT INTO proximity_pings (reporter_user_id, rssi, reported_at) VALUES (?, ?, ?)",
            (reporter, rssi, ts.isoformat()),
        )


def test_ble_only_reunion_and_stale_or_weak_rssi(tmp_path: Path):
    db_path = tmp_path / "test_ble.db"
    init_db(db_path)
    pushes = []

    t0 = datetime(2026, 12, 2, 12, 0, tzinfo=timezone.utc)
    # RSSI demasiado débil (-95 < -85) -> no cuenta
    _insert_proximity(db_path, "user_a", -95, t0)
    assert run_detection_cycle(db_path, now_utc=t0, send_push_fn=lambda t, e: pushes.append(e) or 1) is None

    # BLE válido sin GPS -> empieza contador
    _insert_proximity(db_path, "user_a", -68, t0)
    assert run_detection_cycle(db_path, now_utc=t0, send_push_fn=lambda t, e: pushes.append(e) or 1) is None

    # A los 25 min con otro ping BLE fresco -> dispara encuentro
    t1 = t0 + timedelta(minutes=25)
    _insert_proximity(db_path, "user_b", -72, t1)
    enc_id = run_detection_cycle(db_path, now_utc=t1, send_push_fn=lambda t, e: pushes.append(e) or 1)
    assert enc_id is not None
    assert pushes == [enc_id]


def test_ble_keeps_last_together_at_with_old_gps_and_purges(tmp_path: Path):
    db_path = tmp_path / "test_ble_state.db"
    init_db(db_path)
    pushes = []

    # Encuentro inicial por BLE
    t0 = datetime(2026, 12, 2, 10, 0, tzinfo=timezone.utc)
    _insert_proximity(db_path, "user_a", -65, t0)
    assert run_detection_cycle(db_path, now_utc=t0) is None

    t1 = t0 + timedelta(minutes=22)
    _insert_proximity(db_path, "user_a", -65, t1)
    enc1 = run_detection_cycle(db_path, now_utc=t1, send_push_fn=lambda t, e: pushes.append(e) or 1)
    assert enc1 is not None

    # Pings GPS de hace 3h (viejos) + BLE fresco -> last_together_at se mantiene actualizado
    t2 = t1 + timedelta(minutes=30)
    old_gps = t2 - timedelta(hours=3)
    _insert_ping(db_path, "user_a", 40.4168, -3.7038, 10.0, old_gps)
    _insert_ping(db_path, "user_b", 40.4168, -3.7038, 10.0, old_gps)
    _insert_proximity(db_path, "user_a", -70, t2)
    assert run_detection_cycle(db_path, now_utc=t2) is None

    # 20 min después sin BLE ni GPS fresco (unknown breve): NO debe marcar was_separated=1
    t3 = t2 + timedelta(minutes=20)
    assert run_detection_cycle(db_path, now_utc=t3) is None
    with get_conn(db_path) as conn:
        row = conn.execute("SELECT value FROM detector_state WHERE key = 'was_separated'").fetchone()
        assert row is not None and row["value"] == "0"

    # Purga > 48h de proximity_pings
    t_late = t2 + timedelta(hours=50)
    assert run_detection_cycle(db_path, now_utc=t_late) is None
    with get_conn(db_path) as conn:
        cnt = conn.execute("SELECT COUNT(*) AS c FROM proximity_pings").fetchone()["c"]
        assert cnt == 0
