#!/usr/bin/env python3
"""Подготовить локальные Nexus и SonarQube для двух задач Jenkins."""

import base64
import json
import os
import subprocess
import time
from http.client import RemoteDisconnected
from pathlib import Path
from tempfile import NamedTemporaryFile
from urllib.error import HTTPError, URLError
from urllib.parse import urlencode
from urllib.request import ProxyHandler, Request, build_opener


REPOSITORY = "lab-releases"
PROJECT = "spring-health"
TOKEN_FILE = Path(".lab/sonar-token")
HTTP = build_opener(ProxyHandler({}))


def wait_for(url, *, sonar=False):
    print(f"Ожидание {url}", flush=True)
    deadline = time.monotonic() + 360
    while time.monotonic() < deadline:
        try:
            with HTTP.open(url, timeout=5) as response:
                if not sonar or json.load(response)["status"] == "UP":
                    return
        except (URLError, TimeoutError, ConnectionError, RemoteDisconnected):
            pass
        time.sleep(3)
    raise SystemExit(f"Сервис не запустился за 6 минут. Проверьте {url} и docker compose logs.")


class API:
    def __init__(self, base, password):
        self.base = base
        self.password = password

    def request(self, path, method="GET", *, password=None, data=None, form=None, ignore=()):
        credentials = f"admin:{password or self.password}".encode()
        headers = {"Authorization": "Basic " + base64.b64encode(credentials).decode()}
        if form is not None:
            data = urlencode(form).encode()
            headers["Content-Type"] = "application/x-www-form-urlencoded"
        elif isinstance(data, str):
            data = data.encode()
            headers["Content-Type"] = "text/plain"
        elif data is not None:
            data = json.dumps(data).encode()
            headers["Content-Type"] = "application/json"

        request = Request(self.base + path, data=data, headers=headers, method=method)
        try:
            with HTTP.open(request, timeout=30) as response:
                if response.status == 200 and response.headers.get_content_type() == "application/json":
                    return json.load(response)
        except HTTPError as exc:
            if exc.code not in ignore:
                # Тело ошибки может содержать значения переданных полей.
                raise SystemExit(f"{method} {request.full_url} — HTTP {exc.code}") from None
        return None


def configure_nexus():
    base = os.environ.get("NEXUS_URL", "http://127.0.0.1:8081") + "/service/rest/v1"
    wait_for(base + "/status")
    nexus = API(base, os.environ["NEXUS_ADMIN_PASSWORD"])
    if nexus.request("/security/users?userId=admin", ignore=(401, 403)) is None:
        initial = subprocess.run(
            ["docker", "compose", "exec", "-T", "nexus", "cat", "/nexus-data/admin.password"],
            capture_output=True, text=True, timeout=30,
        )
        if initial.returncode or not initial.stdout.strip():
            raise SystemExit("Проверьте пароль администратора Nexus и том nexus-data.")
        nexus.request("/security/users/admin/change-password", "PUT",
                      password=initial.stdout.strip(), data=nexus.password)

    anonymous = nexus.request("/security/anonymous")
    if anonymous["enabled"]:
        nexus.request("/security/anonymous", "PUT", data={**anonymous, "enabled": False})

    raw = "/repositories/raw/hosted"
    if nexus.request(f"{raw}/{REPOSITORY}", ignore=(404,)) is None:
        nexus.request(raw, "POST", data={
            "name": REPOSITORY,
            "online": True,
            "storage": {"blobStoreName": "default", "strictContentTypeValidation": False,
                        "writePolicy": "ALLOW_ONCE"},
        })

    role = "jenkins-releases"
    if nexus.request(f"/security/roles/{role}", ignore=(404,)) is None:
        nexus.request("/security/roles", "POST", data={
            "id": role, "name": role, "description": "Publish and read lab builds",
            "privileges": [f"nx-repository-view-raw-{REPOSITORY}-{action}"
                           for action in ("add", "edit", "read")],
            "roles": [],
        })
    users = nexus.request("/security/users?userId=jenkins")
    if not any(user["userId"] == "jenkins" for user in users):
        nexus.request("/security/users", "POST", data={
            "userId": "jenkins", "firstName": "Jenkins", "lastName": "CI",
            "emailAddress": "jenkins@example.org", "status": "active",
            "roles": [role], "password": os.environ["NEXUS_PASSWORD"],
        })
    print(f"Nexus готов, репозиторий {REPOSITORY}")


def configure_sonar():
    base = os.environ.get("SONAR_URL", "http://127.0.0.1:9000") + "/api"
    wait_for(base + "/system/status", sonar=True)
    sonar = API(base, os.environ["SONAR_ADMIN_PASSWORD"])
    auth = sonar.request("/authentication/validate", ignore=(401,))
    if not auth or not auth["valid"]:
        sonar.request("/users/change_password", "POST", password="admin", form={
            "login": "admin", "previousPassword": "admin", "password": sonar.password,
        })

    if sonar.request(f"/components/show?component={PROJECT}", ignore=(404,)) is None:
        sonar.request("/projects/create", "POST", form={"project": PROJECT, "name": PROJECT})

    # После перезапуска сохраняем рабочий токен. Утерянный токен прочитать повторно нельзя.
    name = "jenkins-lab-5"
    tokens = sonar.request("/user_tokens/search")["userTokens"]
    token = next((t for t in tokens if t["name"] == name), None)
    if token and not token.get("isExpired") and TOKEN_FILE.exists() and TOKEN_FILE.read_text().strip():
        TOKEN_FILE.chmod(0o600)
        return
    if token:
        sonar.request("/user_tokens/revoke", "POST", form={"name": name})
    result = sonar.request("/user_tokens/generate", "POST", form={
        "name": name, "projectKey": PROJECT, "type": "PROJECT_ANALYSIS_TOKEN",
    })
    TOKEN_FILE.parent.mkdir(mode=0o700, exist_ok=True)
    with NamedTemporaryFile("w", dir=TOKEN_FILE.parent, delete=False) as temp:
        temp.write(result["token"])
    os.replace(temp.name, TOKEN_FILE)


if __name__ == "__main__":
    configure_sonar()
    print(f"SonarQube готов, проект {PROJECT}")
    configure_nexus()
