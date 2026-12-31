"""Group adjacent Minecraft targets only when their shipped code and dependencies match."""

import argparse
import hashlib
import json
import re
import shutil
import tomllib
from itertools import groupby
from pathlib import Path
from zipfile import ZipFile


ROOT = Path(__file__).resolve().parents[1]


def bounds(loader, value):
    pattern = r">=([0-9.]+) <([0-9.]+)" if loader == "fabric" else r"\[([0-9.]+),([0-9.]+)\)"
    match = re.fullmatch(pattern, value)
    if not match:
        raise ValueError(f"Unexpected {loader} Minecraft range {value}")
    return match.groups()


def metadata(loader, data, release):
    if loader == "fabric":
        mod = json.loads(data)
        game_range = mod["depends"]["minecraft"]
    else:
        descriptor = tomllib.loads(data.decode())
        mod = descriptor["mods"][0]
        game_range, = (d["versionRange"] for d in descriptor["dependencies"]["occlude"]
                       if d["modId"] == "minecraft")
    if mod["version"] != release or mod.get("id", mod.get("modId")) != "occlude":
        raise ValueError("Unexpected mod ID or release version")
    return game_range


def descriptor(loader):
    return "fabric.mod.json" if loader == "fabric" else "META-INF/neoforge.mods.toml"


def fingerprint(path, loader, game, release, expected_range):
    # Gradle names Kotlin modules after the per-version archive. Normalize the exact
    # length-prefixed UTF-8 module name for comparison only. Never rewrite bytecode.
    module = f"org.endera:occlude-{loader}-mc{game}"
    marker = len(module).to_bytes(2, "big") + module.encode()
    entries = {}
    with ZipFile(path) as jar:
        info = descriptor(loader)
        if metadata(loader, jar.read(info), release) != expected_range:
            raise ValueError(f"Wrong Minecraft range in {path}")
        for entry in jar.infolist():
            if entry.is_dir():
                continue
            name, data = entry.filename, jar.read(entry)
            if name == info:
                # Loom may JSON-escape comparison operators.
                if loader == "fabric":
                    data = json.dumps(json.loads(data), sort_keys=True).encode()
                data = data.replace(expected_range.encode(), b"<minecraft-range>", 1)
            elif name == "META-INF/MANIFEST.MF":
                data = data.replace(f"Fabric-Minecraft-Version: {game}\r\n".encode(), b"")
            elif name == f"META-INF/{module.replace(':', '_')}.kotlin_module":
                name = "META-INF/occlude.kotlin_module"
            elif name.endswith(".class"):
                data = data.replace(marker, b"\x00\x07occlude")
            if name in entries:
                raise ValueError(f"Duplicate JAR entry {name} in {path}")
            entries[name] = hashlib.sha256(data).digest()
    return entries


def write_group(loader, release, targets, output):
    games = [row[0] for row in targets]
    source = targets[0][2]
    if len(games) == 1:
        destination = output / source.name
        shutil.copyfile(source, destination)
    else:
        destination = output / f"occlude-{loader}-mc{games[0]}-{games[-1]}-{release}.jar"
        last_upper = bounds(loader, targets[-1][1])[1]
        merged = (f">={games[0]} <{last_upper}" if loader == "fabric"
                  else f"[{games[0]},{last_upper})")
        with ZipFile(source) as jar, ZipFile(destination, "w") as out:
            for entry in jar.infolist():
                data = jar.read(entry)
                if entry.filename == descriptor(loader):
                    if loader == "fabric":
                        obj = json.loads(data)
                        obj["depends"]["minecraft"] = merged
                        data = json.dumps(obj, separators=(",", ":")).encode()
                    else:
                        data = data.replace(targets[0][1].encode(), merged.encode(), 1)
                out.writestr(entry, data)
        if fingerprint(destination, loader, games[0], release, merged) != targets[0][3]:
            raise ValueError(f"Unexpected changes in {destination}")
    return {"loader": loader, "game_versions": games, "file": destination.name}


def group_loader(loader, release, output):
    files = (ROOT / loader).glob("*/gradle.properties")
    targets = []
    for file in sorted(files, key=lambda p: tuple(map(int, p.parent.name.split(".")))):
        game = file.parent.name
        value, = (line.split("=", 1)[1] for line in file.read_text().splitlines()
                  if line.startswith("minecraft_range="))
        if bounds(loader, value)[0] != game or targets and bounds(loader, targets[-1][1])[1] != game:
            raise ValueError(f"Non-contiguous {loader} range at {game}")
        path = file.parent / "build" / "libs" / f"occlude-{loader}-mc{game}-{release}.jar"
        targets.append((game, value, path, fingerprint(path, loader, game, release, value)))
    if not targets:
        raise ValueError(f"No {loader} targets")
    return [write_group(loader, release, list(group), output)
            for _, group in groupby(targets, key=lambda row: row[3])]


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("release")
    parser.add_argument("loader", choices=["fabric", "neoforge"])
    args = parser.parse_args()
    if not re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+", args.release):
        parser.error("Expected a release like 1.1.0")
    folder = ROOT / "build" / "releases" / args.release
    folder.mkdir(parents=True, exist_ok=True)
    index = group_loader(args.loader, args.release, folder)
    (folder / f"{args.loader}.json").write_text(json.dumps(index, indent=2) + "\n")
    for item in index:
        print(item["file"], ", ".join(item["game_versions"]))
