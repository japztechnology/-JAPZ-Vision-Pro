# JAPZ Vision Pro Cloudflare migration foundation

Separate branch. Original PHP backend and signed customer and owner APKs are unchanged. Initial migration creates customer/owner, tokens, rate limits, audit, memberships, payment requests, mail history and settings tables. It does not create any account or copy existing data. Payments default off. No passwords or tokens in source.

## Next: configure the real D1 binding
The actual D1 identifier is configured in wrangler.jsonc. The Worker name is japz-vision-pro. In Settings > Build, save production branch cloudflare-backend and root directory cloudflare. A new push to this branch triggers a fresh deployment; retrying old main-branch builds does not change their source commit. Never commit a Cloudflare API token or a password. Use Cloudflare's Git integration for the cloudflare-backend branch with root directory cloudflare. Wrangler's deployment command is npx wrangler deploy; apply migrations first using npx wrangler d1 migrations apply japz-vision-db --remote (in an authenticated environment). No automatic deployment is enabled yet. Do not connect production APKs to this Worker until authentication and authorization pass tests.

## Status
GET /health checks the bound database schema and reports ready:false. All other routes intentionally return 503. Authentication, real customer/Master routes, email delivery and payment processing are not implemented in this branch. Password KDF and request rate limiting must be validated against the Workers Free CPU limits before enabling live sign-in. The D1 schema is a foundation, not a live customer service. The existing APK contract uses /api.php and /index.php; preserve those routes when implementing the backend.

Run npm test in cloudflare/ (Node and Python 3) for local checks. A remote Cloudflare smoke test remains necessary.
