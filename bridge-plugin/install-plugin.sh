#!/usr/bin/env bash
# SPDX-License-Identifier: AGPL-3.0-only
set -euo pipefail

SRC="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)"
PLUGIN_DIR="${XDG_CONFIG_HOME:-$HOME/.config}/nostr-agent-bridge/plugins/radio"
UNIT_DIR="${XDG_CONFIG_HOME:-$HOME/.config}/systemd/user"

install -d -m 0755 "$PLUGIN_DIR" "$UNIT_DIR"
install -m 0644 "$SRC/plugin.json" "$PLUGIN_DIR/plugin.json"
install -m 0755 "$SRC/radio_plugin.py" "$PLUGIN_DIR/radio_plugin.py"
install -m 0644 "$SRC/nostr-radio.service" "$UNIT_DIR/nostr-radio.service"
systemctl --user daemon-reload

echo "Installed bridge plugin and user service."
echo
echo "Next steps (requires sudo once for the system controller & JSON configs):"
echo "  sudo install -d -m 0755 /usr/local/libexec /etc/nostr-radio"
echo "  sudo install -m 0755 \"$SRC/nostr-radio-control\" /usr/local/libexec/nostr-radio-control"
echo "  sudo install -m 0644 \"$SRC/speakers.example.json\" /etc/nostr-radio/speakers.json"
echo "  sudo install -m 0644 \"$SRC/stations.example.json\" /etc/nostr-radio/stations.json"
echo "  sudo \$EDITOR /etc/nostr-radio/speakers.json"
echo "  sudo \$EDITOR /etc/nostr-radio/stations.json"
echo
echo "Then enable the plugin in your owner Nostr chat:"
echo "  plugins enable radio"
