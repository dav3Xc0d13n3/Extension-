# NEMO AI — Build & CI/CD Guide

This guide explains how to build, test, sign, and release **NEMO AI** using GitHub Actions entirely from the cloud — ideal for users without a PC or local development environment.

---

## 1. Running Workflows via GitHub Mobile / Web

Even if you are using your phone, you can trigger and monitor builds directly from GitHub:
1. Open your repository on GitHub in your phone browser.
2. Tap the **Actions** tab.
3. Select the workflow you wish to run:
   - **Android CI** (`android.yml`): Runs Android unit tests (`./gradlew testDebugUnitTest`) and builds the Debug APK (`./gradlew assembleDebug`).
   - **Extension CI** (`extension.yml`): Installs dependencies, runs TypeScript/Vite build (without `sidePanel` for Android Kiwi/Chromium compatibility) + Vitest tests, and packages `nemo-extension.zip`.
   - **Generate Android Upload Keystore** (`generate-keystore.yml`): Generates a new RSA-2048 `.jks` release keystore and random passwords on GitHub without printing secrets to logs.
   - **Release & Build** (`release.yml`): Packages `nemo-ai-debug.apk`, optional signed `nemo-ai-release.apk`, and `nemo-extension.zip`, and publishes a GitHub Release.
4. Tap **Run workflow**, select `main`, and tap the green **Run workflow** button.

---

## 2. Downloading Artifacts

Once a workflow completes successfully:
1. Tap on the completed workflow run in the **Actions** tab.
2. Scroll down to the **Artifacts** section at the bottom of the summary page:
   - `nemo-ai-debug-apk`: The installable Android Debug APK.
   - `nemo-extension`: Contains `nemo-extension.zip` with `manifest.json` at the zip root.
   - `android-reports`: Unit test reports and build logs.
   - `keystore-backup`: Output from `generate-keystore.yml` (kept for 7 days; delete the workflow run after saving your secrets).

---

## 3. Generating & Configuring Signing Secrets (Zero-PC Release APKs)

To generate a signed release APK (`nemo-ai-release.apk`) in `release.yml`:
1. In GitHub **Actions**, run **Generate Android Upload Keystore** (`generate-keystore.yml`) using the default alias `upload` (which matches `app/build.gradle.kts`).
2. Download the `keystore-backup` artifact zip to your phone and open `keystore.base64.txt` and `credentials.txt`.
3. In your GitHub repository, go to **Settings** → **Secrets and variables** → **Actions** → **New repository secret** and add all four secrets:
   - `KEYSTORE_BASE64`: Exact single-line contents of `keystore.base64.txt`.
   - `KEYSTORE_PASSWORD`: Value of `KEYSTORE_PASSWORD` from `credentials.txt`.
   - `KEY_ALIAS`: `upload`
   - `KEY_PASSWORD`: Value of `KEY_PASSWORD` from `credentials.txt`.
4. Never commit `.jks`, `keystore.base64.txt`, or `credentials.txt` to your git repository.
5. If any of these secrets are missing, `release.yml` skips signed release APK generation and publishes `nemo-ai-debug.apk` and `nemo-extension.zip`.

---

## 4. Creating a Release

1. From GitHub **Actions** → **Release & Build** → **Run workflow**, enter a tag name (e.g., `v1.0.0`) and tap **Run workflow** (or push a `v*` git tag).
2. Download `nemo-ai-debug.apk`, `nemo-extension.zip`, and (when signing secrets are configured) `nemo-ai-release.apk` directly from the GitHub **Releases** page.
