"""Publish RE:CREATED service status from a systemd timer."""

import concurrent.futures
import datetime
import json
import os
from pathlib import Path
import socket
import ssl
import struct
import urllib.error
import urllib.request


HOST = "api.recreated.ru"
HTTPS = f"https://{HOST}"
CHANNEL = "1579223522553757747"
DISCORD = f"https://discord.com/api/v10/channels/{CHANNEL}/messages"
STATE = Path(os.environ.get("STATE_DIRECTORY", ".")) / "status.json"
SERVICES = {"minecraft": "Minecraft", "launcher": "Лаунчер"}


def varint(value):
    encoded = bytearray()
    while value > 127:
        encoded.append((value & 127) | 128)
        value >>= 7
    encoded.append(value)
    return bytes(encoded)


def read_varint(stream):
    value = 0
    for shift in range(0, 35, 7):
        byte = stream.read(1)
        if not byte:
            raise EOFError("Incomplete Minecraft packet")
        value |= (byte[0] & 127) << shift
        if not byte[0] & 128:
            return value
    raise ValueError("Invalid Minecraft VarInt")


def check_minecraft():
    hostname = HOST.encode("ascii")
    handshake = b"\x00" + varint(767) + varint(len(hostname)) + hostname
    handshake += struct.pack(">H", 25565) + b"\x01"
    with socket.create_connection((HOST, 25565), timeout=6) as tcp, \
            ssl.create_default_context().wrap_socket(tcp, server_hostname=HOST) as connection:
        connection.sendall(varint(len(handshake)) + handshake + b"\x01\x00")
        with connection.makefile("rb") as stream:
            packet_size = read_varint(stream)
            if not 3 <= packet_size <= 1024 * 1024 or read_varint(stream) != 0:
                raise ValueError("Invalid Minecraft status packet")
            length = read_varint(stream)
            if not 0 < length < packet_size:
                raise ValueError("Invalid Minecraft status length")
            status = json.loads(stream.read(length))
            return isinstance(status.get("players"), dict) and "version" in status


def http(url, method="GET", body=None, token=None):
    headers = {"User-Agent": "RECREATED-Discord-Status/1.0"}
    if token:
        headers["Authorization"] = f"Bot {token}"
    if body is not None:
        headers["Content-Type"] = "application/json"
    request = urllib.request.Request(
        url, data=json.dumps(body).encode() if body is not None else None,
        method=method, headers=headers,
    )
    with urllib.request.urlopen(request, timeout=8) as response:
        if method == "HEAD":
            return int(response.headers.get("Content-Length", "0")) > 0
        return json.load(response)


def check_launcher():
    if http(f"{HTTPS}/api/health").get("status") != "UP":
        return False
    for channel in ("launcher/latest", "launcher/macos-aarch64/latest"):
        manifest = http(f"{HTTPS}/{channel}/update.json")["manifest"]
        url = manifest["installerUrl"]
        if (manifest.get("approved") is not True
                or not url.startswith(f"{HTTPS}/launcher/")
                or not http(url, method="HEAD")):
            return False
    return True


def probe(check):
    try:
        return check()
    except (OSError, ValueError, EOFError, KeyError) as error:
        print(f"{check.__name__}: {type(error).__name__}", flush=True)
        return False


def save(state):
    temporary = STATE.with_suffix(".tmp")
    temporary.write_text(json.dumps(state), encoding="utf-8")
    temporary.replace(STATE)


def update_status(previous, observations):
    for key, healthy in observations.items():
        service = previous.setdefault(key, {"healthy": None, "streak": 0})
        if healthy == service["healthy"]:
            service["streak"] = 0
            continue
        service["streak"] += 1
        if service["streak"] < 2:
            continue
        if service["healthy"] is not None:
            service["notice"] = {"healthy": healthy, "id": os.urandom(8).hex()}
        service.update(healthy=healthy, streak=0)


def publish_card(state, token):
    fields = []
    for key, label in SERVICES.items():
        status = state["services"][key]["healthy"]
        value = {True: "🟢 Работает", False: "🔴 Недоступен", None: "⚪ Проверяем"}[status]
        fields.append({"name": label, "value": value, "inline": True})
    statuses = [service["healthy"] for service in state["services"].values()]
    color = 0xD9534F if False in statuses else 0x28A99E if all(statuses) else 0x778899
    card = {"embeds": [{
        "title": "Статус RE:CREATED",
        "color": color,
        "fields": fields,
        "footer": {"text": "Лаунчер · API и загрузки Windows/macOS"},
        "timestamp": datetime.datetime.now(datetime.timezone.utc).isoformat(),
    }], "allowed_mentions": {"parse": []}}
    if state.get("message"):
        try:
            http(f"{DISCORD}/{state['message']}", method="PATCH", body=card, token=token)
            return
        except urllib.error.HTTPError as error:
            if error.code != 404 or json.load(error).get("code") != 10008:
                raise
    state["message"] = http(DISCORD, method="POST", body=card, token=token)["id"]
    save(state)


def main():
    credentials = Path(os.environ["CREDENTIALS_DIRECTORY"])
    token = (credentials / "discord-token").read_text(encoding="utf-8").strip()
    state = json.loads(STATE.read_text(encoding="utf-8")) if STATE.exists() else {"services": {}}
    checks = {"minecraft": check_minecraft, "launcher": check_launcher}
    with concurrent.futures.ThreadPoolExecutor(max_workers=2) as executor:
        tasks = {key: executor.submit(probe, check) for key, check in checks.items()}
        observations = {key: task.result() for key, task in tasks.items()}
    update_status(state["services"], observations)
    save(state)
    publish_card(state, token)
    for key, label in SERVICES.items():
        service = state["services"][key]
        if notice := service.get("notice"):
            status = "снова работает" if notice["healthy"] else "недоступен"
            icon = "🟢" if notice["healthy"] else "🔴"
            http(DISCORD, method="POST", token=token, body={
                "content": f"{icon} **{label}** {status}.",
                "nonce": notice["id"], "enforce_nonce": True,
                "allowed_mentions": {"parse": []},
            })
            del service["notice"]
            save(state)


if __name__ == "__main__":
    main()
