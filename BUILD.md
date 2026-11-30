# NEMO AI — Build & CI/CD Guide

This guide explains how to build, test, and release **NEMO AI** using GitHub Actions entirely from the cloud — ideal for users without a PC or local development environment.

---

## 1. Running Workflows via GitHub Mobile / Web

Even if you are using your phone, you can trigger and monitor builds directly from GitHub:
1. Open your repository on GitHub in your phone browser.
2. Tap the **Actions** tab.
3. Select the workflow you wish to run:
   - **Android CI** (`android.yml`): Builds the Android debug APK and runs unit tests (JDK 21 + Gradle 9.3.1).
   - **Extension CI** (`extension.yml`): Installs dependencies, runs TypeScript/Vite build + Vitest tests, and packages `nemo-extension.zip`.
   - **Release & Build** (`release.yml`): Packages release artifacts and publishes a GitHub Release.
4. For `workflow_dispatch` workflows, tap **Run workflow**, select the branch (`main`), and tap the green **Run workflow** button.

---

## 2. Downloading Artifacts

Once a workflow completes successfully:
1. Tap on the completed workflow run in the **Actions** tab.
2. Scroll down to the **Artifacts** section at the bottom of the summary page.
3. Tap on the artifact to download it directly to your phone:
   - `nemo-ai-debug-apk`: The installable Android Debug APK.
   - `nemo-extension`: Contains `nemo-extension.zip` with `manifest.json` at the zip root.
   - `android-reports`: Test reports and build logs.

---

## 3. Configuring Optional Signing Secrets (For Signed Release APKs)

To generate a signed release APK (`nemo-ai-release.apk`) in the release workflow:
1. Generate an upload keystore using alias `upload` (matching `app/build.gradle.kts`):
   ```bash
   keytool -genkey -v -keystore upload-keystore.jks -keyalg RSA -keysize 2048 -validity 10000 -alias upload
   ```
2. Convert your keystore file to Base64:
   ```bash
   base64 < upload-keystore.jks | tr -d '\n'
   ```
3. In your GitHub repository, go to **Settings** → **Secrets and variables** → **Actions** → **New repository secret**.
4. Add the following four secrets:
   - `KEYSTORE_BASE64`: The base64-encoded string of your keystore.
   - `KEYSTORE_PASSWORD`: The password for the keystore.
   - `KEY_ALIAS`: `upload`
   - `KEY_PASSWORD`: The password for the key.
5. If any of these secrets are missing, the workflow will gracefully skip signing and only output the debug APK and extension zip.

---

## 4. Creating a Release

To publish a new official release:
1. From the GitHub website/mobile browser, go to **Actions** → **Release & Build** → **Run workflow**, enter a tag name (e.g., `v1.0.0`), and tap **Run workflow**.
   - Alternatively, create and push a git tag starting with `v`: `git tag v1.0.0 && git push origin v1.0.0`.
2. Navigate to the **Releases** page of your repository to download `nemo-ai-debug.apk`, `nemo-extension.zip`, and (if signing secrets were added) `nemo-ai-release.apk` directly to your phone.
