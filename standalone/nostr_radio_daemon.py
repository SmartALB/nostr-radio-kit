#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-only
"""Minimal standalone NIP-17 Nostr daemon for Nostr Radio Kit (no nostr-agent-bridge required)."""

from __future__ import annotations

import asyncio
import json
import logging
import os
import signal
import subprocess
import sys
import time
from datetime import timedelta
from pathlib import Path

import nostr_sdk as ns

logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s [%(levelname)s] %(message)s",
    datefmt="%Y-%m-%d %H:%M:%S",
)
log = logging.getLogger("nostr-radio-daemon")

DEFAULT_ENV_FILE = Path.home() / ".config" / "nostr-radio" / "daemon.env"
DEFAULT_PLUGIN_BIN = Path(__file__).resolve().parent.parent / "bridge-plugin" / "radio_plugin.py"
DEFAULT_RELAYS = "wss://nos.lol,wss://relay.damus.io"


def load_env_file(path: Path) -> None:
    if not path.is_file():
        return
    for raw_line in path.read_text(encoding="utf-8").splitlines():
        line = raw_line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        os.environ.setdefault(key.strip(), value.strip().strip('"').strip("'"))


def parse_allowed_pubkeys(raw: str) -> set[str]:
    allowed: set[str] = set()
    for token in raw.replace("\n", ",").split(","):
        t = token.strip()
        if not t:
            continue
        allowed.add(ns.PublicKey.parse(t).to_hex())
    return allowed


def run_radio_plugin(plugin_bin: Path, trigger: str, args: str, request_id: str) -> str:
    envelope = json.dumps(
        {
            "plugin": "radio",
            "trigger": trigger,
            "args": args,
            "request_id": request_id,
            "admin_approved": False,
        }
    )
    try:
        proc = subprocess.run(
            [str(plugin_bin)],
            input=envelope,
            capture_output=True,
            text=True,
            timeout=45,
            check=False,
        )
    except subprocess.TimeoutExpired:
        return "❌ Radio command timed out."
    except OSError as exc:
        return f"❌ Could not start radio plugin: {exc}"

    raw_out = (proc.stdout or "").strip()
    if raw_out:
        try:
            payload = json.loads(raw_out)
            if isinstance(payload, dict):
                if payload.get("response"):
                    return str(payload["response"])
                if payload.get("error"):
                    return f"❌ {payload['error']}"
        except json.JSONDecodeError:
            return raw_out
    err = (proc.stderr or "").strip()
    return f"❌ {err}" if err else "❌ Radio plugin returned no output."


async def send_nip17_reply(client: ns.Client, keys: ns.Keys, recipient: ns.PublicKey, text: str) -> None:
    rumor = (
        ns.EventBuilder(ns.Kind(14), text)
        .tags([ns.Tag.public_key(recipient)])
        .finalize_unsigned(keys.public_key())
    )
    gw = ns.nip59_make_gift_wrap(keys, recipient, rumor)
    await asyncio.wait_for(client.send_event(gw, ok_timeout=timedelta(seconds=8)), timeout=12)


async def main_async() -> int:
    env_file = Path(os.environ.get("NOSTR_RADIO_ENV_FILE", str(DEFAULT_ENV_FILE))).expanduser()
    load_env_file(env_file)

    bot_nsec = os.environ.get("NOSTR_BOT_NSEC", "").strip()
    if not bot_nsec:
        log.error("NOSTR_BOT_NSEC is required (set in %s or environment).", env_file)
        return 1

    keys = ns.Keys.parse(bot_nsec)
    allowed = parse_allowed_pubkeys(os.environ.get("NOSTR_ALLOWED_PUBKEYS", ""))
    if not allowed:
        log.error("NOSTR_ALLOWED_PUBKEYS must contain at least one authorized npub.")
        return 1

    relays = [
        r.strip()
        for r in os.environ.get("NOSTR_RELAYS", DEFAULT_RELAYS).split(",")
        if r.strip().startswith(("wss://", "ws://"))
    ]
    plugin_bin = Path(os.environ.get("NOSTR_RADIO_PLUGIN_BIN", str(DEFAULT_PLUGIN_BIN))).expanduser()
    if not plugin_bin.is_file():
        log.error("Radio plugin executable not found: %s", plugin_bin)
        return 1

    client = ns.Client()
    for url in relays:
        await client.add_relay(ns.RelayUrl.parse(url))
    await client.connect(timedelta(seconds=6))

    # Publish NIP-17 DM relay list (kind:10050).
    try:
        dm_tags = [ns.Tag.parse(["relay", url]) for url in relays]
        ev10050 = ns.EventBuilder(ns.Kind(10050), "").tags(dm_tags).finalize(keys)
        await asyncio.wait_for(client.send_event(ev10050, ok_timeout=timedelta(seconds=8)), timeout=10)
    except Exception as exc:
        log.warning("Could not publish kind:10050 DM relay list: %s", exc)

    started_at = int(time.time()) - 5
    since_ts = ns.Timestamp.from_secs(max(0, int(time.time()) - 172_800))
    filt = ns.Filter().kind(ns.Kind(1059)).pubkey(keys.public_key()).since(since_ts)
    await client.subscribe(ns.ReqTarget.auto([filt]))

    log.info(
        "Standalone Nostr Radio daemon listening | Bot: %s… | Allowed users: %d | Relays: %d",
        keys.public_key().to_bech32()[:16],
        len(allowed),
        len(relays),
    )

    stop_event = asyncio.Event()
    loop = asyncio.get_running_loop()
    for sig in (signal.SIGINT, signal.SIGTERM):
        loop.add_signal_handler(sig, stop_event.set)

    seen_ids: set[str] = set()
    notifications = client.notifications()

    async def process_notifications() -> None:
        while not stop_event.is_set():
            notif = await notifications.next()
            if notif is None:
                break
            if not notif.is_new_event():
                continue
            event = notif.event
            event_id = event.id().to_hex()
            if event_id in seen_ids:
                continue
            seen_ids.add(event_id)
            if len(seen_ids) > 2048:
                seen_ids.clear()

            try:
                unwrapped = ns.UnwrappedGift.from_gift_wrap(keys, event)
            except Exception:
                continue

            sender = unwrapped.sender()
            if sender.to_hex() not in allowed:
                log.warning("Ignored unauthorized pubkey %s…", sender.to_bech32()[:16])
                continue

            rumor = unwrapped.rumor()
            if rumor.kind().as_u16() != 14:
                continue
            if rumor.created_at().as_secs() < started_at:
                continue

            text = rumor.content().strip()
            parts = text.split(None, 1)
            if not parts:
                continue
            trigger = parts[0].casefold()
            if trigger not in {"radio", "/radio"}:
                continue
            args = parts[1].strip() if len(parts) > 1 else ""

            reply = await asyncio.to_thread(run_radio_plugin, plugin_bin, trigger, args, event_id)
            try:
                await send_nip17_reply(client, keys, sender, reply)
                log.info("Handled '%s %s' for %s…", trigger, args or "status", sender.to_bech32()[:16])
            except Exception as exc:
                log.warning("Failed to send NIP-17 reply: %s", exc)

    worker = asyncio.create_task(process_notifications())
    await stop_event.wait()
    worker.cancel()
    await client.shutdown()
    return 0


if __name__ == "__main__":
    raise SystemExit(asyncio.run(main_async()))
