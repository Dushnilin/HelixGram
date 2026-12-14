<p align="center">
  <img src="docs/helixgram-icon.png" alt="HelixGram" width="128" height="128" />
</p>

<h1 align="center">HelixGram</h1>

<p align="center">
  Custom Telegram client for Android (<code>app.helixgram.messenger</code>) built on Telegram 13.4.6 (7421) with extended customization, privacy tools, and continuous upstream sync.
</p>

<p align="center">
  <a href="https://github.com/Dushnilin/HelixGram/releases"><strong>Download Latest APK (GitHub Releases)</strong></a>
</p>

## Features

- **Independent package (`app.helixgram.messenger`)** — installs cleanly alongside the official Telegram client.
- **HelixGram visual identity** — adaptive vector icons (light, dark obsidian, and Material You monochrome) plus full EN/RU settings branding.
- **Extended customization** — AI / LLM translation & transcription providers, Ghost Mode, local deleted/edited message history, regex message filters, custom chat & UI controls, UnifiedPush support, and enhanced download/upload options.
- **Automated CI & Signed Releases** — GitHub Actions builds secret-free debug APKs on every push and publishes signed `arm64-v8a` + `universal` APKs with SHA-256 checksums on every `v*` tag.

## APK Verification

Official release APKs from [GitHub Releases](https://github.com/Dushnilin/HelixGram/releases) are signed with the permanent HelixGram release key:

- **Package ID:** `app.helixgram.messenger`
- **Certificate DN:** `CN=HelixGram, O=HelixGram, C=RU`
- **SHA-256:** `CA:77:9C:A8:E1:C5:DC:CB:20:50:D6:81:60:0F:4C:E2:12:BA:96:3E:BD:2F:15:95:59:AA:52:27:5B:8B:85:EA`

Which APK to install:
- **`*-arm64-v8a.apk`** — recommended for modern 64-bit Android devices (smaller size).
- **`*-universal.apk`** — universal build covering `arm64-v8a`, `armeabi-v7a`, `x86`, and `x86_64`.

## Building Locally

1. Clone the repository with submodules:

   ```bash
   git clone --recursive --shallow-submodules https://github.com/Dushnilin/HelixGram.git
   ```

2. *(Optional)* Obtain Telegram API credentials (`TELEGRAM_APP_ID` and `TELEGRAM_APP_HASH`) from [my.telegram.org](https://my.telegram.org/auth) and create `local.properties` in the project root:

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

5. Build with JDK 21 and Android SDK (`compileSdk 37`, `buildTools 36.0.0`, `NDK 27.2.12479018`):

   ```bash
   ./gradlew TMessagesProj:assembleDebug
   ```

## GitHub Actions

- **CI Build (`.github/workflows/ci.yml`)**: builds `arm64-v8a` debug APKs on push/PR without requiring any repository secrets and attaches APKs as workflow artifacts.
- **Release Build (`.github/workflows/release.yml`)**: builds signed `arm64-v8a` and `universal` release APKs on `v*` tags (or manual trigger), verifies signatures via `apksigner`, generates `SHA256SUMS.txt`, and publishes them to GitHub Releases. Repository secrets for signed releases:
  - `KEYSTORE_BASE64`: Base64-encoded `release.keystore`
  - `LOCAL_PROPERTIES`: Base64-encoded `local.properties` (`KEYSTORE_PASS`, `ALIAS_NAME`, `ALIAS_PASS`, and optionally `TELEGRAM_APP_ID`, `TELEGRAM_APP_HASH`)

## License

HelixGram is licensed under the GNU General Public License v3.0. See [LICENSE](LICENSE) for details.
