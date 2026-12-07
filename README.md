# Nostr Radio Kit

Complete self-hosted internet radio kit for Linux / Raspberry Pi + Android, controlled end-to-end encrypted over **Nostr NIP-17** (Gift Wrap) — either via [nostr-agent-bridge](https://github.com/SmartALB/nostr-agent-bridge) or using the included **standalone** daemon.

No inbound ports, no VPN, no local web server, and no main `nsec` required — works seamlessly on your home Wi-Fi and on mobile networks.

<p align="center">
  <img src="docs/screenshots/main-screen.png" width="280" alt="Nostr Radio main screen" />
  &nbsp;&nbsp;&nbsp;&nbsp;
  <img src="docs/screenshots/settings-dialog.png" width="280" alt="Nostr Radio settings dialog" />
</p>

## What's in this Kit

- **[`app/`](app/)** — Minimal Kotlin / Jetpack Compose Android remote control + 4×1 home screen widget (`org.nostrdevkit:nostr-sdk`, English & German).
- **[`bridge-plugin/`](bridge-plugin/)** — `nostr-agent-bridge` plugin, multi-speaker Bluetooth/PipeWire/`mpv` controller (`nostr-radio-control`), `systemd --user` service, and installer script.
- **[`standalone/`](standalone/)** — Optional minimal NIP-17 Nostr daemon (~180 lines of Python) to run the radio **without** `nostr-agent-bridge` or any AI agent.

## Prerequisites

1. **Linux / Raspberry Pi host:**
   - Either [SmartALB/nostr-agent-bridge](https://github.com/SmartALB/nostr-agent-bridge) (commit `17b0181` or newer so registered `chat` members can run non-TOTP plugins directly) **or** the included [`standalone/`](standalone/) NIP-17 daemon (no AI agent required).
   - `python3`, `mpv`, PipeWire (`wpctl`), and BlueZ (`bluetoothctl`) with one or more Bluetooth speakers paired (`bluetoothctl pair` / `trust`).
2. **Android smartphone:**
   - **Android 8.0+ (API 26)** or newer.
   - Internet access to at least one Nostr relay shared with your bridge (e.g. `wss://nos.lol`, `wss://relay.damus.io`).
   - Sideloading enabled ("Install unknown apps") when installing the APK directly.

## Part 1 — Host Setup (Raspberry Pi / Linux)

```bash
git clone https://github.com/SmartALB/nostr-radio-kit.git
cd nostr-radio-kit/bridge-plugin
./install-plugin.sh
```

Then install the system controller and configure your Bluetooth speaker(s) and radio stations in `/etc/nostr-radio/`:

```bash
sudo install -d -m 0755 /usr/local/libexec /etc/nostr-radio
sudo install -m 0755 nostr-radio-control /usr/local/libexec/nostr-radio-control
sudo install -m 0644 speakers.example.json /etc/nostr-radio/speakers.json
sudo install -m 0644 stations.example.json /etc/nostr-radio/stations.json
sudo $EDITOR /etc/nostr-radio/speakers.json
sudo $EDITOR /etc/nostr-radio/stations.json
```

*(No Python edits needed — both speakers and stations are pure JSON files, and the Android app loads them dynamically on connect or refresh.)*

Finally, choose how you want to expose the radio over NIP-17:

### Option A — With `nostr-agent-bridge` (recommended if you already run the bridge)

Enable the `radio` plugin live from your owner Nostr chat:

```text
plugins enable radio
```

### Option B — Standalone (no `nostr-agent-bridge` / no AI agent needed)

```bash
cd ~/nostr-radio-kit/standalone
python3 -m venv .venv
.venv/bin/pip install -r requirements.txt

install -d -m 0700 ~/.config/nostr-radio
install -m 0600 nostr-radio-daemon.env.example ~/.config/nostr-radio/daemon.env
# Generate a dedicated bot keypair and add your phone's app npub to NOSTR_ALLOWED_PUBKEYS:
$EDITOR ~/.config/nostr-radio/daemon.env

install -m 0644 nostr-radio-daemon.service ~/.config/systemd/user/nostr-radio-daemon.service
systemctl --user daemon-reload
systemctl --user enable --now nostr-radio-daemon.service
```

## Part 2 — Smartphone Setup (Android App)

1. Download and install the latest signed APK from [GitHub Releases](https://github.com/SmartALB/nostr-radio-kit/releases/latest) (or build it from source below).
2. Open **Nostr Radio** → Settings (`⚙️` opens automatically on first launch):
   - Paste your **Bot `npub`** and verify your relays.
   - Tap **`Save`**.
   - Authorize the phone's generated **App `npub`**:
     - **With `nostr-agent-bridge` (Option A):** tap **`users add …`**, send the copied command in your owner Nostr chat, and confirm with your 6-digit owner TOTP code.
     - **Standalone (Option B):** tap **`npub`** and add it to `NOSTR_ALLOWED_PUBKEYS` in `~/.config/nostr-radio/daemon.env`, then restart `nostr-radio-daemon.service`.
3. Tap 🔄 in the app — status, speakers, live volume, and stations sync automatically.

> **Security:** Every phone generates its own dedicated Nostr keypair on first launch. Granting it the `chat` role allows radio playback/volume/speaker control without any admin or shell access, and without ever putting your owner `nsec` on household phones.

## Features

- **Play / Stop toggle** with live running status and active station highlight.
- **Multi-speaker switching:** shows all configured Bluetooth speakers with live connected/offline indicators and 1-tap switching (cleanly disconnects the previous A2DP speaker before connecting the next).
- **Synchronized volume control:** `−`/`+` buttons, slider, preset chips (`15–80 %`), optional Android hardware volume keys, and automatic volume sync on status/start/speaker switch.
- **Dynamic stations & speakers:** fetched live over NIP-17 via `radio list` and `radio speakers`.
- **4×1 Android Home Screen Widget:** direct `▶`, `■`, `−`, `+` controls with zero background battery drain (one-shot NIP-17 on tap).
- **Localized UI:** English default + automatic German (`values-de`) based on Android system language, with bilingual reply parsing.

## Radio Plugin Text Protocol

Any custom backend implementing this plain NIP-17 text protocol works with the Android app:

- `radio status` → state, active station, speaker status, and `🔊 Lautstärke: <0-100> %`
- `radio list` → categorized stations (`Category:\n• <id> – <Name>`)
- `radio speakers` → speakers (`• <id> – <Name> (<MAC>) [verbunden|offline] ✓`)
- `radio start <id>` / `radio stop`
- `radio louder` / `radio quieter` / `radio volume <0-100>`
- `radio speaker <id>`

## Building the Android APK from Source

Requires JDK 17/21 and Android SDK (API 35):

```bash
./gradlew testDebugUnitTest assembleDebug
```

To build a signed release APK locally, provide your private keystore via environment variables (never commit keystores to git):

```bash
KEYSTORE_PATH=~/.config/nostr-radio-kit/release.jks \
KEYSTORE_PASSWORD=... \
KEY_ALIAS=nostr-radio-release \
KEY_PASSWORD=... \
./gradlew assembleRelease
```

## License

AGPL-3.0-only (same license as `nostr-agent-bridge`).
