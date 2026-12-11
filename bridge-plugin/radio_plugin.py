#!/usr/bin/env python3
"""Example nostr-agent-bridge plugin wrapping /usr/local/libexec/nostr-radio-control."""

from __future__ import annotations

import json
import os
import re
import subprocess
import sys
from pathlib import Path

CONTROLLER = Path("/usr/local/libexec/nostr-radio-control")

USAGE = (
    "📻 Radio-Befehle:\n"
    "• radio status – Status, Sender & Lautstärke\n"
    "• radio list – verfügbare Sender anzeigen\n"
    "• radio start [sender] – Radio starten (z. B. radio start wdr2)\n"
    "• radio stop – Radio stoppen\n"
    "• radio louder / quieter – Lautstärke ±5 %\n"
    "• radio volume <0-100> – Lautstärke direkt setzen\n"
    "• radio speakers – Lautsprecher anzeigen\n"
    "• radio speaker <name> – Lautsprecher wechseln\n"
    "• radio disconnect [name] – Bluetooth-Lautsprecher trennen\n"
    "• radio scan – nach neuen Bluetooth-Geräten suchen\n"
    "• radio pair <MAC> [Name] – Bluetooth-Lautsprecher koppeln\n"
    "• radio unpair <name> – Lautsprecher entfernen"
)


def parse_command(raw_args: str) -> list[str] | None:
    text = raw_args.strip()
    if not text:
        return ["status"]
    parts = text.split()
    cmd = parts[0].casefold()
    rest = " ".join(parts[1:]).strip()

    if cmd in {"help", "hilfe", "?"}:
        return None
    if cmd in {"status"} and not rest:
        return ["status"]
    if cmd in {"list", "liste", "sender", "stations"} and not rest:
        return ["list"]
    if cmd in {"stop", "aus", "off"} and not rest:
        return ["stop"]
    if cmd in {"louder", "lauter", "+"} and not rest:
        return ["louder"]
    if cmd in {"quieter", "leiser", "-"} and not rest:
        return ["quieter"]
    if cmd in {"start", "an", "on", "play"}:
        return ["start", rest] if rest else ["start"]
    if cmd in {"volume", "vol", "lautstärke", "lautstaerke"} and rest:
        return ["volume", rest]
    if cmd in {"speakers", "lautsprecher", "boxen"} and not rest:
        return ["speakers"]
    if cmd in {"speaker", "box"}:
        return ["speaker", rest] if rest else ["speakers"]
    if cmd in {"disconnect", "trennen"}:
        return ["disconnect", rest] if rest else ["disconnect"]
    if cmd in {"scan", "suche", "search"} and not rest:
        return ["scan"]
    if cmd in {"pair", "koppeln"} and rest:
        return ["pair", rest]
    if cmd in {"unpair", "remove", "entfernen"} and rest:
        return ["unpair", rest]
    return ["start", text]


def read_current_volume_percent() -> int | None:
    runtime_dir = os.environ.get("XDG_RUNTIME_DIR") or f"/run/user/{os.getuid()}"
    env = {
        **os.environ,
        "XDG_RUNTIME_DIR": runtime_dir,
        "DBUS_SESSION_BUS_ADDRESS": os.environ.get("DBUS_SESSION_BUS_ADDRESS") or f"unix:path={runtime_dir}/bus",
    }
    try:
        proc = subprocess.run(
            ["wpctl", "get-volume", "@DEFAULT_AUDIO_SINK@"],
            capture_output=True,
            text=True,
            timeout=3,
            env=env,
            check=False,
        )
        match = re.search(r"Volume:\s*([0-9]+(?:\.[0-9]+)?)", proc.stdout or "")
        if match:
            return max(0, min(100, round(float(match.group(1)) * 100)))
    except Exception:
        return None
    return None


def emit(payload: dict[str, str]) -> int:
    print(json.dumps(payload, ensure_ascii=False))
    return 0


def main() -> int:
    try:
        envelope = json.loads(sys.stdin.read() or "{}")
    except json.JSONDecodeError:
        return emit({"error": "Invalid JSON input."})

    if not CONTROLLER.is_file():
        return emit({"error": f"Radio controller not found: {CONTROLLER}"})

    raw_args = str(envelope.get("args") or "")
    argv = parse_command(raw_args)
    if argv is None:
        return emit({"response": USAGE})

    cmd_timeout = 40 if argv[0] in {"scan", "pair"} else 25
    try:
        proc = subprocess.run(
            [str(CONTROLLER), *argv],
            capture_output=True,
            text=True,
            timeout=cmd_timeout,
            check=False,
        )
    except subprocess.TimeoutExpired:
        return emit({"error": "Radio command timed out."})
    except OSError as exc:
        return emit({"error": f"Failed to run radio controller: {exc}"})

    output = (proc.stdout or "").strip()
    err = (proc.stderr or "").strip()

    if proc.returncode == 0 and output and argv[0] in {"status", "start", "speaker"} and "Lautstärke:" not in output:
        vol = read_current_volume_percent()
        if vol is not None:
            output = f"{output}\n🔊 Lautstärke: {vol} %"

    if proc.returncode in (0, 20) and output:
        return emit({"response": output})
    if output:
        return emit({"response": output})
    if err:
        return emit({"error": err})
    return emit({"error": f"Radio command failed (exit {proc.returncode})."})


if __name__ == "__main__":
    raise SystemExit(main())
