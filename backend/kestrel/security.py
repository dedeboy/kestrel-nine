from __future__ import annotations

import hmac
import os
from pathlib import Path

from cryptography.fernet import Fernet, InvalidToken


class SecretBox:
    """Small envelope around Fernet with a 0600 key file fallback for self-hosting."""

    def __init__(self, data_dir: Path, explicit_key: str | None = None) -> None:
        data_dir.mkdir(parents=True, exist_ok=True)
        if explicit_key:
            key = explicit_key.encode() if isinstance(explicit_key, str) else explicit_key
        else:
            key_path = data_dir / "desk.key"
            if key_path.exists():
                key = key_path.read_bytes().strip()
            else:
                key = Fernet.generate_key()
                key_path.write_bytes(key)
                try:
                    os.chmod(key_path, 0o600)
                except OSError:
                    pass
        self._fernet = Fernet(key)

    def encrypt(self, value: str) -> str:
        return self._fernet.encrypt(value.encode("utf-8")).decode("ascii")

    def decrypt(self, token: str) -> str:
        try:
            return self._fernet.decrypt(token.encode("ascii")).decode("utf-8")
        except InvalidToken as exc:
            raise ValueError("Stored credential cannot be decrypted with this desk key") from exc


def constant_time_equals(left: str, right: str) -> bool:
    return hmac.compare_digest(left.encode("utf-8"), right.encode("utf-8"))
