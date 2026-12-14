from pathlib import Path
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    user_a_token: str = "dev_token_a"
    user_a_name: str = "Persona A"
    user_b_token: str = "dev_token_b"
    user_b_name: str = "Persona B"
    app_password: str = ""
    user_a_password: str = ""
    user_b_password: str = ""
    public_user_names: bool = True
    data_dir: Path = Path("./data")
    timezone: str = "Europe/Madrid"

    # Fase 2: FCM y detector de reencuentros
    fcm_service_account_json: Path | None = None
    detector_interval_seconds: int = 300
    together_distance_meters: float = 150.0
    separated_distance_meters: float = 1000.0
    separated_hours: float = 2.0
    together_min_minutes: int = 20
    cooldown_hours: float = 10.0
    quiet_hour_start: int = 23
    quiet_hour_end: int = 8
    ping_retention_hours: int = 48

    # Fase 3: Proximidad BLE
    ble_service_uuid: str = ""
    ble_min_rssi: int = -85
    ble_stale_minutes: int = 15
    proximity_min_interval_seconds: int = 60

    # Fase 4: Vídeos ligeros
    max_video_seconds: int = 30
    max_video_mb: int = 30

    model_config = SettingsConfigDict(env_file=".env", extra="ignore")

    @property
    def db_path(self) -> Path:
        return self.data_dir / "juntos.db"

    @property
    def media_dir(self) -> Path:
        return self.data_dir / "media"


settings = Settings()
