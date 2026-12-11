# X Mic Wire Protocol (`XMIC v1`)

X Mic uses a simple, low-overhead binary framing protocol over **UDP** (lowest latency on Wi-Fi) or **TCP** (reliable, ideal for USB `adb forward` or lossy Wi-Fi).

## Ports
- **Audio Stream (UDP & TCP):** `5155` (configurable)
- **LAN Auto-Discovery (UDP Broadcast):** `5156`

## Auto-Discovery Packet (UDP `5156`)
Both the Android app (when broadcasting presence) and the PC receiver (when scanning) exchange JSON beacons:

```json
{
  "app": "xmic",
  "version": 1,
  "role": "sender",
  "deviceName": "Pixel 8",
  "port": 5155,
  "sampleRate": 48000,
  "channels": 1
}
```

When `role` is `"receiver"`, the PC is announcing itself so the phone can show a 1-tap connect button. When `role` is `"sender"`, the phone is announcing itself so the PC can auto-connect.

## Audio Frame Format (UDP `5155` / TCP `5155`)

Each packet has an **16-byte little-endian header** followed by **16-bit signed PCM (`PCM_16BIT`)** samples:

| Offset | Size | Type | Description |
|--------|------|------|-------------|
| `0` | 4 | `char[4]` | Magic bytes `"XMIC"` (`0x58, 0x4D, 0x49, 0x43`) |
| `4` | 1 | `uint8` | Protocol version (`1`) |
| `5` | 1 | `uint8` | Flags (`bit 0`: muted, `bit 1`: gate open / voice active) |
| `6` | 2 | `uint16` | Sample rate in Hz divided by 10 (e.g. `4800` = `48000 Hz`, `4410` = `44100 Hz`) |
| `8` | 4 | `uint32` | Sequence number (monotonically increasing per frame) |
| `12` | 2 | `int16` | Peak/RMS level in dBFS * 100 (e.g., `-2450` = `-24.50 dBFS`) |
| `14` | 2 | `uint16` | Payload byte length `N` (must be even for 16-bit PCM) |
| `16` | `N` | `int16[]` | Little-endian 16-bit mono PCM audio samples |
