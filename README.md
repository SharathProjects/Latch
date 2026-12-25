# Latch

A small, offline password manager for Android 10 and newer. Passkeys need Android 14.

Logins, 2FA codes, passkeys, Wi-Fi networks, a password generator, security checks, autofill,
encrypted backups and sharing. No account and no server. "Latch" is a working name.

## Safety
- The vault is one file, sealed with AES-256-GCM. The master password (PBKDF2, 600,000 rounds) unlocks its key.
- Fingerprint unlock wraps the same key with a key held in the phone's secure hardware.
- Forgotten master password: nobody can recover the vault.
- The internet is used only for the leak check, which is off until you turn it on.
- This code has not had an independent security audit.

## Build
`./gradlew :core:test :app:testDebugUnitTest :app:assembleDebug`

GitHub builds a signed APK on every push to `main`. First add two repository secrets under
Settings > Secrets and variables > Actions: `KEYSTORE_BASE64` and `KEYSTORE_PASSWORD`.
Never commit the key. Without the same key, updates won't install over the app.

## Check on a real phone before trusting it
Use a throwaway login first.
- [ ] Create a vault, lock, unlock with the master password
- [ ] Turn on fingerprint unlock, lock, unlock with it
- [ ] Add a login, force-stop Latch, reopen: the login is still there
- [ ] Autofill in an app and in Chrome (Chrome: Settings > Autofill services > Autofill using another service)
- [ ] Sign in somewhere new: Latch offers to save it
- [ ] Android 14+: create a passkey at webauthn.io, then sign in with it
- [ ] Scan a Wi-Fi QR code
- [ ] Back up, clear the app's data, restore
