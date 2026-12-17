# ZYRO VPN

Android VPN client (Kotlin, Jetpack Compose, `VpnService`) using **sing-box / libbox** as the engine.

## Build
CI (`.github/workflows/android.yml`) builds libbox.aar from sing-box `v1.11.4` (Go + gomobile + NDK), runs unit tests,
and builds the debug APK (artifact `zyro-debug-apk`). Release APK is built only if the secrets
`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` exist.

Local build: put a libbox.aar built from sing-box in `app/libs/`, then `./gradlew assembleDebug`.
If `gradlew` is missing: `gradle wrapper --gradle-version 8.9` and commit the generated files.

## Features
- Protocols via sing-box: VLESS, VMess, Trojan, Shadowsocks, SOCKS5, HTTP; TCP/WS/gRPC/HTTPUpgrade, TLS, REALITY
- Import: clipboard, QR (Google code scanner), URL/subscription, file, manual; edit/delete/select/export/test
- Real traffic counters (kernel UID counters), ping through the tunnel, duration
- Mode A proxy sharing: HTTP + SOCKS5 on 8080 / 10000, optional generated login
- Mode B full hotspot: root only, policy routing + iptables NAT, reports "forwarding" only after packet counters prove it
- Settings: auto connect, auto reconnect, boot start, DNS, IPv6, MTU, LAN bypass, theme

## Known limits
- Full hotspot (Mode B) is impossible without root on stock Android.
- Counters are on-the-wire bytes of the app UID (include protocol overhead).
- In-app language switching is not implemented.
- Not yet compiled or run on a device by the author of this scaffold: expect to fix libbox API mismatches on first build.
