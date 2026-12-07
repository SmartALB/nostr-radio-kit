# Nostr Radio Remote

Minimal Android remote control for a self-hosted internet radio connected to [nostr-agent-bridge](https://github.com/SmartALB/nostr-agent-bridge) over **NIP-17** (Gift Wrap) Nostr direct messages.

No inbound ports, no VPN, no web server, and no main `nsec` required.

## Features

- **End-to-end encrypted NIP-17 transport** via `org.nostrdevkit:nostr-sdk` (works on LAN and mobile networks).
- **Dedicated per-device App Key:** automatically generates its own Nostr keypair on first launch. Authorize the app's `npub` in `nostr-agent-bridge` as a low-privilege `chat` user — no admin/TOTP permissions needed.
- **Dynamic stations & speakers:** automatically fetches stations (`radio list`) and Bluetooth speakers (`radio speakers`) from the bridge and caches stations locally.
- **Ergonomic mobile controls:** Play/Stop toggle, `−`/`+` volume buttons, volume slider, preset chips (`15–80 %`), optional Android hardware volume-key support, and 1-tap speaker switching.

## Quick Setup

1. Install the APK on your Android phone.
2. Open the app → Settings (`⚙️`):
   - Paste your **Bot `npub`** and verify your relays (default: `wss://nos.lol, wss://relay.damus.io`).
   - Tap **`users add …`** to copy `users add <app-npub> chat`.
3. In your owner Nostr chat with `nostr-agent-bridge`, send the copied command and confirm with your owner TOTP code.

## Radio Plugin Text Protocol

The app communicates purely via plain NIP-17 DMs with any `radio` plugin supporting:

- `radio status` → returns running/stopped state, active station, speaker status, and `🔊 Lautstärke: <0-100> %`
- `radio list` → returns categorized stations (`Category:\n• <id> – <Name>`)
- `radio speakers` → returns speakers (`• <id> – <Name> (<MAC>) [verbunden|offline] ✓`)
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
