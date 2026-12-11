# V10.1 combined Android apps

Build artifacts contain two signed APKs:
- JAPZ-Vision-Pro-Android.apk (original com.japz.visionpro package, version code 11): combines the V9 local camera workspace and central Enterprise customer sign-in. Install over a permanently signed V9 installation; do not uninstall first. Original encrypted devices, accounts, audit and profile preference slots are retained in Local mode. Test in-place upgrade before distributing.
- JAPZ-Master-Console-Android.apk (com.japz.masterconsole, version code 11): separate owner app; enter a trusted deployed HTTPS server, then log in to its real PHP Master portal.

At startup choose Continue local camera workspace to use existing local accounts and cameras without hosting. Enterprise customer sign-in needs the actual deployed backend; registration and recovery open the browser. Central account is checked on resume and approximately every minute while foregrounded. A separate local workspace password is required. Enterprise camera data is scoped to server/account and is not copied from Local mode. The previous separate com.japz.visionpro.enterprise preview has a different Android package and its data cannot be transferred automatically. Do not remove that app if you have data you need.

The local workspace is deliberately available without any central login, so central customer disabling applies only to Enterprise mode, not to offline camera workspaces. Global Master cannot view camera credentials or footage. Membership and payment portal requires web login. Central Windows integration, native membership gating, cross-device camera sharing and automatic V10 preview upgrades are not included. Download future matching signed preview artifacts manually. V9 release feed is untouched. Before public production distribution, test account isolation and update/migration, use a fixed trusted server address and decide whether offline mode should remain available.

Master app uses a restricted WebView for the existing server portal. No demo credentials or real hosted backend included. See server/README.md for server setup.
