# One-time permanent Android signing setup

Run on a trusted Windows PC with Java JDK and GitHub CLI installed. Do not upload the key file or password to this public repository or share them in chat.

1. Sign in to GitHub CLI as japztechnology: `gh auth login --hostname github.com --web` (if a different account is active use `gh auth switch --user japztechnology`). Verify with `gh api user --jq .login`.
2. Create a PKCS12 signing key once, and choose a strong private password:
   `keytool -genkeypair -v -keystore japzvision.p12 -storetype PKCS12 -alias japzvision -keyalg RSA -keysize 3072 -validity 10000`
3. Set GitHub Actions repository secrets `JAPZ_ANDROID_KEYSTORE_B64` and `JAPZ_ANDROID_KEYSTORE_PASSWORD`. In PowerShell, from the folder containing the private keystore:
   `[Convert]::ToBase64String([IO.File]::ReadAllBytes((Resolve-Path .\japzvision.p12))) | gh secret set JAPZ_ANDROID_KEYSTORE_B64 --repo japztechnology/-JAPZ-Vision-Pro`
   `gh secret set JAPZ_ANDROID_KEYSTORE_PASSWORD --repo japztechnology/-JAPZ-Vision-Pro`
   Enter the same private password at the hidden prompt. Alternatively set the two values under repository Settings > Secrets and variables > Actions.
4. Store an offline encrypted backup of the keystore and password. Never generate a replacement key for routine updates.
5. Run the build workflow again from Actions. Android release compilation fails safely if the secrets are missing. Both platforms must build before a stable release is published.
6. For every future release increment Android versionCode and versionName and desktop VERSION to the matching new version. Never replace an already published release version.

Existing V3/V4 APKs were CI debug-signed; their signing keys may differ. A permanent-key V5 may require one final uninstall/reinstall. Save camera connection details first. Future upgrades require the same signing key, same application ID and a higher versionCode.
