# JAPZ Vision Pro — V7 local security dashboard

Native Android and Windows local CCTV monitoring, for cameras and recorders you own or are authorized to administer.

## Android
- Gold/black premium dashboard, device groups, favorites and search.
- RTSP live viewing, main/substream, 1/4/9/16 camera layout, snapshot, mute, full-screen.
- ONVIF discovery, profile import, compatible PTZ and experimental recording replay.
- Session-based last stream status and explicit RTSP port reachability check (not proof of authentication or video).
- Encrypted device storage using Android Keystore.
- Startup update check against this repository, installed/available versions, Update now / Later and manual check. Opens the official APK download; Android requires installation confirmation.

## Windows preview
- Portable native Windows executable (no WAMP or emulator).
- Manual RTSP main/substream input; 1/4/9/16 video grids; search by name/group; reconnect and snapshot; manually supplied recording RTSP playback.
- Camera credentials encrypted with Windows DPAPI for the current Windows account.
- Video only; ONVIF discovery, PTZ, audio and advanced playback are not yet included in the desktop client.

## Installation and build
Open Actions for builds or Releases for downloads. V5 requires a permanent private Android signing key stored in GitHub Actions secrets; no debug-key fallback is allowed. The previous V3/V4 debug key cannot be recovered from an APK, so first installation of the permanently signed edition may require removing the old app (record camera settings first). Windows startup and manual update checks open the official EXE download, then close the old app and replace the EXE. Windows DPAPI settings remain in the same user profile. The EXE is unsigned and portable. See SIGNING.md.

Local Windows build: Python 3.12, then `python -m pip install -r desktop/requirements.txt` and `python desktop/main.py`.

## Compatibility and remaining work
Use trusted LAN or VPN rather than exposing RTSP directly to the internet. No separate server is required for local viewing. RTSP/ONVIF features vary by device, codecs and firmware. 16 concurrent streams depend on hardware. EZVIZ cloud account login / proprietary QR and serial-number pairing require the official SDK, app key and authorized account. Motion alerts, two-way audio, calendar/time-range search, vendor cloud services and Windows code signing remain pending. Neither preview is certified or tested against physical cameras by CI.

## V6 updates
Android downloads future APKs inside the app, checks package ID, version code and signing certificate, and hands off to the Android installer with user confirmation. Windows downloads future EXEs to a user-selected file and verifies the published SHA-256 checksum; users close the existing app and manually run/replace the new unsigned EXE. V5 detects V6 but uses its existing browser download flow. Neither platform installs silently. No signing key changes.

## V7 Android dashboard
New Devices / Events / Account tabs, gold-and-black design, search and add-device actions, live/multi-screen/playback shortcuts, camera list and ONVIF storage-device grouping, local display name and security/help settings. Events are local in-memory stream and connection activity (not motion alerts). My album opens the Android image picker for saved snapshots. Storage-device cards represent imported ONVIF endpoints and stream profiles, not confirmed recorder storage capacity. No cloud account, subscription, or vendor cloud support is introduced. Windows retains its V6 feature set and receives the matching version for the release updater.

## V8 Android local accounts
On first launch, the device owner creates one permanent Master account with an email address (Gmail accepted) and a separate JAPZ password. Master creates, disables, deletes and resets secondary users and permits snapshot or PTZ actions. Secondary users have live access to all saved cameras; management, device editing, recorder playback and discovery are Master-only. Accounts are local to this Android installation, with PBKDF2 salted password hashes encrypted in the existing Android Keystore vault. No Google OAuth, email verification, email reset, cloud synchronization, remote sharing or Windows account enforcement. The first setup must be completed by the device owner; do not clear app data or forget the Master password (no recovery server). All local functionality is free; camera/network costs remain external. Windows retains V7 features with version 8 for update compatibility. 

## V9 Master Pro (Android)
New Settings, My Profile, Family & Guests, Security Center, searchable Help Center, local camera spaces and quick-add menu. **Important migration:** existing secondary accounts no longer have automatic camera access; the Master must assign saved camera IDs under Family & Guests, and secondary users accept shares locally. Revoking a share blocks camera list and live grid access. Space selection grants the cameras currently in that space, not future additions. Snapshot and PTZ privileges remain separately controlled; recorder playback remains Master-only. The Master can configure screenshot protection and background login timeout; local audit log is encrypted, limited to 200 entries. Optional offline time-based authenticator two-step verification requires a private backup of the setup key; no remote recovery or email/SMS OTP. Profile phone number is optional contact information, not recovery. Privacy mode locks this Android app and stops its streams, not the physical camera. Plain RTSP video is not encrypted by JAPZ. Cloud sharing, cross-device identity, third-party login, profile-photo upload, device-side privacy/encryption controls and remote session management are not implemented. Windows retains its previous viewer features and matching release version. All local app features are free. Physical device and runtime behavior require testing.
