# Latch (working name) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.

**Goal:** An offline Android password manager with the features of Apple's Passwords app, in an APK under 10 MB.

**Architecture:** `core` is plain Kotlin/JVM (crypto, data, codes, matching, WebAuthn), tested without a phone. `app` is the Android shell (Compose screens, autofill service, credential provider). One `Session` object owns the unlocked vault; every entry point goes through it.

**Tech Stack:** Kotlin, kotlinx-serialization, Jetpack Compose, androidx.credentials, ZXing core. JUnit; Robolectric for app tests.

**Spec:** `docs/superpowers/specs/2026-12-25-password-manager-design.md`

## Global Constraints
- minSdk 29. Passkeys only on SDK 34+. APK under 10 MB.
- AES-256-GCM; PBKDF2-HMAC-SHA256, 600,000 rounds. No plaintext secrets on disk or in logs.
- `FLAG_SECURE` on every activity; `allowBackup=false`.
- Network only for the leak check, off by default, sending only 5 hash characters.
- Original name, icon and colours.

## Review Focus
1. Crash or full disk while saving: the previous vault still opens (Task 1).
2. Look-alike host (`google.com.evil.com`) or shared suffix (`a.github.io` / `b.github.io`): no match (Task 2).
3. CSV with quotes, commas, line breaks and a BOM: imports intact (Task 2).
4. Fingerprints changed on the phone: falls back to the master password, no crash, no data loss (Task 4).
5. An unknown app claiming to be a browser: its web domain is ignored (Task 5).

### Task 1: Vault format and crypto
**Files:** `core/.../Model.kt`, `VaultCrypto.kt`, `VaultStore.kt`; tests alongside.
**Produces:** `Vault`, `Item`, `Passkey`, `WifiNetwork`; `VaultCrypto.create(password: CharArray, vault): Opened`, `.open(bytes, password): Opened`, `.openWithKey(bytes, key): Opened`, `.seal(opened): ByteArray`, `.changePassword(opened, new): Opened`; `VaultStore(file).read()/write(bytes)`.
- [ ] Failing tests: round trip; wrong password throws `WrongPassword`; any flipped byte fails; two seals differ; password change keeps data; secrets absent from bytes; interrupted write leaves the old file readable.
- [ ] Implement; `gradle :core:test` passes; commit.

### Task 2: Codes, generator, security, matching, import
**Files:** `core/.../Totp.kt`, `Generator.kt`, `Health.kt`, `SiteMatch.kt`, `Csv.kt`, `WifiQr.kt`, `LeakCheck.kt`.
**Produces:** `Totp.parse(uriOrSecret)`, `.code(at)`; `Generator.strong()`, `.generate(length, digits, symbols)`; `Health.review(vault)`; `SiteMatch.matches(saved, requested)`, `.registrable(host)`; `Csv.import(text)`, `.export(vault)`; `WifiQr.parse/format`; `LeakCheck.prefix/countIn`.
- [ ] Failing tests: RFC 6238 SHA-1/256/512 vectors; generator classes and length; weak and reused found; Review Focus 2 and 3; Chrome, Apple and Bitwarden headers; Wi-Fi escaping.
- [ ] Implement; tests pass; commit.

### Task 3: Passkeys
**Files:** `core/.../WebAuthn.kt`.
**Produces:** `WebAuthn.create(requestJson, origin, packageName, clientDataHash?): Created(passkey, responseJson)`, `.assert(requestJson, passkey, origin, packageName, clientDataHash?): String`.
- [ ] Failing tests: the assertion signature verifies against the public key in the attestation; RP ID hash and flags are right; ES256 missing from the request is refused; an excluded credential is refused; an origin outside the RP ID is refused.
- [ ] Implement; tests pass; commit.

### Task 4: App shell and screens
**Files:** `app/.../Session.kt`, `BiometricKey.kt`, `MainActivity.kt`, `ui/*.kt`, manifest, theme, icon.
**Consumes:** Tasks 1 and 2. **Produces:** `Session.unlock/lock/update`, `BiometricKey.enable/unlock`, `UnlockGate` composable.
- [ ] Robolectric tests: create, lock, unlock, edit, delete, restore, 30-day purge; Review Focus 4; home, detail and generator render.
- [ ] Implement; screenshots looked at in light and dark; commit.

### Task 5: Autofill and saving
**Files:** `app/.../autofill/FillService.kt`, `FormParser.kt`, `FillActivity.kt`, `SaveActivity.kt`, `TrustedBrowsers.kt`.
- [ ] Tests: parser finds username and password by hint, HTML type and input type; Review Focus 5; nothing is offered in Latch itself.
- [ ] Implement; commit.

### Task 6: Credential provider (Android 14+)
**Files:** `app/.../passkey/ProviderService.kt`, `PasskeyActivity.kt`.
- [ ] Implement against Task 3, with a fingerprint for each use; release build compiles; commit.

### Task 7: Backup, import, QR, sharing, leak check
**Files:** `app/.../Transfer.kt`, `ScanActivity.kt`, `ui/Settings.kt`.
- [ ] Tests: backup restores into an empty app; a shared login opens only with its passphrase; QR encodes and decodes.
- [ ] Implement; commit.

### Task 8: Release
**Files:** `.github/workflows/build.yml`, `README.md`, R8 rules.
- [ ] Release APK builds with R8 and is under 10 MB; all tests pass; manifest permissions checked; phone checklist written in the README.
- [ ] Workflow signs with a fixed key from GitHub secrets, so updates install over the old version.
