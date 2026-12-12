# JAPZ Master Console — Local Workspace (Windows)

Use the same Master email and password as the online console. This runs the real console locally, with a separate SQLite-backed D1 database. It does not copy or query cloud data.

1. Download the cloudflare-backend branch ZIP and extract it.
2. Install Node.js 22 LTS or later (one-time requirement).
3. In PowerShell, open the extracted cloudflare/local directory and run:
   powershell -NoProfile -ExecutionPolicy Bypass -File .\Start-Local.ps1
4. Enter the existing Master email and password in the local credential prompt.
5. Open http://localhost:8787/index.php?page=master and sign in with the same credentials.
6. Under Customers, use Create local test customer to create a test login without SMTP.

Internet is required for initial dependency installation, but subsequent local runs use installed dependencies. Keep the terminal open. Ctrl+C stops it. The local database and pepper are saved in local/.data. Do not delete that directory or share it. The temporary .dev.vars contains reversible encoded credentials while the server runs; it is deleted on normal exit. If the process is forcibly terminated, delete that temporary file before restarting. Never commit or share it. The local server only binds to localhost; no public deployment is needed. The existing production APK connects to the cloud, not this localhost test service.
