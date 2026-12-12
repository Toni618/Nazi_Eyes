# Nazi_Eyes — EYE//MESH (Android)

A local-first Android messenger prototype with a dark, fictional horror interface and a single-eye app mark.

## Included

- Nearby Connections peer discovery using the phone's built-in Bluetooth / BLE / Wi-Fi radios.
- Multi-peer group text rooms with store-and-forward gossip (message IDs, duplicate suppression and a hop limit).
- Local SQLite message history; message bodies are encrypted at rest with an AES-256-GCM key held by Android Keystore.
- Nearby connection encryption and a manual authentication-token comparison before accepting a peer.
- One-to-one voice calls between directly connected peers (experimental; requires microphone permission).
- Iran International public RSS headlines; successful downloads are cached in SQLite and remain readable offline.
- No account, no contact scraping, no hidden upload endpoint, no root/Xposed requirement, and no custom analytics code.

## Important limits

- Offline reach is radio range / the connected peer graph, not city-to-city unlimited coverage. More devices can relay text messages only while a connected path exists. There is no magic long-distance radio in a phone.
- Voice calls are direct-peer only; audio is not routed through the text mesh.
- Google Play services is required for Nearby Connections. Build-time dependency downloads require internet. Nearby SDK diagnostics/usage metrics are governed by Google Play services and the Android device's Usage & diagnostics settings.
- Nearby encrypts each device-to-device connection. This project does not claim Signal Protocol end-to-end encryption across relaying peers. A relay node can see a message it forwards. Do not use it for highly sensitive communication.
- RSS content is public news metadata fetched from `https://www.iranintl.com/feed`; the feed provider receives the normal network request when refresh is used.
- This is Android-only. It does not include Windows, Xposed, OpenSSL pinning, a secret server, or stealth collection.

## Build

The phone only needs Git, GitHub CLI (`gh`) and OpenSSL.

GitHub Actions builds the signed APK and attaches it directly to a GitHub Release (no artifacts or cache). No local Android SDK is needed.
