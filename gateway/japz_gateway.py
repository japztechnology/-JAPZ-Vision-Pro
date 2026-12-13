#!/usr/bin/env python3
"""JAPZ private NVR gateway: interactive, single recorder, MediaMTX v1.22.x.
Run on the authorized recorder's LAN, with a self-hosted WireGuard connection or legacy Tailscale.
No public listener, no cloud account secrets, no NVR configuration changes.
"""
import getpass
import ipaddress
import json
import os
from pathlib import Path
import re
import secrets
import shutil
import subprocess
import tempfile
from urllib.parse import quote

TAILNET = ipaddress.ip_network("100.64.0.0/10")
OWNNET = ipaddress.ip_network("10.66.0.0/24")
LAN = tuple(ipaddress.ip_network(n) for n in ("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16"))

def bounded(label, default, low, high):
    value = int(input(f"{label} [{default}]: ").strip() or default)
    if not low <= value <= high:
        raise ValueError("Number out of range")
    return value

def config(bind, host, port, username, password, brand, count, viewer, viewer_password):
    bind_ip = ipaddress.IPv4Address(bind)
    network = OWNNET if bind_ip == ipaddress.IPv4Address("10.66.0.1") else TAILNET
    if bind_ip not in network or not any(ipaddress.ip_address(host) in n for n in LAN):
        raise ValueError("Expected WireGuard server 10.66.0.1 or legacy Tailscale IPv4, and private recorder IPv4")
    if not (1 <= port <= 65535 and 1 <= count <= 64 and brand in ("hik", "dahua")):
        raise ValueError("Invalid recorder options")
    if not username or ":" in username or not password:
        raise ValueError("Invalid recorder login")
    if not re.fullmatch(r"[A-Za-z0-9_-]{1,32}", viewer) or not re.fullmatch(r"[A-Za-z0-9_-]{16,128}", viewer_password):
        raise ValueError("Invalid gateway login")
    base = "rtsp://" + quote(username, safe="") + ":" + quote(password, safe="") + "@" + host + ":" + str(port)
    paths = {}
    for ch in range(1, count + 1):
        for stream, sub in (("main", 0), ("sub", 1)):
            suffix = (f"/Streaming/channels/{ch*100+1+sub}" if brand == "hik"
                      else f"/cam/realmonitor?channel={ch}&subtype={sub}")
            paths[f"ch{ch}/{stream}"] = {"source": base + suffix,
                                         "sourceOnDemand": True,
                                         "sourceOnDemandStartTimeout": "15s",
                                         "sourceOnDemandCloseAfter": "10s",
                                         "rtspTransport": "tcp"}
    return {"logLevel": "warn", "logDestinations": ["stdout"],
            "authMethod": "internal",
            "authInternalUsers": [{"user": viewer, "pass": viewer_password,
                                   "ips": [str(network)],
                                   "permissions": [{"action": "read", "path": p} for p in paths]}],
            "rtsp": True, "rtspAddress": bind + ":8554", "rtspTransports": ["tcp"],
            "rtspEncryption": "no", "rtmp": False, "hls": False, "webrtc": False,
            "srt": False, "moq": False, "api": False, "metrics": False,
            "pprof": False, "playback": False, "paths": paths}

def main():
    print("JAPZ Vision private gateway — one authorized NVR")
    print("Restrict TCP 8554 to authorized VPN peers. See SELF-HOSTED.md.")
    binary = shutil.which("mediamtx") or shutil.which("mediamtx.exe")
    if not binary:
        local = Path(__file__).resolve().parent / ("mediamtx.exe" if os.name == "nt" else "mediamtx")
        if local.is_file():
            binary = str(local)
    if not binary:
        raise ValueError("Install official MediaMTX v1.22.x or place its executable beside this script.")
    bind = input("Gateway WireGuard IPv4 [10.66.0.1] (or legacy Tailscale IP): ").strip() or "10.66.0.1"
    host = input("NVR private IPv4: ").strip()
    port = bounded("NVR RTSP port", 554, 1, 65535)
    brand = input("Recorder brand [hik/dahua, default hik]: ").strip().lower() or "hik"
    count = bounded("Configured channels", 4, 1, 64)
    username = input("NVR viewing username: ").strip()
    password = getpass.getpass("NVR viewing password: ")
    viewer = "japzviewer"
    viewer_password = getpass.getpass("Gateway password (16–128 letters/digits/_/-; blank generates one): ") or secrets.token_urlsafe(24)
    settings = config(bind, host, port, username, password, brand, count, viewer, viewer_password)
    # Verify real decoded frames before allowing a relay setup to proceed.
    ffmpeg = shutil.which("ffmpeg")
    if not ffmpeg:
        raise ValueError("Install FFmpeg on PATH for the required video preflight.")
    active = bounded("Known active channel for preflight", 1, 1, count)
    passed = []
    for stream in ("sub", "main"):
        source = settings["paths"][f"ch{active}/{stream}"]["source"]
        # Credentials appear temporarily in the local process arguments. Use a trusted OS account.
        try:
            check = subprocess.run([ffmpeg, "-nostdin", "-hide_banner", "-loglevel", "error", "-rtsp_transport", "tcp", "-i", source, "-map", "0:v:0", "-frames:v", "3", "-f", "rawvideo", "-pix_fmt", "gray", "-vf", "scale=32:32", "pipe:1"], stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, timeout=30)
            ok = check.returncode == 0 and len(check.stdout) >= 3072
        except subprocess.TimeoutExpired:
            ok = False
        print(f"Channel {active} {stream}: " + ("decoded 3 frames" if ok else "video test failed"))
        if ok:
            passed.append(stream)
    if not passed:
        raise ValueError("No decoded source frames; relay stopped. Check NVR RTSP login, channel, codec and LAN. No NVR settings were changed.")
    del source, password, username
    # JSON is valid YAML. Use a private temporary file; never commit credentials.
    # Windows: use a trusted local user profile with restricted NTFS permissions.
    with tempfile.TemporaryDirectory(prefix="japz-gateway-") as temp:
        filename = Path(temp) / "mediamtx.yml"
        fd = os.open(filename, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
        with os.fdopen(fd, "w", encoding="utf-8") as f:
            json.dump(settings, f)
        del settings
        print("\nIn JAPZ Vision Pro > Add > JAPZ Own Server enter:")
        print(f"Gateway IP: {bind}\nPort: 8554\nChannels: {count}\nUsername: {viewer}")
        print(f"Gateway password: {viewer_password}")
        print("Keep these details private. Gateway must remain running.")
        print("Starting relay; this is not proof of a working camera picture.")
        # Do not echo upstream error text containing URLs/credentials.
        try:
            code = subprocess.call([binary, str(filename)], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            if code:
                print("MediaMTX stopped with code", code, "— check binary version, VPN IP and port availability.")
        except KeyboardInterrupt:
            print("\nGateway stopped.")

if __name__ == "__main__":
    try:
        main()
    except (ValueError, OSError) as exc:
        print("Setup failed:", exc)
        raise SystemExit(1)
