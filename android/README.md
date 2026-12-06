# zlazy for Android

Rooted Android TV and phone companion for the official zapret payload.

## Requirements

- Rooted Android 8.0 or later with `su` and `iptables`.
- A kernel with NFQUEUE support. Kernel IPSet support is optional and is detected at runtime.
- Internet access for the first payload download and subsequent updates.

## Install

1. Download `zlazy-android.apk` from an Android release.
2. Install the APK and grant root access to zlazy in the root manager.
3. Open zlazy once. It downloads the official payload, tests the previous strategy first, then the remaining strategies, and starts the best fully working one.
4. Enable always-on mode in the root manager if your firmware requires it. zlazy also registers an Android boot receiver and a Magisk `service.d` hook when available.

## What it does

- Supports arm64, arm, x86 and x86_64 payloads from the official bol-van release.
- Tests strategies without a permanent VPN and preserves the selected strategy, lists and schedules.
- Supports Game Filter, IPSet when the kernel supports it, quick start, manual retest and automatic maintenance.
- Pauses interception while an Android VPN transport is active.
- Updates payload and the APK automatically with HTTPS, archive checks and SHA-256 verification. Android also requires the update to have the same package signature.

The app needs root because transparent packet interception through NFQUEUE is not available to ordinary Android applications.

## Important

- Do not run another DPI interception tool at the same time.
- Network interruptions are possible during strategy tests and updates.
- No strategy works on every provider.
- `ipset=loaded` is shown as unsupported instead of silently changing its meaning when the kernel lacks IPSet support.

## License

The original zlazy code is provided under the MIT License in `../LICENSE`. Third-party components retain their licenses in `../THIRD_PARTY_NOTICES.md`.
