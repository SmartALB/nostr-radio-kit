# Nostr Radio Remote

Minimal Android remote control for a self-hosted internet radio connected to [nostr-agent-bridge](https://github.com/SmartALB/nostr-agent-bridge) over **NIP-17** (Gift Wrap) Nostr direct messages.

No inbound ports, no VPN, no web server, and no main `nsec` required — works seamlessly on your home Wi-Fi and on mobile networks.

<p align="center">
  <img src="docs/screenshots/main-screen.png" width="280" alt="Nostr Radio main screen" />
  &nbsp;&nbsp;&nbsp;&nbsp;
  <img src="docs/screenshots/settings-dialog.png" width="280" alt="Nostr Radio settings dialog" />
</p>

## Prerequisites

Before using this app, make sure the following pieces are in place:

1. **Android phone:**
   - **Android 8.0+ (API 26)** or newer.
   - Internet access to your configured Nostr relays (e.g. `wss://nos.lol`, `wss://relay.damus.io`).
   - Sideloading enabled ("Install unknown apps") if installing the APK directly.
2. **Self-hosted bridge (`nostr-agent-bridge`):**
   - A running instance of [SmartALB/nostr-agent-bridge](https://github.com/SmartALB/nostr-agent-bridge) (commit `17b0181` or newer so registered `chat` users can invoke non-TOTP plugins directly).
   - At least one shared NIP-17 relay configured on both the bridge and the app.
3. **Enabled `radio` plugin on the bridge:**
   - A `radio` plugin installed under `~/.config/nostr-agent-bridge/plugins/radio/` with `"requires_totp": false` and enabled via `plugins enable radio` (see [`bridge-plugin/`](bridge-plugin/)).
   - On Linux / Raspberry Pi, the example plugin wraps a local Bluetooth/PipeWire/mpv radio controller (`bluetoothctl`, `wpctl`, `mpv`), though any backend that implements the simple text protocol below works out of the box.
4. **Owner authorization (once per phone):**
   - Each phone automatically generates its own dedicated Nostr keypair on first launch.
   - The bridge owner must authorize the app's public key (`npub`) once as a `chat` member (`users add <app-npub> chat` + owner TOTP). No admin rights or main `nsec` are ever needed on the phone.

## Features

- **End-to-end encrypted NIP-17 transport** via `org.nostrdevkit:nostr-sdk`.
- **Dedicated per-device App Key:** safe to install on family/household phones with least-privilege `chat` access.
- **Dynamic stations & speakers:** automatically fetches stations (`radio list`) and Bluetooth speakers (`radio speakers`) from the bridge on connect/refresh, with local caching.
- **Ergonomic mobile controls:** Play/Stop toggle button, `−`/`+` volume buttons, live volume slider, preset chips (`15–80 %`), optional Android hardware volume-key binding, and 1-tap speaker switching.

## Quick Setup (Phone)

1. Install the APK on your Android phone.
2. Open the app → Settings (`⚙️` opens automatically on first launch):
   - Enter your **Bot `npub`** and verify your relays (default: `wss://nos.lol, wss://relay.damus.io`).
   - Tap **`Speichern`**.
   - Tap **`users add …`** to copy `users add <app-npub> chat` to the clipboard.
3. In your owner Nostr chat with `nostr-agent-bridge`, send the copied command and confirm with your 6-digit owner TOTP code.
4. Tap 🔄 in the app — status, speakers, volume, and stations sync automatically.

## Host Plugin Setup (`bridge-plugin/`)

This repository includes an anonymized example plugin in [`bridge-plugin/`](bridge-plugin/):

- `bridge-plugin/plugin.json` — manifest for `~/.config/nostr-agent-bridge/plugins/radio/plugin.json`
- `bridge-plugin/radio_plugin.py` — JSON stdin/stdout bridge plugin wrapper (`chmod 755`)
- `bridge-plugin/speakers.example.json` — example multi-speaker configuration (`/etc/nostr-radio/speakers.json`)

After placing `plugin.json` and `radio_plugin.py` in `~/.config/nostr-agent-bridge/plugins/radio/`, enable it live from your owner Nostr chat:

```text
plugins enable radio
```

## Radio Plugin Text Protocol

The app is backend-agnostic and communicates purely via NIP-17 DMs with any `radio` plugin supporting:

- `radio status` → returns running/stopped state, active station, speaker status, and `🔊 Lautstärke: <0-100> %`
- `radio list` → returns categorized stations:
  ```text
  📻 Verfügbare Sender

  Regional:
  • station_id – Station Name
  ```
- `radio speakers` → returns configured speakers:
  ```text
  🔊 Konfigurierte Lautsprecher:
  • livingroom – Living Room Speaker (AA:BB:CC:11:22:33) [verbunden] ✓
  • kitchen – Kitchen Speaker (AA:BB:CC:44:55:66) [offline]
  ```
- `radio start <id>` / `radio stop`
- `radio louder` / `radio quieter` / `radio volume <0-100>`
- `radio speaker <id>`

## Building from Source

Requires JDK 17/21 and Android SDK (API 35):

```bash
gradle :app:assembleDebug
```

## License

AGPL-3.0-only (same license as `nostr-agent-bridge`).
