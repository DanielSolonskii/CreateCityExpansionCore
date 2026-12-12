"""Refresh linked players' saved Minecraft play time on the game host."""
import json
import os
from pathlib import Path
import subprocess
from uuid import UUID

stats = Path("/opt/create-server/minecraft/world/stats")
psql = ["runuser", "-u", "postgres", "--", "psql", "-XAt", "-v", "ON_ERROR_STOP=1", "-d", "create_server"]
owners = subprocess.check_output(psql + ["-c", "select minecraft_uuid from minecraft_identity"], text=True)
rows = []
for owner in owners.splitlines():
    identifier = UUID(owner)
    path = stats / f"{identifier}.json"
    try:
        with os.fdopen(os.open(path, os.O_RDONLY | os.O_NOFOLLOW)) as source:
            stamp = os.fstat(source.fileno()).st_mtime_ns
            ticks = json.load(source)["stats"]["minecraft:custom"]["minecraft:play_time"]
            if stamp != os.fstat(source.fileno()).st_mtime_ns:
                continue
    except (FileNotFoundError, KeyError, json.JSONDecodeError):
        continue
    if type(ticks) is int and 0 <= ticks <= 2147483647:
        rows.append(f"('{identifier}'::uuid,{ticks},to_timestamp({stamp}/1000000000.0))")

if rows:
    subprocess.run(psql, input="""
        INSERT INTO companion_profile(minecraft_uuid,play_ticks,stats_observed_at,about,observed_at)
        SELECT id,ticks,stamp,'',stamp FROM (VALUES """ + ",".join(rows) + """) AS saved(id,ticks,stamp)
        ON CONFLICT(minecraft_uuid) DO UPDATE SET play_ticks=excluded.play_ticks,
            stats_observed_at=excluded.stats_observed_at
        WHERE companion_profile.stats_observed_at IS NULL
           OR companion_profile.stats_observed_at < excluded.stats_observed_at;
    """, text=True, check=True)
