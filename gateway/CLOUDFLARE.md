# Cloudflare-only private NVR remote viewing

No Tailscale, MediaMTX, or Hikvision developer account is needed for this direct RTSP method. Existing JAPZ Cloudflare Workers login is separate and cannot relay video by itself. Cloudflare Tunnel private network routes are supported for this traffic, unlike public hostname video delivery on ordinary plans (https://developers.cloudflare.com/cloudflare-one/faq/cloudflare-tunnels-faq/).

1. First verify an actual moving picture from one authorized NVR RTSP substream on its local LAN. If RTSP does not work locally, repair the source/codec/authorization issue before setting up remote access; private tunnels cannot decrypt proprietary streams.
2. In your Cloudflare One dashboard (https://one.dash.cloudflare.com/), create or reuse a cloudflared tunnel on an always-on Windows or Ubuntu machine that can access the NVR. Follow the dashboard's install command privately; never publish the tunnel token. Do not add a public hostname.
3. Networking > Routes > Create route > Tunnel CIDR. Add only the NVR's actual private IP with /32 (example 192.168.1.50/32) and choose the site tunnel. Restrict enrolled identities/devices and allow only the NVR IP and required TCP RTSP port using your network access policies. Block unintended access to private networks.
4. Install Cloudflare One Client on Android. Enroll the phone in your approved organization with Traffic and DNS mode. Configure the device profile Split Tunnels to include the NVR /32 (or remove that address from excluded ranges as described in the official guide); keep existing required routing rules intact.
5. Connect Cloudflare One Client, turn off Wi-Fi, then in JAPZ Vision Pro use Add > Cloudflare Private Cloud > Add NVR via Cloudflare (or the existing IP connection). Enter actual NVR private IP, viewing username and password, correct RTSP port (usually 554), and configured channels. The app starts live previews automatically. Test one camera before opening multiple streams.
6. Confirm moving frames on LAN and mobile data, authorized and denied clients, correct and incorrect device login. No public port forwarding, no NVR reset, no change to current EZVIZ/Hik-Connect bindings.

Official setup: https://developers.cloudflare.com/cloudflare-one/networks/connectors/cloudflare-tunnel/private-net/cloudflared/connect-cidr/
Split Tunnels: https://developers.cloudflare.com/cloudflare-one/team-and-resources/devices/cloudflare-one-client/configure/route-traffic/split-tunnels/

This is a guided configuration, not automatic provisioning. An always-on site connector is required; a public Workers URL alone is insufficient. The app uses existing RTSP playback, not the optional manufacturer SDK. No actual physical NVR or account deployment has been verified.
