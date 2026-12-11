# JAPZ Vision Pro V10 — Central backend preview

## GitHub now, WampServer/cloud later
This branch is separate from the working native V9 release. GitHub runs syntax and smoke tests, and packages a backend ZIP. It does not host PHP or a live private database. No native customer-login integration has been released. Do not enter actual customer or payment data into GitHub.

### Requirements
PHP 8.2+ with PDO SQLite, OpenSSL, sessions; Composer and outbound SMTP. A writable private persistent disk for the SQLite database, and HTTPS for production. SQLite is chosen for a small pilot and easy portability. For larger concurrent customer workloads, plan a tested migration to MySQL/PostgreSQL. Hosts that only provide ephemeral disks or prohibit SQLite/outbound SMTP are not suitable. WampServer must have PDO SQLite enabled.

### Local or hosted deployment
1. Download the backend source artifact or clone this branch. Place the server folder outside the public web root, e.g. C:\japz\vision-server, or /srv/japz-vision.
2. Run composer install --no-dev --optimize-autoloader inside server. Keep vendor private. Review dependency audit and lock file before production.
3. Copy config.example.php to config.local.php; set the base URL and private database path. For localhost testing only, set environment to development, base_url to http://127.0.0.1:8080, and require_email_verification to false if you have no SMTP yet. Production requires HTTPS and verified customer email. Configure a real SMTP sender and app password or provider credentials privately.
4. Create one Master from the command line. On Windows PowerShell 7:
   `$env:JAPZ_MASTER_PASSWORD = Read-Host "Master password (12–72 bytes)" -MaskInput`
   `php bin/create-master.php`
   `Remove-Item Env:JAPZ_MASTER_PASSWORD`
   On Linux Bash:
   `read -rsp 'Master password: ' JAPZ_MASTER_PASSWORD; export JAPZ_MASTER_PASSWORD; echo`
   `php bin/create-master.php; unset JAPZ_MASTER_PASSWORD`
   Enter your chosen Master email and display name at the prompts. Never use a shared password, actual Gmail password or repository secret for this account.
5. Local test: from server run `php -S 127.0.0.1:8080 -t public`. Open http://127.0.0.1:8080/index.php?page=master for the owner and http://127.0.0.1:8080/index.php?page=register for customers. Do not use PHP's development server for public hosting.
6. WampServer: set an Apache VirtualHost DocumentRoot to the absolute server/public folder ONLY, with Require all granted for that directory and AllowOverride All (or equivalent host config). Do not expose src, bin, vendor, var or config.local.php. Restart Apache and open your virtual host. On cloud use the same public document root and configure TLS; reverse proxies must correctly mark HTTPS in PHP via trusted server configuration. Never trust a client-supplied forwarding header.
7. Back up SQLite consistently (SQLite backup API or stop writes during backup), config and credentials separately. Keep backups off public web paths. Configure firewall, TLS, monitoring, mail deliverability and privacy/data retention before accepting real customers.

### Opening your portals after deployment
Owner: https://YOUR-DOMAIN/index.php?page=master
Customers: https://YOUR-DOMAIN/index.php?page=register or ?page=login
API health: https://YOUR-DOMAIN/api.php?action=health
These are examples, not existing live links. GitHub Pages cannot execute this backend.

### Included
One immutable Primary Master (no public setup page); separate customer registration/login; password hashes; email verification and reset links; server-side sessions and CSRF; API bearer tokens; disable/re-enable customers and revoke sessions; registration and login dates; platform/version as supplied by clients; SMTP configuration display/test and delivery history; audit history; optional plan/currency/country labels, manual payment review, expiry dates and manual refund tracking; free mode with payments disabled. No customer camera credentials or footage are collected.

### API contract for later native integration
JSON POST to api.php?action=register with name,email,password; login with email,password,platform (android/windows),version. Login returns token and user. POST action=me with Authorization: Bearer TOKEN and body {} for membership/account state; logout revokes the token. plans, payment-request (plan_id,reference), payments, refund-request (id) require a customer token. verify-request and reset-request take email; verification/reset links open the browser. GET health is public. HTTPS required in production. Tokens expire in 24 hours. Native clients should store tokens securely, check account status on resume, and handle revoked/expired sessions. Existing V9 clients still use local accounts and do not call this API. Integration and a deployment-specific URL must be added before a commercial launch; paid membership is not enforced in V9.

### Payments and limits
Use only a verified merchant's HTTPS hosted checkout page or bank instructions configured privately. No card data is collected. A customer submits a transaction reference; Master verifies receipt externally before approval. Refunds are performed externally and recorded manually; membership expiry is not automatically adjusted for refunds. Country labels are informational, not geolocation enforcement. No live gateway API, webhook validation, automated money movement, tax rules, actual card processing, payment receipt emails, SMS/OTP, global admin delegation, cross-device camera sharing, or automatic native client enforcement is included. Gateway onboarding may cost money. Master password recovery is an administrator/server operation and not available via public email reset. SMTP delivery depends on real credentials. This is a development preview, not security-audited production software.

### Tests
Run php tests/smoke.php. CI uses synthetic identities and an isolated temporary database; it does not send actual mail or take payments.
