# JAPZ Vision Pro — V4 Preview

Native Android and Windows local CCTV monitoring, for cameras and recorders you own or are authorized to administer.

## Android
- Gold/black premium dashboard, device groups, favorites and search.
- RTSP live viewing, main/substream, 1/4/9/16 camera layout, snapshot, mute, full-screen.
- ONVIF discovery, profile import, compatible PTZ and experimental recording replay.
- Session-based last stream status and explicit RTSP port reachability check (not proof of authentication or video).
- Encrypted device storage using Android Keystore.
- Configurable stable release checker defaults to this repository; preview builds are listed separately in Releases.

## Windows preview
- Portable native Windows executable (no WAMP or emulator).
- Manual RTSP main/substream input; 1/4/9/16 video grids; search by name/group; reconnect and snapshot; manually supplied recording RTSP playback.
- Camera credentials encrypted with Windows DPAPI for the current Windows account.
- Video only; ONVIF discovery, PTZ, audio and advanced playback are not yet included in the desktop client.

## Installation and build
Open Actions for build artifacts, or Releases for preview downloads. Android is signed with the CI debug key, which can differ between builds. Do not uninstall a previously installed version unless you accept losing its locally saved camera credentials. Production upgrades require a persistent private release signing key, not a key committed to this public repository. The Windows binary is unsigned and portable, not an installer.

Local Windows build: Python 3.12, then `python -m pip install -r desktop/requirements.txt` and `python desktop/main.py`.

## Compatibility and remaining work
Use trusted LAN or VPN rather than exposing RTSP directly to the internet. No separate server is required for local viewing. RTSP/ONVIF features vary by device, codecs and firmware. 16 concurrent streams depend on hardware. EZVIZ cloud account login / proprietary QR and serial-number pairing require the official SDK, app key and authorized account. Motion alerts, two-way audio, calendar/time-range search, vendor cloud services and production signing remain pending. Neither preview is certified or tested against physical cameras by CI.
