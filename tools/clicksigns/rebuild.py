import argparse
import hashlib
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED

# The artifact remains upstream 2.1 except for the one class from this commit.
COMMIT = "8a67e6ebe55a2b4d2e09d9fd9c3ed28676ab60f6"
BASE_SHA256 = "a416de40d03c3bf5fae0f971febaec7d27130e33009b7f4166cc7940c01783b8"
RESULT_SHA256 = "2d1adf7b3bb65ef2cfb84d98a70af403faa31390b415a785666297dbf0abaf72"
CLASS = "de/clickism/clicksigns/network/RoadSignUpdatePacket"
NOTE = (f"Upstream Clickism/ClickSigns fix {COMMIT} of December 8, 2026 on top of tagged 2.1. "
        f"Complete upstream source and build scripts: https://github.com/Clickism/ClickSigns/tree/{COMMIT} . "
        "Compiled enclosed version-specific source with javac --release 21 and NeoForge 21.1.251. All other original entries retained.")


def git_file(repo, name):
    raw = subprocess.check_output(["git", "-C", str(repo), "show", f"{COMMIT}:{name}"])
    return raw.replace(b"\r\n", b"\n").replace(b"\n", b"\r\n")


def rebuild(base, upstream, classpath, javac, output):
    import os
    if hashlib.sha256(base.read_bytes()).hexdigest() != BASE_SHA256:
        raise ValueError("Unexpected ClickSigns base archive")
    if output.exists():
        raise FileExistsError(output)
    with TemporaryDirectory() as temp:
        work = Path(temp)
        source = work / "RoadSignUpdatePacket.java"
        data = git_file(upstream, "src/main/java/" + CLASS + ".java")
        # Apply the upstream Stonecutter mapping for Minecraft 1.21.1.
        old = b"var level = player.level();"
        if data.count(old) != 1:
            raise ValueError("Unexpected upstream source")
        source.write_bytes(data.replace(old, b"var level = player.serverLevel();"))
        subprocess.run([str(javac), "-proc:none", "--release", "21", "-encoding", "UTF-8", "-cp",
                        str(base.resolve()) + os.pathsep + classpath.read_text().strip(),
                        "-d", str(work), str(source)], check=True)
        candidate = work / "candidate.jar"
        with ZipFile(base) as original, ZipFile(candidate, "w") as archive:
            for entry in original.infolist():
                payload = ((work / (CLASS + ".class")).read_bytes()
                           if entry.filename == CLASS + ".class" else original.read(entry))
                archive.writestr(entry, payload)
            for name, payload in [(source.name, source.read_bytes()), ("LICENSE.md", git_file(upstream, "LICENSE.md"))]:
                entry = ZipInfo("META-INF/clicksigns-source/" + name)
                entry.compress_type = ZIP_DEFLATED
                archive.writestr(entry, payload)
            archive.writestr(ZipInfo("META-INF/clicksigns-source/README.txt"), NOTE.encode())
        data = candidate.read_bytes()
        if hashlib.sha256(data).hexdigest() != RESULT_SHA256:
            raise ValueError("Rebuilt archive differs from the tested release")
        with output.open("xb") as target:
            target.write(data)


if __name__ == "__main__":
    p = argparse.ArgumentParser(description="Rebuild the verified Minecraft 1.21.1 ClickSigns server fix")
    for arg in ("base", "upstream", "classpath", "javac", "output"):
        p.add_argument(arg, type=Path)
    rebuild(**vars(p.parse_args()))
