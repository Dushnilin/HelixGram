# HelixGram

Custom Telegram client for Android (`app.helixgram.messenger`) with extended customization features and continuous upstream synchronization.

## Features

- Independent Android package (`app.helixgram.messenger`) that installs cleanly alongside the official Telegram client.
- Rich customization layer: AI / LLM providers, extended chat & UI controls, UnifiedPush support, local message history, and privacy options.
- Automated APK builds via GitHub Actions (secret-free debug/CI builds and optional signed GitHub Releases).

## Building Locally

1. Clone the repository with submodules:

   ```bash
   git clone --recursive --shallow-submodules https://github.com/Dushnilin/HelixGram.git
   ```

2. Obtain Telegram API credentials (`TELEGRAM_APP_ID` and `TELEGRAM_APP_HASH`) from [my.telegram.org](https://my.telegram.org/auth) and create `local.properties` in the project root:

   ```properties
   TELEGRAM_APP_ID=<your_telegram_app_id>
   TELEGRAM_APP_HASH=<your_telegram_app_hash>
   ```

3. *(Optional)* For signed release builds, place your keystore at `TMessagesProj/release.keystore` (gitignored) and add signing credentials to `local.properties`:

   ```properties
   KEYSTORE_PASS=<your_keystore_password>
   ALIAS_NAME=<your_alias_name>
   ALIAS_PASS=<your_alias_password>
   ```

4. *(Optional)* For Firebase Cloud Messaging (FCM), replace `TMessagesProj/google-services.json` with your Firebase project config for package `app.helixgram.messenger`.

5. Build with JDK 21 and Android SDK (compileSdk 37, buildTools 36.0.0, NDK 27.2.12479018):

   ```bash
   ./gradlew TMessagesProj:assembleDebug
   ```

## GitHub Actions

- **CI Build (`.github/workflows/ci.yml`)**: builds `arm64-v8a` debug APKs on push/PR without requiring any repository secrets and attaches APKs as workflow artifacts.
- **Release Build (`.github/workflows/release.yml`)**: builds release APKs on `v*` tags or manual trigger and publishes them to GitHub Releases. Optional secrets for signed releases:
  - `KEYSTORE_BASE64`: Base64-encoded `release.keystore`
  - `LOCAL_PROPERTIES`: Base64-encoded `local.properties` (`KEYSTORE_PASS`, `ALIAS_NAME`, `ALIAS_PASS`, `TELEGRAM_APP_ID`, `TELEGRAM_APP_HASH`)

## License

HelixGram is licensed under the GNU General Public License v3.0. See [LICENSE](LICENSE) for details.
