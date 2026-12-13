# JAPZ Own Server (free self-hosted prototype)

No EZVIZ developer account, Tailscale, subscription or credit card is required by this video path. Existing JAPZ login remains separate. Reuse an always-on PC on the recorder LAN. WampServer/Nginx may coexist; neither is needed to relay RTSP. This is a private video gateway, not a replacement for all proprietary EZVIZ services.

## Requirements
- Python 3, FFmpeg on PATH, MediaMTX v1.22.x (https://mediamtx.org/docs/kickoff/install), and WireGuard (https://www.wireguard.com/install/).
- An authorized NVR viewing account and a working ordinary RTSP stream. The script requires three decoded video frames from at least one main/sub stream on a known active channel before starting the relay. This is a decoder test, not proof of motion or every channel.
- For mobile data, a reachable public UDP endpoint on your existing network (public IP and permitted router/firewall configuration). If ISP CGNAT blocks inbound connections, a reachable relay or ISP public IP is needed; free internet reachability is not guaranteed. Do not expose NVR ports or TCP 8554.

## WireGuard setup
Install WireGuard on the PC and phone. Use the official key generation/import tools (https://www.wireguard.com/quickstart/). Select a non-conflicting subnet; this prototype specifically expects 10.66.0.1/24 on the server.

Server tunnel:
```ini
[Interface]
PrivateKey = <server private key>
Address = 10.66.0.1/24
ListenPort = 51820
[Peer]
PublicKey = <phone public key>
AllowedIPs = 10.66.0.2/32
```

Phone tunnel:
```ini
[Interface]
PrivateKey = <phone private key>
Address = 10.66.0.2/32
[Peer]
PublicKey = <server public key>
AllowedIPs = 10.66.0.1/32
Endpoint = <reachable server public IP or DNS name>:51820
PersistentKeepalive = 25
```

Use unique keys per device, never publish private keys, and do not reuse the illustrative placeholders. On Windows use WireGuard's GUI; on Ubuntu use wg-quick. Permit inbound UDP 51820 to the PC only if authorized; if behind a router, forward only UDP 51820. Restrict TCP 8554 to the WireGuard interface and authorized peer IPs. No IP forwarding/NAT to the recorder network is required because the gateway originates the NVR connection. The relay listens only on its VPN address.

## Start the gateway
Put MediaMTX executable next to japz_gateway.py or on PATH. Activate the WireGuard tunnel, then run `python japz_gateway.py` (Windows) or `python3 japz_gateway.py` (Ubuntu). Use the default 10.66.0.1 bind IP, NVR LAN IP, RTSP port, brand, configured channel count (1–64), permitted viewer account and a known active channel for the preflight. Keep terminal running. The viewer password is generated or supplied locally. Keep it private. FFmpeg receives NVR credentials in temporary process arguments; use a restricted trusted OS account. The temporary MediaMTX config contains credentials; keep the OS account/temp folder private. No credentials are committed.

## Connect Android
Activate WireGuard, open JAPZ Vision Pro > Add Device > JAPZ Own Server. Enter 10.66.0.1, configured channel count, japzviewer and gateway password. Open the tested channel and check actual moving video. Test on Wi-Fi first, then mobile data. Verify a wrong password is rejected. Test other channels individually; 64 configured channels does not mean 64 simultaneous streams or automatic discovery.

## Scope and limitations
One recorder per gateway, on-demand main/substream forwarding, no manufacturer encryption bypass, no transcoding, no automatic provisioning or QR pairing, and no guarantee of NVR compatibility. NVR-to-PC RTSP may be unencrypted on LAN; VPN protects PC-to-phone traffic. No production deployment, real NVR test or CGNAT workaround is included. Existing Tailscale configuration remains optional for existing deployments. Do not change recorder recording settings without authorization.
