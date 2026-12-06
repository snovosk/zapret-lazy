# zlazy Android 1.0.0

First rooted Android TV and phone release.

## Included

- Root-based NFQUEUE interception using the official bol-van zapret payload.
- arm64, arm, x86 and x86_64 payload selection.
- Quick start with the remembered strategy, full strategy testing and scheduled maintenance.
- Game Filter and kernel-aware IPSet handling.
- VPN pause, watchdog, boot receiver and Magisk service.d hook.
- Automatic payload and APK updates with HTTPS and SHA-256 checks.
- Dark TV and touch interface with remote-friendly controls.

## Requirements

Root access (`su`), `iptables` and a kernel with NFQUEUE support. IPSet support is optional and detected at runtime.

## Verification

The APK was built, signed, installed over Wi-Fi ADB and launched on a TCL Android TV. The interface was visually verified. Strategy execution was not tested because this particular device has no `su` or Magisk. Root access is required before interception can work.
