# NEMO AI — Autonomous Android & Browser Agent

NEMO AI is an advanced, privacy-first autonomous AI agent platform built for Android (Kotlin, Jetpack Compose, Room, MVVM) and Chrome/Kiwi (Manifest V3 extension).

## Features & Architecture

1. **NVIDIA / OpenAI Provider & Tool Calling**:
   - Encrypted API Key storage using Android Keystore (`EncryptedSharedPreferences`).
   - Dynamic model discovery (`GET /models`).
   - Robust `/chat/completions` streaming with automatic rate limit handling (429 exponential backoff + jitter, max 3 retries), timeout resilience, and 401/429 error feedback.

2. **Autonomous Agent Loop & Tools**:
   - PLAN → EXECUTE → OBSERVE → VERIFY → SAVE lifecycle.
   - Comprehensive Tool Registry (Accessibility UI inspection, clicks, text entry, scrolling, back navigation, app launch, condition waits).
   - `RiskPolicy` enforcement: Destructive or high-risk actions (send, submit, delete, buy, pay) strictly require manual user confirmation.

3. **Accessibility Engine & Hybrid Browser Controller**:
   - Official `AccessibilityService` with compact snapshot generation (masking passwords and redacting sensitive data).
   - Controlled WebView (`HybridBrowserController`) supporting secure in-app browsing and DOM extraction.

4. **Recovery Engine & Context Optimization**:
   - Central `RecoveryEngine` classifying failures (network, API, rate limit, permission, element not found, stuck task) with a strategy ladder (retry, wait, reinspect, restore checkpoint, replan, ask user, pause safely).
   - Context manager rolling summary and threshold-based summarization.

5. **Companion WebSocket Server & Chrome Extension (Stage 4)**:
   - Local Loopback WebSocket server (`127.0.0.1` by default) with optional LAN binding and origin verification.
   - Secure pairing protocol: 8-digit one-time code expiring in 2 minutes, ECDH key exchange (P-256), HKDF-SHA256 session key derivation, and AES-256-GCM encrypted messages with nonce replay protection.
   - Chrome/Kiwi Manifest V3 extension with React Side Panel, WebCrypto E2EE, content script DOM extractor, and granular scope enforcement.

## Security Highlights
- **Zero Key Leakage**: NVIDIA API key never leaves the Android app and is never transmitted over companion WebSocket or extension storage.
- **Data Protection**: Android backup explicitly disabled via data extraction rules (`data_extraction_rules.xml`).
- **WebView Hardening**: Safe browsing enabled, file access disabled, mixed content blocked (`MIXED_CONTENT_NEVER_ALLOW`), no `addJavascriptInterface`.
- **E2EE Communication**: All companion traffic authenticated and encrypted using AES-256-GCM.

## Build Instructions
- Build Android debug APK: `gradle assembleDebug`
- Run Android Unit & Robolectric tests: `gradle :app:testDebugUnitTest`
- Build Extension: `node app/applet/extension/scripts/build.mjs`
- Run Extension Tests: `npm test`
