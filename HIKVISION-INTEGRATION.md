# Hikvision encrypted video integration — status and setup

The ordinary RTSP/ONVIF and EZVIZ paths are unchanged. A working personal Hik-Connect or EZVIZ account and configured NVR are not an approved third-party SDK session. Do not reset, unbind, expose ports, or disable recorder encryption.

## Implemented
- Master-only, read-only Hik-Connect Team camera lookup by exact recorder serial; up to 64 authorized camera results.
- API origin restricted to HTTPS known Team / Hik-Partner Pro domain patterns; redirects disabled. Access token is entered locally, never stored or logged by JAPZ. The lookup does not add devices or alter their configuration.
- Existing EZVIZ stream-password prompt remains available for the configured EZVIZ SDK.

## Remaining
Hik-Connect native encrypted playback requires an approved Android HPNetSDK package (and its dependency/ABI instructions) plus authorized Team access. This package is not bundled. The read-only lookup does not establish a video stream. Team access is separate from personal-account pairing and may require additional licensing. Do not move an existing NVR between accounts merely for testing.

1. Register/obtain approval at https://tpp.hikvision.com/products/HC-Integration and obtain the matching Android Network SDK and developer guide from the approved download area https://tpp.hikvision.com/tpp/Resource.
2. Verify redistribution/license terms before publishing SDK binaries in the public repository or APK. Supply the SDK via a private approved build input.
3. Keep partner AppKey/SecretKey and broad account tokens on the authorized integration backend; do not hardcode secrets in the Android APK. Use a scoped playback session where supported.
4. Using the vendor's actual Android SDK guide, initialize the authorized SDK, create the preview player using the returned device serial and channel, and pass the current device verification code to its documented encrypted-playback method. Release player and session on background/logout. Never label a connection as live until the SDK confirms playback and the actual picture is checked.
5. Test on an authorized physical Hikvision NVR: valid and invalid verification code; main and substream; all active channels up to 64; LAN and cellular; switching and lifecycle; no cleartext token/password in logs or saved state. Check compatibility and privileges before release.

Official developer portal: https://tpp.hikvision.com/products/HC-Integration
Official encryption help: https://www.hik-connect.com/views/terms/newHelp/helpAndroid/GUID-3931FDD6-822A-4559-A9BC-989048CF6B36.html
Reference for Team camera-list schema: https://github.com/SYSCOM-Labs/API-DOCS/blob/main/HIKVISION/HikConnect-Team/llms-full.txt
