"""Deliver the public launcher news feed and game releases to Discord."""

import hashlib
import json
import os
from pathlib import Path
import re
import urllib.error
import urllib.request


ORIGIN = "https://api.recreated.ru"
FEED = f"{ORIGIN}/api/launcher/news"
RELEASE = f"{ORIGIN}/releases/channels/alpha/manifest.json"
DISCORD = "https://discord.com/api/v10/channels/1579223498839167066/messages"
NEWS_ROLE = "1579229470970216653"
STATE = Path(os.environ.get("STATE_DIRECTORY", ".")) / "news.json"


def request(url, headers=None, payload=None):
    headers = {"User-Agent": "RECREATED-Discord-News/1.0", **(headers or {})}
    data = None
    if payload is not None:
        headers["Content-Type"] = "application/json"
        data = json.dumps(payload).encode()
    req = urllib.request.Request(url, headers=headers, data=data)
    with urllib.request.urlopen(req, timeout=15) as response:
        limit = 32 * 1024 * 1024
        raw = response.read(limit + 1)
        if len(raw) > limit:
            raise ValueError("Response exceeds size limit")
        return json.loads(raw), response.headers.get("ETag")


def save(state):
    pending = STATE.with_suffix(".tmp")
    pending.write_text(json.dumps(state), encoding="utf-8")
    pending.replace(STATE)


def release_version(value):
    if value and re.fullmatch(r"(?:alpha-)?\d+(?:\.\d+){1,3}(?:-[a-zA-Z0-9.-]+)?", value):
        return value.removeprefix("alpha-")
    return None


def pages(body):
    # Leave room for supplementary text and Discord's UTF-16 limits.
    while body:
        length = 0
        for index, character in enumerate(body):
            length += 2 if ord(character) > 0xFFFF else 1
            if length > 3700:
                split = max(body.rfind("\n", 0, index), body.rfind(" ", 0, index))
                split = split if split > index // 2 else index
                yield body[:split].rstrip()
                body = body[split:].lstrip()
                break
        else:
            yield body
            return


def news_messages(item):
    body = item.get("markdownBody") or item.get("body") or ""
    title = (item.get("title") or "Новости RE:CREATED")[:120]
    if body.startswith(title + "\n"):
        body = body[len(title):].lstrip()
    image = item.get("imageUrl") or ""
    for index, part in enumerate(list(pages(body)) or [""]):
        embed = {"title": title if index == 0 else f"{title} · продолжение", "color": 0xE2A04A}
        if part:
            embed["description"] = part
        if index == 0 and image.startswith("/api/launcher/news/"):
            embed["image"] = {"url": ORIGIN + image}
        yield embed


def deliver(state, token, key, embeds, version=None):
    progress = state.setdefault("progress", {})
    pinged = state.setdefault("pinged", [])
    for index, embed in enumerate(embeds):
        if index < progress.get(key, 0):
            continue
        ping = index == 0 and version is not None and version not in pinged
        payload = {
            "embeds": [embed],
            "allowed_mentions": {"parse": [], "roles": [NEWS_ROLE] if ping else []},
            "nonce": hashlib.sha256(f"{key}:{index}".encode()).hexdigest()[:24],
            "enforce_nonce": True,
        }
        if ping:
            payload["content"] = f"<@&{NEWS_ROLE}>"
        request(DISCORD, {"Authorization": f"Bot {token}"}, payload)
        if ping:
            pinged.append(version)
        progress[key] = index + 1
        save(state)


def sync(state, feed, manifest, etag, token):
    if "seen" not in state:
        if manifest is None:
            raise ValueError("Initial sync requires a release manifest")
        state.update(seen=[item["id"] for item in feed], sequence=manifest["sequence"], etag=etag)
        save(state)
        return

    for item in reversed(feed):
        key = item["id"]
        if key in state["seen"]:
            continue
        deliver(state, token, key, news_messages(item), release_version(item.get("releaseVersion")))
        state["seen"].append(key)
        state["progress"].pop(key, None)
        save(state)

    if manifest is not None and manifest["sequence"] > state["sequence"]:
        version = manifest["version"]
        normalized = release_version(version)
        key = f"release:{manifest['sequence']}"
        if normalized not in state.get("pinged", []):
            embed = {"title": f"Вышла сборка {version}", "description": "Обновление доступно в лаунчере.",
                     "color": 0xE2A04A}
            deliver(state, token, key, [embed], normalized)
            state["progress"].pop(key, None)
        state["sequence"] = manifest["sequence"]
    if etag is not None:
        state["etag"] = etag
    save(state)


def main():
    state = json.loads(STATE.read_text(encoding="utf-8")) if STATE.exists() else {}
    token_file = Path(os.environ["CREDENTIALS_DIRECTORY"]) / "discord-token"
    token = token_file.read_text(encoding="utf-8").strip()
    feed, _ = request(FEED)
    headers = {"If-None-Match": state["etag"]} if state.get("etag") else {}
    try:
        release, etag = request(RELEASE, headers)
        manifest = release["manifest"]
    except urllib.error.HTTPError as error:
        if error.code != 304:
            raise
        manifest = etag = None
    sync(state, feed, manifest, etag, token)


if __name__ == "__main__":
    main()
