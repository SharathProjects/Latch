# Android password manager: design

Status: approved in chat on 2026-12-25. Items marked (my call) were not discussed.

## Intent
An Android app that does what Apple's Passwords app does on iPhone, small and fast.
Assumed to be mainly for the owner's own phone, with a Play Store release possible later.

## Goals
- Unlock with fingerprint or face; master password as fallback. No recovery if it is forgotten.
- Home: search, then All, Passkeys, Codes, Wi-Fi, Security, Deleted (kept 30 days).
- Login page: username, password, live 2FA code, website, notes, password history.
- Strong password generator.
- Autofill in other apps after a fingerprint; offer to save new logins.
- Passkeys on Android 14+.
- Security: weak, reused and (optional) leaked passwords.
- Wi-Fi entries, added by hand or by scanning a QR code.
- Import and export; one encrypted backup file, passkeys included, saved wherever the user picks.
- Share a single login as an encrypted file or QR code.
- APK under 10 MB, built on GitHub.

## Non-goals (version 1)
Accounts, server, live sync, shared groups, automatic password changing, reading the phone's
saved Wi-Fi networks (Android does not allow it).

## Anti-goals
- Plaintext secrets on disk, in logs, screenshots or Android cloud backup.
- Copying Apple's name, icons or artwork.
- Network use other than the leak check, which is off until turned on.

## Approaches
1. **Offline, one encrypted vault file (picked).** Smallest; a backup is the same format.
   Trade-off: no live sync.
2. Own server with accounts. Gives sync and groups; costs hosting, size and a large attack surface.
3. Sync through the user's Google Drive. No server, but adds Google sign-in and merge conflicts.

## Security decisions (my call)
- A random 256-bit vault key encrypts the vault with AES-256-GCM.
- The vault key is wrapped twice: by a key derived from the master password
  (PBKDF2-HMAC-SHA256, 600,000 rounds, random salt; built into Android, so no added library),
  and by an Android Keystore key that needs a strong biometric for each use and is invalidated
  when biometrics change.
- Vault writes are atomic: temporary file, sync, rename.
- Locks on leaving the app after a short delay. Screens block screenshots. The clipboard is
  marked sensitive and cleared.
- Leak check uses the Have I Been Pwned range API: only the first 5 characters of the
  password's SHA-1 hash are sent.
- Autofill matches the exact registered domain or a saved app package plus signing certificate,
  never a look-alike name. Web domains are trusted only from known browsers.

## Build decisions (my call)
- Native Kotlin; minimum Android 10; passkeys enabled only on Android 14+.
- Cryptography, codes, generator, matching and import are plain Kotlin, tested without a phone.

## Left to the builder
Name, colours, icon and exact layout, provided they are original.

## Done when
- Unit tests pass, including RFC 6238 vectors, wrong password, tampered vault and backup round trip.
- A release APK builds and is under 10 MB.
- Unlock, autofill, save and passkey sign-in are checked on a real phone.
