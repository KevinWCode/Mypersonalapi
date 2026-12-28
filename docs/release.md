# Making a store (release) build

The test downloads (`latest`, `rework-latest`) are signed with the public debug key. That's fine for testers, but the
Play Store needs a build signed with a private key that only you hold. CI makes that build as soon as the key is in the
repository's secrets.

## 1. Make the key (once, on your PC)

Needs Java (any JDK has `keytool`). In a terminal:

```
keytool -genkeypair -v -keystore personal-api-release.jks -alias upload -keyalg RSA -keysize 2048 -validity 10000
```

It asks for a password and a name. Use a long password and write it down.

**Keep `personal-api-release.jks` and its password safe, in two places** (for example a password manager and a USB
stick). Never commit it. With Play App Signing (the default for new apps) Google holds the real app key and this is
only your *upload* key, so a lost one can be reset through Play support, but it takes days.

## 2. Put it in GitHub's secrets

Turn the file into text:

- Windows PowerShell: `[Convert]::ToBase64String([IO.File]::ReadAllBytes("personal-api-release.jks")) | Set-Clipboard`
- Mac / Linux: `base64 -w0 personal-api-release.jks`

Then on GitHub: the repository → Settings → Secrets and variables → Actions → New repository secret, four times:

| Name | Value |
| --- | --- |
| `RELEASE_KEYSTORE_BASE64` | the text from above |
| `RELEASE_STORE_PASSWORD` | the keystore password |
| `RELEASE_KEY_ALIAS` | `upload` |
| `RELEASE_KEY_PASSWORD` | the key password (the same one unless you typed a second) |

## 3. Get the build

Every CI run after that adds a `personal-api-release` artifact (Actions → the run → Artifacts) holding:

- `personal-api-release.aab`: upload this to the Play Console.
- `personal-api-release.apk`: the same build as an APK, for installing by hand.

Without the secrets the step says "skipping the store build" and nothing else changes.

## Before the first Play upload

- The package name is permanent once uploaded. It's currently `com.kevinwcode.personalapi.rework`; settle the app's
  name first.
- Privacy policy URL for the listing and the Health Connect declaration: `docs/privacy.md` on the default branch.
- New personal developer accounts must run a closed test with at least 12 testers for 14 days before production.
