# Android preview signing

The 0.6.0 preview channel uses a dedicated persistent PKCS#12 signing key. Do not commit the keystore or its password to the repository.

## One-time repository setup

1. Download and securely keep the private signing package supplied for this setup.
2. Open the GitHub repository: **Settings → Secrets and variables → Actions**.
3. Add these three **Repository secrets** using the values in `GitHub-Actions-Secrets.txt`:
   - `LIVE_STUDIO_KEYSTORE_BASE64`
   - `LIVE_STUDIO_KEYSTORE_PASSWORD`
   - `LIVE_STUDIO_KEY_ALIAS`
4. Do not add the keystore or the secrets text to Git. The workflow decodes the secret into the runner's temporary directory, checks it with `keytool`, and passes it to Gradle.
5. Re-run the branch push workflow after the secrets exist. A push build fails closed when the signing secrets are missing or invalid.

## Update compatibility

- The 0.5.0 app uses a temporary CI debug certificate, which cannot be recovered from an APK. Android cannot accept a differently signed APK as an in-place update.
- 0.6.0 therefore uses a new package identity, `io.github.mauriciogamedev.livestudio.preview.fixed`, while keeping 0.5.0 installed separately.
- Every future update in the `.preview.fixed` channel must use the same keystore and alias, increment `versionCode`, and keep the same package ID.
- Pull-request builds do not receive the signing key. Their APK artifacts are for CI verification only and must not be installed as updates.
- Keep at least two secure backups of the keystore and password. If this key is lost, Android will reject future updates to the fixed preview channel.
