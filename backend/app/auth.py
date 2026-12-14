import hmac
from dataclasses import dataclass
from fastapi import Depends, HTTPException, status
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
from app.config import settings

bearer_scheme = HTTPBearer(auto_error=False)


@dataclass(frozen=True)
class User:
    id: str
    name: str


def get_user_name(user_id: str) -> str:
    if user_id == "user_a":
        return settings.user_a_name
    if user_id == "user_b":
        return settings.user_b_name
    return user_id


def get_current_user(
    credentials: HTTPAuthorizationCredentials | None = Depends(bearer_scheme),
) -> User:
    if credentials is None or credentials.scheme.lower() != "bearer":
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Token Bearer requerido",
        )
    token = credentials.credentials.encode("utf-8")
    if settings.user_a_token and hmac.compare_digest(token, settings.user_a_token.encode("utf-8")):
        return User(id="user_a", name=settings.user_a_name)
    if settings.user_b_token and hmac.compare_digest(token, settings.user_b_token.encode("utf-8")):
        return User(id="user_b", name=settings.user_b_name)
    raise HTTPException(
        status_code=status.HTTP_401_UNAUTHORIZED,
        detail="Token inválido",
    )
